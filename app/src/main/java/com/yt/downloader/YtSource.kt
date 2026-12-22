package com.yt.downloader

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import okhttp3.Request
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.VideoStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/** Thrown when the user pauses or cancels a download. */
class StopException : RuntimeException("stopped")

/** The direct link stopped working (expired): a fresh one must be requested. */
class LinkExpiredException : IOException("link expired")

class PlItem(val url: String, val title: String, val dur: Long)

/** YouTube path: NewPipeExtractor for info + direct download, MediaMuxer to join video and audio. */
object YtSource {

    class Cand(val stream: VideoStream, val height: Int, val webm: Boolean)
    class Plan(val video: VideoStream, val audio: AudioStream?, val webm: Boolean, val height: Int)

    @Volatile
    private var inited = false

    /** Set by the app: true while the phone has a network. */
    @Volatile
    var netOk: () -> Boolean = { true }

    fun init() {
        if (!inited) {
            NewPipe.init(NpDownloader)
            inited = true
        }
    }

    fun isYoutube(url: String): Boolean {
        val host = try {
            java.net.URI(url).host?.lowercase()
        } catch (e: Exception) {
            null
        } ?: return false
        return host == "youtu.be" || host.endsWith("youtube.com") || host.endsWith("youtube-nocookie.com")
    }

    fun fetch(url: String): StreamInfo = StreamInfo.getInfo(url)

    fun isPlaylistUrl(url: String): Boolean {
        val path = try { java.net.URI(url).path ?: "" } catch (e: Exception) { "" }
        return isYoutube(url) && path.startsWith("/playlist")
    }

    /** Playlist name and its videos (up to [max]). */
    fun playlist(url: String, max: Int = 300): Pair<String, List<PlItem>> {
        val info = PlaylistInfo.getInfo(url)
        val out = ArrayList<PlItem>()
        for (s in info.relatedItems) out.add(PlItem(s.url, s.name ?: "", s.duration))
        var page = info.nextPage
        try {
            while (page != null && out.size < max) {
                val pg = PlaylistInfo.getMoreItems(ServiceList.YouTube, url, page)
                for (s in pg.items) out.add(PlItem(s.url, s.name ?: "", s.duration))
                page = pg.nextPage
            }
        } catch (e: Exception) {
        }
        return Pair(info.name ?: "Playlist", out)
    }

    // ---- small reflection helpers (so a renamed getter cannot break the build) ----
    private fun callStr(o: Any, m: String): String? = try {
        o.javaClass.getMethod(m).invoke(o)?.toString()
    } catch (e: Exception) {
        null
    }

    private fun num(o: Any, m: String): Long = try {
        (o.javaClass.getMethod(m).invoke(o) as? Number)?.toLong() ?: 0L
    } catch (e: Exception) {
        0L
    }

    private fun heightOf(s: VideoStream): Int =
        Regex("(\\d+)p").find(s.resolution ?: "")?.groupValues?.get(1)?.toIntOrNull() ?: 0

    private fun httpOk(url: String?, delivery: String?): Boolean =
        !url.isNullOrEmpty() && url.startsWith("http") &&
            (delivery == null || delivery == "PROGRESSIVE_HTTP")

    private fun candidates(info: StreamInfo): List<Cand> =
        info.videoOnlyStreams.mapNotNull { s ->
            if (!httpOk(s.content, callStr(s, "getDeliveryMethod"))) return@mapNotNull null
            val h = heightOf(s)
            if (h <= 0) return@mapNotNull null
            val codec = (callStr(s, "getCodec") ?: "").lowercase()
            val suffix = s.format?.suffix ?: ""
            when {
                suffix == "mp4" && codec.startsWith("avc") -> Cand(s, h, false)
                suffix == "webm" && (codec.contains("vp9") || codec.contains("vp09")) -> Cand(s, h, true)
                else -> null
            }
        }

    fun heights(info: StreamInfo): List<Int> {
        val h = candidates(info).map { it.height }.distinct().sortedDescending()
        if (h.isNotEmpty()) return h
        return info.videoStreams.map { heightOf(it) }.filter { it > 0 }.distinct().sortedDescending()
    }

    private fun isOriginalTrack(a: AudioStream): Boolean {
        val t = callStr(a, "getAudioTrackType")
        return t == null || t == "ORIGINAL"
    }

    fun pickAudio(info: StreamInfo, suffix: String): AudioStream? {
        val list = info.audioStreams.filter {
            httpOk(it.content, callStr(it, "getDeliveryMethod")) && (it.format?.suffix == suffix)
        }
        val orig = list.filter { isOriginalTrack(it) }
        return (if (orig.isNotEmpty()) orig else list).maxByOrNull { num(it, "getAverageBitrate") }
    }

