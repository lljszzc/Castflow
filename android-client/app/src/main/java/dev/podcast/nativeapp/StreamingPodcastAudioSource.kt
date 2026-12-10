package dev.podcast.nativeapp

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import java.io.Closeable
import java.io.EOFException
import java.net.URI
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.util.concurrent.TimeUnit

/**
 * Pulls compressed audio samples from a remote or local URI without retaining
 * the complete episode. The extractor controls network backpressure through
 * its bounded sample queue.
 */
@UnstableApi
internal class StreamingPodcastAudioSource(
    context: Context,
    source: String,
    userAgent: String,
    private val coroutineContext: CoroutineContext
) : Closeable {
    data class Sample(val timeUs: Long, val data: ByteArray)

    private val httpDataSourceFactory = OkHttpDataSource.Factory(sharedHttpClient)
        .setUserAgent(userAgent)
    private val dataSource = DefaultDataSource.Factory(context, httpDataSourceFactory).createDataSource()
    private var dataSpec = DataSpec(source.toUri())
    private var extractor: Extractor? = null
    private var input: DefaultExtractorInput? = null
    private var seekMap: SeekMap? = null
    private var documentLength = C.LENGTH_UNSET.toLong()
    private var validator: Pair<String, String>? = null
    private var readPosition = 0L
    private var lastRecoveryPosition = -1L
    private var consecutiveRecoveryAttempts = 0
    private var ended = false
    private val positionHolder = PositionHolder()
    private val audio = AudioOutput()
    private val output = object : ExtractorOutput {
        private var audioTrackId: Int? = null

        override fun track(id: Int, type: Int): TrackOutput {
            if (type != C.TRACK_TYPE_AUDIO) return DiscardingTrackOutput()
            if (audioTrackId == null) audioTrackId = id
            return if (audioTrackId == id) audio else DiscardingTrackOutput()
        }

        override fun endTracks() = Unit

        override fun seekMap(seekMap: SeekMap) {
            this@StreamingPodcastAudioSource.seekMap = seekMap
        }
    }

    val format: Format get() = checkNotNull(audio.format) { "No podcast audio track" }

    fun prepare() {
        coroutineContext.ensureActive()
        check(extractor == null)
        try {
            try {
                reopen(0L)
            } catch (error: Exception) {
                val fallback = megaphoneAudioFallback(dataSpec.uri.toString()) ?: throw error
                dataSource.close()
                documentLength = C.LENGTH_UNSET.toLong()
                validator = null
                dataSpec = DataSpec(fallback.toUri())
                reopen(0L)
            }
            val extractors = DefaultExtractorsFactory()
                .setConstantBitrateSeekingEnabled(true)
                .createExtractors(dataSpec.uri, dataSource.responseHeaders)
            val selected = extractors.firstOrNull { candidate ->
                coroutineContext.ensureActive()
                try {
                    candidate.sniff(checkNotNull(input))
                } catch (_: EOFException) {
                    false
                } finally {
                    input?.resetPeekPosition()
                }
            }
            extractors.filter { it !== selected }.forEach(Extractor::release)
            extractor = checkNotNull(selected) { "Unsupported podcast audio container" }
            selected.init(output)
            while (audio.format == null) {
                check(!ended) { "No podcast audio track" }
                pumpOnce()
            }
        } catch (error: Throwable) {
            close()
            throw error
        }
    }

    fun nextSample(): Sample? {
        while (audio.samples.isEmpty() && !ended) pumpOnce()
        coroutineContext.ensureActive()
        return audio.take()
    }

    fun seekTo(positionMs: Long): Long {
        coroutineContext.ensureActive()
        if (positionMs <= 0L) return 0L
        var probes = 0
        while (seekMap == null &&
            !ended &&
            audio.queuedByteCount < MAX_SEEK_PROBE_BYTES &&
            probes < MAX_SEEK_PROBES
        ) {
            pumpOnce()
            probes++
        }
        val map = seekMap ?: return 0L
        val requestedUs = positionMs.coerceIn(0L, Long.MAX_VALUE / 1_000L) * 1_000L
        val point = map.getSeekPoints(if (map.isSeekable) requestedUs else 0L).first
        if (map.isSeekable && (point.position != 0L || point.timeUs != 0L)) {
            audio.clear()
            ended = false
            lastRecoveryPosition = -1L
            consecutiveRecoveryAttempts = 0
            reopen(point.position)
            checkNotNull(extractor).seek(point.position, point.timeUs)
        }
        coroutineContext.ensureActive()
        return point.timeUs.coerceAtLeast(0L) / 1_000L
    }

    private fun pumpOnce() {
        coroutineContext.ensureActive()
        while (true) {
            try {
                when (checkNotNull(extractor).read(checkNotNull(input), positionHolder)) {
                    Extractor.RESULT_END_OF_INPUT -> ended = true
                    Extractor.RESULT_SEEK -> reopen(positionHolder.position)
                    Extractor.RESULT_CONTINUE -> Unit
                }
                if (readPosition > lastRecoveryPosition) {
                    consecutiveRecoveryAttempts = 0
                }
                break
            } catch (error: java.io.IOException) {
                if (readPosition == lastRecoveryPosition) {
                    consecutiveRecoveryAttempts++
                } else {
                    lastRecoveryPosition = readPosition
                    consecutiveRecoveryAttempts = 1
                }
                if (consecutiveRecoveryAttempts > MAX_CONSECUTIVE_RECOVERIES) throw error
                dataSource.close()
                reopen(readPosition)
            }
        }
        coroutineContext.ensureActive()
    }

    private fun reopen(position: Long) {
        coroutineContext.ensureActive()
        dataSource.close()
        val requestHeaders = dataSpec.httpRequestHeaders +
            validator?.takeIf { position > 0L }?.let { (name, value) -> mapOf("If-Range" to value) }.orEmpty()
        val remaining = dataSource.open(
            dataSpec.buildUpon()
                .setPosition(position)
                .setHttpRequestHeaders(requestHeaders)
                .build()
        )
        if (documentLength == C.LENGTH_UNSET.toLong() && remaining != C.LENGTH_UNSET.toLong()) {
            documentLength = position + remaining
        } else if (documentLength != C.LENGTH_UNSET.toLong() &&
            remaining != C.LENGTH_UNSET.toLong()
        ) {
            check(position + remaining == documentLength) {
                "Podcast audio length changed between byte ranges"
            }
        }
        val responseHeaders = dataSource.responseHeaders
        val contentTypeRange = responseHeaders.entries
            .firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }
            ?.value
            ?.firstOrNull()
        check(position == 0L || contentTypeRange != null) {
            "Podcast server ignored the requested byte range"
        }
        if (contentTypeRange != null) {
            val actual = contentTypeRange
                .removePrefix("bytes ")
                .substringBefore('-')
                .toLongOrNull()
            check(actual == null || actual == position) {
                "Podcast server returned a different byte range"
            }
        }
        val currentValidator = responseHeaders.entries
            .firstOrNull { it.key.equals("ETag", ignoreCase = true) }
            ?.value
            ?.firstOrNull()
            ?.takeUnless { it.startsWith("W/") }
            ?.let { "ETag" to it }
            ?: responseHeaders.entries
                .firstOrNull { it.key.equals("Last-Modified", ignoreCase = true) }
                ?.value
                ?.firstOrNull()
                ?.let { "Last-Modified" to it }
        if (validator != null && currentValidator != null && validator != currentValidator) {
            throw EOFException("Podcast audio changed between byte ranges")
        }
        if (validator == null) validator = currentValidator
        dataSource.uri?.let { resolved -> dataSpec = dataSpec.withUri(resolved) }
        readPosition = position
        input = DefaultExtractorInput(
            DataReader { buffer, offset, count ->
                coroutineContext.ensureActive()
                val read = dataSource.read(buffer, offset, count)
                coroutineContext.ensureActive()
                if (read == C.RESULT_END_OF_INPUT &&
                    documentLength != C.LENGTH_UNSET.toLong() &&
                    readPosition < documentLength
                ) {
                    throw EOFException("Podcast audio ended before its declared length")
                }
                if (read > 0) readPosition += read
                read
            },
            position,
            documentLength
        )
    }

    override fun close() {
        try {
            extractor?.release()
        } finally {
            extractor = null
            input = null
            audio.clear()
            runCatching { dataSource.close() }
        }
    }

    private class AudioOutput : TrackOutput {
        var format: Format? = null
            private set
        val samples = ArrayDeque<Sample>()
        val queuedByteCount: Int get() = queuedBytes
        private var pending = ByteArray(16 * 1024)
        private var pendingSize = 0
        private var queuedBytes = 0

        override fun format(format: Format) {
            this.format = format
        }

        override fun sampleData(
            input: DataReader,
            length: Int,
            allowEndOfInput: Boolean,
            sampleDataPart: Int
        ): Int {
            check(sampleDataPart == TrackOutput.SAMPLE_DATA_PART_MAIN)
            val requested = minOf(length, MAX_SAMPLE_BYTES - pendingSize)
            ensureCapacity(requested)
            val read = input.read(pending, pendingSize, requested)
            if (read == C.RESULT_END_OF_INPUT) {
                if (!allowEndOfInput) throw EOFException()
            } else {
                pendingSize += read
            }
            return read
        }

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            check(sampleDataPart == TrackOutput.SAMPLE_DATA_PART_MAIN)
            ensureCapacity(length)
            data.readBytes(pending, pendingSize, length)
            pendingSize += length
        }

        override fun sampleMetadata(
            timeUs: Long,
            flags: Int,
            size: Int,
            offset: Int,
            cryptoData: TrackOutput.CryptoData?
        ) {
            check(cryptoData == null && flags and C.BUFFER_FLAG_ENCRYPTED == 0) {
                "Encrypted podcast audio is unsupported"
            }
            check(size >= 0 && offset >= 0 && size + offset <= pendingSize)
            check(queuedBytes + size <= MAX_QUEUED_BYTES) {
                "Podcast audio sample queue exceeds its limit"
            }
            val start = pendingSize - offset - size
            samples.addLast(Sample(timeUs, pending.copyOfRange(start, start + size)))
            queuedBytes += size
            val trailingStart = pendingSize - offset
            pending.copyInto(pending, 0, trailingStart, pendingSize)
            pendingSize = offset
        }

        fun take(): Sample? = samples.removeFirstOrNull()?.also { queuedBytes -= it.data.size }

        fun clear() {
            samples.clear()
            queuedBytes = 0
            pendingSize = 0
        }

        private fun ensureCapacity(extra: Int) {
            check(extra >= 0 && pendingSize <= MAX_SAMPLE_BYTES - extra)
            val required = pendingSize + extra
            if (required > pending.size) {
                pending = pending.copyOf(
                    maxOf(required, pending.size * 2).coerceAtMost(MAX_SAMPLE_BYTES)
                )
            }
        }

        private companion object {
            const val MAX_SAMPLE_BYTES = 4 * 1024 * 1024
            const val MAX_QUEUED_BYTES = 8 * 1024 * 1024
        }
    }

    private companion object {
        const val MAX_CONSECUTIVE_RECOVERIES = 3
        const val MAX_SEEK_PROBES = 8
        const val MAX_SEEK_PROBE_BYTES = 512 * 1024

        val sharedHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .protocols(listOf(Protocol.HTTP_1_1))
                .build()
        }
    }
}

internal fun megaphoneAudioFallback(source: String): String? {
    val uri = runCatching { URI(source) }.getOrNull() ?: return null
    val marker = "traffic.megaphone.fm/"
    val path = uri.path.orEmpty()
    val index = path.indexOf(marker, ignoreCase = true)
    if (index < 0 || path.length == index + marker.length) return null
    val suffix = path.substring(index + marker.length)
    return "https://traffic.megaphone.fm/$suffix"
}
