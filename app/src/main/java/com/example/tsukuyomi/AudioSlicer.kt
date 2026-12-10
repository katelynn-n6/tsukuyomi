package com.example.tsukuyomi

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer

/**
 * Slices a time window of the video's audio track into an .m4a for Anki.
 * Samples are copied 1:1 — no re-encode, so it's fast and lossless.
 *
 * Returns null whenever the slice can't be made (non-AAC track, I/O error);
 * callers should export the card without audio rather than fail.
 */
object AudioSlicer {

    fun extract(context: Context, video: Uri, startMs: Long, endMs: Long): File? {
        if (endMs <= startMs) return null
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var out: File? = null
        try {
            context.contentResolver.openFileDescriptor(video, "r")?.use { pfd ->
                extractor.setDataSource(pfd.fileDescriptor)
            } ?: return null

            // MPEG-4 muxing is only safe for AAC; mp3/opus in .m4a won't play.
            val track = (0 until extractor.trackCount).firstOrNull { i ->
                extractor.getTrackFormat(i)
                    .getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC
            } ?: return null
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            extractor.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val dir = File(context.cacheDir, "audio").apply { mkdirs() }
            out = File(dir, "line_${System.currentTimeMillis()}.m4a")
            muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val muxTrack = muxer.addTrack(format)
            muxer.start()

            val buffer = ByteBuffer.allocate(1 shl 20)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val timeUs = extractor.sampleTime
                if (timeUs < 0 || timeUs > endMs * 1000) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = timeUs
                info.flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                    MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                muxer.writeSampleData(muxTrack, buffer, info)
                extractor.advance()
            }
            return out
        } catch (e: Exception) {
            out?.delete()
            return null
        } finally {
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }
}