    fun plan(info: StreamInfo, target: Int): Plan? {
        val cands = candidates(info)
        if (cands.isNotEmpty()) {
            val ok = if (target == 0) cands else cands.filter { it.height <= target }
            val pool = if (ok.isEmpty()) listOf(cands.minByOrNull { it.height }!!) else ok
            val maxH = pool.maxOf { it.height }
            val best = pool.filter { it.height == maxH }
                .sortedWith(compareBy<Cand> { it.webm }.thenByDescending { num(it.stream, "getBitrate") })
                .first()
            val audio = pickAudio(info, if (best.webm) "webm" else "m4a") ?: return null
            return Plan(best.stream, audio, best.webm, best.height)
        }
        // fallback: ready-made (video+audio) streams
        val muxed = info.videoStreams.filter { httpOk(it.content, callStr(it, "getDeliveryMethod")) && heightOf(it) > 0 }
        if (muxed.isEmpty()) return null
        val ok = if (target == 0) muxed else muxed.filter { heightOf(it) <= target }
        val v = (if (ok.isEmpty()) muxed.minByOrNull { heightOf(it) } else ok.maxByOrNull { heightOf(it) }) ?: return null
        return Plan(v, null, false, heightOf(v))
    }

    // ---- chunked download: resumes from the file size, stops when asked ----
    fun download(
        url: String,
        out: File,
        onWait: (String) -> Unit = {},
        shouldStop: () -> Boolean = { false },
        onProgress: (Long, Long) -> Unit
    ) {
        val chunk = 2L * 1024 * 1024
        var pos = if (out.exists()) out.length() else 0L
        var total = -1L
        var fails = 0
        var done = false
        val buf = ByteArray(64 * 1024)
        while (!done && (total < 0 || pos < total)) {
            if (shouldStop()) throw StopException()
            try {
                val req = Request.Builder().url(url)
                    .header("Range", "bytes=$pos-${pos + chunk - 1}")
                    .header("User-Agent", NpDownloader.USER_AGENT)
                    .build()
                var got = 0L
                NpDownloader.client.newCall(req).execute().use { r ->
                    if (r.code == 416) { done = true; return@use }
                    if (r.code == 403 || r.code == 404 || r.code == 410) throw LinkExpiredException()
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    if (r.code == 200 && pos > 0) {
                        // server ignored Range: start the file again
                        out.delete()
                        pos = 0L
                    }
                    if (total < 0) {
                        val cr = r.header("Content-Range")
                        total = if (r.code == 206 && cr != null) {
                            cr.substringAfter('/').toLongOrNull() ?: -1L
                        } else {
                            r.body?.contentLength() ?: -1L
                        }
                    }
                    val body = r.body ?: throw IOException("Empty response from server")
                    java.io.FileOutputStream(out, true).use { os ->
                        body.byteStream().use { ins ->
                            while (true) {
                                if (shouldStop()) throw StopException()
                                val n = ins.read(buf)
                                if (n < 0) break
                                os.write(buf, 0, n)
                                pos += n
                                got += n
                                onProgress(pos, total)
                            }
                        }
                    }
                }
                if (done) break
                if (got == 0L) throw IOException("Download stalled")
                fails = 0
                if (total < 0) break
            } catch (e: LinkExpiredException) {
                throw e
            } catch (e: IOException) {
                // bytes already written are kept: pos is the real file size, so we continue from it
                pos = if (out.exists()) out.length() else 0L
                var waited = false
                while (!netOk() && !shouldStop()) {
                    waited = true
                    onWait(T["wait_net"])
                    Thread.sleep(2000)
                }
                if (shouldStop()) throw StopException()
                if (!waited) {
                    fails++
                    if (fails > 40) throw e
                    onWait(String.format(T["retrying"], fails))
                    Thread.sleep(minOf(1000L shl minOf(fails - 1, 5), 20000L))
                }
            }
        }
    }

    // ---- join video + audio without re-encoding ----
    fun mux(video: File, audio: File, out: File, webm: Boolean) {
        val muxer = MediaMuxer(
            out.absolutePath,
            if (webm) MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM else MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
        )
        val ve = MediaExtractor()
        val ae = MediaExtractor()
        try {
            ve.setDataSource(video.absolutePath)
            ae.setDataSource(audio.absolutePath)
            val vi = pickTrack(ve, "video/")
            val ai = pickTrack(ae, "audio/")
            ve.selectTrack(vi)
            ae.selectTrack(ai)
            val vt = muxer.addTrack(ve.getTrackFormat(vi))
            val at = muxer.addTrack(ae.getTrackFormat(ai))
            muxer.start()
            copySamples(ve, muxer, vt)
            copySamples(ae, muxer, at)
            muxer.stop()
        } finally {
            try { muxer.release() } catch (_: Exception) {}
            ve.release()
            ae.release()
        }
    }

    private fun pickTrack(ex: MediaExtractor, prefix: String): Int {
        for (i in 0 until ex.trackCount) {
            val mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith(prefix)) return i
        }
        throw IOException("No suitable track found ($prefix)")
    }

    private fun copySamples(ex: MediaExtractor, muxer: MediaMuxer, track: Int) {
        val buf = ByteBuffer.allocate(4 * 1024 * 1024)
        val info = MediaCodec.BufferInfo()
        while (true) {
            buf.clear()
            val n = ex.readSampleData(buf, 0)
            if (n < 0) break
            val t = ex.sampleTime
            if (t < 0) break
            val flags = if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
            info.set(0, n, t, flags)
            muxer.writeSampleData(track, buf, info)
            ex.advance()
        }
    }
}
