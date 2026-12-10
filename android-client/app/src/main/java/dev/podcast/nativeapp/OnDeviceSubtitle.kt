package dev.podcast.nativeapp

import ai.moonshine.voice.AssetDownloader
import ai.moonshine.voice.ModelCache
import ai.moonshine.voice.ModelSpec
import ai.moonshine.voice.TranscriptEvent
import ai.moonshine.voice.TranscriptEventListener
import ai.moonshine.voice.Transcriber
import ai.moonshine.voice.TranscriberOption
import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaFormat
import android.system.Os
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.common.util.UnstableApi
import androidx.core.net.toUri
import java.io.File
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import java.util.function.Consumer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext
import org.json.JSONObject

internal object MoonshineRecognitionRuntime {
    @Volatile private var configured = false

    /**
     * Moonshine reads this before creating each ORT session. Configure it before
     * the first JNI call so recognition does not fan out across every CPU core.
     */
    fun configure() {
        if (configured) return
        synchronized(this) {
            if (configured) return
            configured = runCatching {
                Os.setenv("MOONSHINE_ORT_SINGLE_THREAD", "1", true)
            }.isSuccess
        }
    }

    /**
     * Only sentence timestamps are needed. Audio return, diarization, word
     * timestamps and native text logging would add work without improving cues.
     */
    fun transcriberOptions(): List<TranscriberOption> = listOf(
        TranscriberOption("return_audio_data", "false"),
        TranscriberOption("identify_speakers", "false"),
        TranscriberOption("word_timestamps", "false"),
        TranscriberOption("vad_max_segment_duration", "15"),
        TranscriberOption("log_output_text", "false"),
        TranscriberOption("ort_provider", "cpu")
    )
}

data class SubtitleModelState(
    val language: String,
    val variant: SubtitleModelVariant = SubtitleModelVariant.defaultFor(language),
    val ready: Boolean = false,
    val storageBytes: Long = 0L,
    val expectedBytes: Long = 0L,
    val busy: Boolean = false,
    val downloadProgress: Float = 0f,
    val error: String? = null
)

internal class MoonshineModelStore(private val context: Context) {
    private val downloader = AssetDownloader()
    private val root = ModelCache.defaultRoot(context)

    init {
        MoonshineRecognitionRuntime.configure()
    }

    fun modelDirectory(language: String, variant: SubtitleModelVariant): File =
        ModelCache.directoryFor(context, modelSpec(language, variant), root)

    fun expectedBytes(language: String, variant: SubtitleModelVariant): Long = runCatching {
        val json = Transcriber.getSttDependencies(
            SubtitleLanguages.normalize(language),
            listOf(TranscriberOption("model_arch", variant.nativeArchitecture.toString()))
        )
        val groups = JSONObject(json).getJSONArray("groups")
        var total = 0L
        for (groupIndex in 0 until groups.length()) {
            val files = groups.getJSONObject(groupIndex).getJSONArray("files")
            for (fileIndex in 0 until files.length()) {
                total += files.getJSONObject(fileIndex).optLong("size", 0L).coerceAtLeast(0L)
            }
        }
        total
    }.getOrDefault(0L)

    fun isReady(language: String, variant: SubtitleModelVariant): Boolean =
        downloader.isModelPresent(modelDirectory(language, variant), modelSpec(language, variant))

    fun storageBytes(language: String, variant: SubtitleModelVariant): Long =
        modelDirectory(language, variant).walkTopDown().filter(File::isFile).sumOf(File::length)

    suspend fun delete(language: String, variant: SubtitleModelVariant): Boolean = withContext(Dispatchers.IO) {
        val directory = modelDirectory(language, variant)
        if (!directory.canonicalPath.startsWith(root.canonicalPath + File.separator)) {
            return@withContext false
        }
        directory.deleteRecursively()
    }

    suspend fun download(
        language: String,
        variant: SubtitleModelVariant,
        onProgress: (fraction: Float, fileIndex: Int, totalFiles: Int) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            downloader.ensureModelPresent(
                modelDirectory(language, variant),
                modelSpec(language, variant),
                AssetDownloader.ProgressListener { _, fileIndex, totalFiles, downloaded, total ->
                    val fileFraction = if (total > 0) {
                        downloaded.toFloat() / total
                    } else {
                        0f
                    }
                    val overall = (
                        (fileIndex - 1 + fileFraction.coerceIn(0f, 1f)) /
                            totalFiles.coerceAtLeast(1)
                        ).coerceIn(0f, 1f)
                    onProgress(overall, fileIndex, totalFiles)
                }
            )
            if (!isReady(language, variant)) error("Moonshine 模型文件不完整")
            Result.success(Unit)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    fun modelSpec(language: String, variant: SubtitleModelVariant): ModelSpec =
        ModelSpec.stt(
            SubtitleLanguages.normalize(language),
            variant.nativeArchitecture,
            false,
            false
        )
}

internal data class TranscriptionProgress(
    val stage: TranscriptionStage,
    val fraction: Float
)

enum class TranscriptionStage {
    PreparingAudio,
    Recognizing,
    Finalizing
}

@androidx.annotation.OptIn(UnstableApi::class)
internal class OnDeviceSubtitleTranscriber(private val context: Context) {
    suspend fun transcribe(
        item: PodcastItem,
        modelDirectory: File,
        language: String,
        variant: SubtitleModelVariant,
        absoluteStartMs: Long = 0L,
        onProgress: (TranscriptionProgress) -> Unit,
        onCue: (Long, SubtitleCue) -> Unit
    ): EpisodeSubtitle = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        require(item.audio.isNotBlank()) { "本单集未提供可用的公开音频" }
        val audioUri = localAudio(item.audio) ?: item.audio
        val callbackLock = Any()
        val cues = linkedMapOf<Long, SubtitleCue>()
        val workerError = AtomicReference<Throwable?>()
        var transcriber: Transcriber? = null
        var listener: Consumer<TranscriptEvent>? = null
        var streamHandle = -1
        var streamOffsetMs = absoluteStartMs.coerceAtLeast(0L)
        var decodedStartMs = streamOffsetMs
        var streamAudioMs = 0L
        try {
            transcriber = Transcriber(MoonshineRecognitionRuntime.transcriberOptions()).apply {
                setUpdateInterval(2.0)
                loadFromFiles(modelDirectory.absolutePath, variant.nativeArchitecture)
            }
            val incompleteLines = mutableSetOf<Long>()
            listener = Consumer { event ->
                event.accept(object : TranscriptEventListener() {
                    override fun onLineStarted(event: TranscriptEvent.LineStarted) {
                        synchronized(callbackLock) { incompleteLines += event.line.id }
                    }

                    override fun onLineUpdated(event: TranscriptEvent.LineUpdated) {
                        synchronized(callbackLock) { incompleteLines += event.line.id }
                    }

                    override fun onLineCompleted(event: TranscriptEvent.LineCompleted) {
                        val line = event.line
                        val offsetSnapshot: Long
                        synchronized(callbackLock) {
                            incompleteLines -= line.id
                            offsetSnapshot = streamOffsetMs
                        }
                        val cue = moonshineLineCue(
                            (offsetSnapshot shl 20) xor line.id,
                            line.text,
                            line.startTime,
                            line.duration,
                            offsetSnapshot
                        )
                        if (cue != null) {
                            synchronized(callbackLock) { cues[cue.first] = cue.second }
                            onCue(cue.first, cue.second)
                        }
                    }

                    override fun onError(event: TranscriptEvent.Error) {
                        workerError.set(event.cause)
                    }
                })
            }
            transcriber.addListener(listener)
            onProgress(TranscriptionProgress(TranscriptionStage.PreparingAudio, 0f))
            val chunker = StreamingPcmChunker()
            fun ensureStream() {
                if (streamHandle >= 0) return
                streamHandle = transcriber.createStream()
                transcriber.startStream(streamHandle)
            }
            fun rotateStreamIfNeeded() {
                val rotate = synchronized(callbackLock) {
                    streamHandle >= 0 &&
                        shouldRotateMoonshineStream(streamAudioMs, incompleteLines.isNotEmpty())
                }
                if (!rotate) return
                transcriber.stopStream(streamHandle)
                transcriber.freeStream(streamHandle)
                synchronized(callbackLock) {
                    streamHandle = -1
                    streamOffsetMs += streamAudioMs
                    streamAudioMs = 0L
                    incompleteLines.clear()
                }
            }
            fun feedChunk(chunk: FloatArray) {
                if (chunk.isEmpty()) return
                ensureStream()
                transcriber.addAudioToStream(streamHandle, chunk, SAMPLE_RATE)
                streamAudioMs += chunk.size * 1_000L / SAMPLE_RATE
                rotateStreamIfNeeded()
            }
            val coroutineContext = currentCoroutineContext()
            decodeAudio(
                source = audioUri,
                startMs = absoluteStartMs.coerceAtLeast(0L),
                coroutineContext = coroutineContext,
                onStart = { actualStartMs ->
                    synchronized(callbackLock) {
                        decodedStartMs = actualStartMs
                        streamOffsetMs = actualStartMs
                    }
                    val initialFraction = item.duration.takeIf { it > 0L }
                        ?.let { (actualStartMs.toFloat() / it).coerceIn(0f, 1f) * .96f }
                        ?: 0f
                    onProgress(TranscriptionProgress(TranscriptionStage.Recognizing, initialFraction))
                }
            ) { timestampMs, pcm ->
                currentCoroutineContext().ensureActive()
                workerError.get()?.let { throw it }
                if (pcm.isNotEmpty()) chunker.feed(pcm, ::feedChunk)
                val fraction = item.duration.takeIf { it > 0 }
                    ?.let { (timestampMs.toFloat() / it).coerceIn(0f, 1f) * .96f }
                    ?: 0f
                onProgress(TranscriptionProgress(TranscriptionStage.Recognizing, fraction))
            }
            chunker.finish(::feedChunk)
            onProgress(TranscriptionProgress(TranscriptionStage.Finalizing, .99f))
            if (streamHandle >= 0) {
                transcriber.stopStream(streamHandle)
                transcriber.freeStream(streamHandle)
                streamHandle = -1
            }
            workerError.get()?.let { throw it }
            val completedCues = synchronized(callbackLock) { cues.values.sortedBy { it.startMs } }
            if (completedCues.isEmpty()) error("Moonshine 未识别到可显示的字幕")
            EpisodeSubtitle(
                SubtitleSource.OnDevice,
                language,
                completedCues,
                complete = decodedStartMs <= 1_000L,
                coverageStartMs = decodedStartMs
            )
        } finally {
            runCatching {
                val active = transcriber
                if (active != null) {
                    if (streamHandle >= 0) runCatching { active.freeStream(streamHandle) }
                    listener?.let(active::removeListener)
                    active.close()
                }
            }
        }
    }

    private fun localAudio(source: String): String? = runCatching {
        val uri = source.toUri()
        val path = uri.path
        when {
            uri.scheme == "content" -> source
            uri.scheme == "file" && !path.isNullOrBlank() && File(path).isFile -> source
            uri.scheme.isNullOrBlank() && File(source).isFile -> source
            else -> null
        }
    }.getOrNull()

    private inline fun decodeAudio(
        source: String,
        startMs: Long,
        coroutineContext: CoroutineContext,
        onStart: (actualStartMs: Long) -> Unit,
        onPcm: (timestampMs: Long, samples: FloatArray) -> Unit
    ) {
        val stream = StreamingPodcastAudioSource(
            context,
            source,
            "Castflow/${BuildConfig.VERSION_NAME} (Android podcast client)",
            coroutineContext
        )
        var codec: MediaCodec? = null
        try {
            stream.prepare()
            val actualSeekMs = stream.seekTo(startMs)
            val effectiveStartMs = if (startMs > 0L && actualSeekMs == 0L) startMs else actualSeekMs
            onStart(effectiveStartMs)
            val inputFormat = MediaFormatUtil.createMediaFormatFromFormat(stream.format)
            val mime = stream.format.sampleMimeType ?: error("端侧字幕音频格式无效")
            var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channelCount = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            var resampler = PcmMonoResampler(sampleRate, channelCount)
            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(inputFormat, null, null, 0)
                start()
            }
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var lastTimestampMs = effectiveStartMs
            while (!outputDone) {
                if (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val buffer = checkNotNull(codec.getInputBuffer(inputIndex))
                        buffer.clear()
                        val sample = stream.nextSample()
                        if (sample == null) {
                            codec.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            check(sample.data.size <= buffer.remaining()) {
                                "端侧字幕音频帧过大"
                            }
                            buffer.put(sample.data)
                            codec.queueInputBuffer(inputIndex, 0, sample.data.size, sample.timeUs, 0)
                        }
                    }
                }
                when (val outputIndex = codec.dequeueOutputBuffer(info, 10_000)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val format = codec.outputFormat
                        sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            format.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else {
                            AudioFormat.ENCODING_PCM_16BIT
                        }
                        resampler = PcmMonoResampler(sampleRate, channelCount)
                    }

                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (outputIndex >= 0) {
                        val pcm16: ShortArray?
                        val pcmFloat: FloatArray?
                        try {
                            val buffer = checkNotNull(codec.getOutputBuffer(outputIndex))
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            buffer.order(ByteOrder.LITTLE_ENDIAN)
                            val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                            pcm16 = if (!config && encoding == AudioFormat.ENCODING_PCM_16BIT && info.size > 0) {
                                check(info.size % 2 == 0) { "端侧字幕 PCM 数据无效" }
                                ShortArray(info.size / 2).also { buffer.asShortBuffer().get(it) }
                            } else null
                            pcmFloat = if (!config && encoding == AudioFormat.ENCODING_PCM_FLOAT && info.size > 0) {
                                check(info.size % 4 == 0) { "端侧字幕 PCM 数据无效" }
                                FloatArray(info.size / 4).also { buffer.asFloatBuffer().get(it) }
                            } else null
                        } finally {
                            codec.releaseOutputBuffer(outputIndex, false)
                        }
                        val samples = when {
                            pcm16 != null -> resampler.process(pcm16)
                            pcmFloat != null -> resampler.process(pcmFloat)
                            else -> null
                        }
                        val trimmed = samples?.takeIf { it.isNotEmpty() }?.let {
                            trimPcmToStart(
                                timestampMs = (info.presentationTimeUs / 1_000).coerceAtLeast(0L),
                                samples = it,
                                startMs = effectiveStartMs,
                                sampleRate = SAMPLE_RATE
                            )
                        }
                        if (trimmed != null) {
                            lastTimestampMs = trimmed.first
                            onPcm(trimmed.first, trimmed.second)
                        }
                        outputDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    }
                }
            }
            resampler.finish().takeIf { it.isNotEmpty() }?.let { onPcm(lastTimestampMs, it) }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            stream.close()
        }
    }

    private companion object {
        const val SAMPLE_RATE = 16_000
    }
}

internal fun shouldRotateMoonshineStream(
    elapsedAudioMs: Long,
    hasIncompleteLines: Boolean
): Boolean = elapsedAudioMs >= 360_000L ||
    (elapsedAudioMs >= 300_000L && !hasIncompleteLines)

internal class StreamingPcmChunker(private val chunkSamples: Int = 32_000) {
    init {
        require(chunkSamples > 0)
    }

    private val pending = FloatArray(chunkSamples)
    private var pendingSize = 0

    fun feed(samples: FloatArray, emit: (FloatArray) -> Unit) {
        var offset = 0
        while (offset < samples.size) {
            val count = minOf(chunkSamples - pendingSize, samples.size - offset)
            samples.copyInto(pending, pendingSize, offset, offset + count)
            pendingSize += count
            offset += count
            if (pendingSize == chunkSamples) {
                emit(pending.copyOf())
                pendingSize = 0
            }
        }
    }

    fun finish(emit: (FloatArray) -> Unit) {
        if (pendingSize > 0) {
            emit(pending.copyOf(pendingSize))
            pendingSize = 0
        }
    }
}

/**
 * Streaming mono conversion and linear resampling to Moonshine's 16 kHz float PCM.
 * Interpolation history is retained across MediaCodec buffers.
 */
internal class PcmMonoResampler(
    private val sourceSampleRate: Int,
    private val channelCount: Int,
    private val targetSampleRate: Int = 16_000
) {
    init {
        require(sourceSampleRate > 0)
        require(channelCount > 0)
        require(targetSampleRate > 0)
    }

    private var mono = FloatArray(0)
    private var monoStartFrame = 0L
    private var outputCount = 0L
    private var partialChannelCount = 0
    private var partialChannelSum = 0.0
    private var finished = false

    fun process(samples: ShortArray): FloatArray =
        append(samples.size) { samples[it] / 32768.0 }

    fun process(samples: FloatArray): FloatArray =
        append(samples.size) {
            require(samples[it].isFinite())
            samples[it].toDouble().coerceIn(-1.0, 1.0)
        }

    fun finish(): FloatArray {
        if (finished) return FloatArray(0)
        check(partialChannelCount == 0) { "端侧字幕 PCM 声道数据不完整" }
        finished = true
        return drain(endOfInput = true)
    }

    private inline fun append(sampleCount: Int, sampleAt: (Int) -> Double): FloatArray {
        check(!finished) { "端侧字幕 PCM 转换已结束" }
        if (sampleCount == 0) return FloatArray(0)
        val frames = (partialChannelCount + sampleCount) / channelCount
        val monoValues = FloatArray(frames)
        var outputIndex = 0
        for (index in 0 until sampleCount) {
            partialChannelSum += sampleAt(index)
            partialChannelCount++
            if (partialChannelCount == channelCount) {
                monoValues[outputIndex++] = (partialChannelSum / channelCount).toFloat()
                partialChannelSum = 0.0
                partialChannelCount = 0
            }
        }
        if (monoValues.isEmpty()) return FloatArray(0)
        val combined = FloatArray(mono.size + monoValues.size)
        mono.copyInto(combined)
        monoValues.copyInto(combined, mono.size)
        mono = combined
        return drain(endOfInput = false)
    }

    private fun drain(endOfInput: Boolean): FloatArray {
        val values = FloatArrayBuilder()
        while (true) {
            val numerator = outputCount * sourceSampleRate
            val leftAbsolute = numerator / targetSampleRate
            val leftLong = leftAbsolute - monoStartFrame
            if (leftLong < 0 || leftLong >= mono.size) break
            val left = leftLong.toInt()
            val fraction = (numerator % targetSampleRate).toFloat() / targetSampleRate
            if (left == mono.lastIndex && fraction > 0f && !endOfInput) break
            val right = (left + 1).coerceAtMost(mono.lastIndex)
            values.add(mono[left] + (mono[right] - mono[left]) * fraction)
            outputCount++
        }
        val nextSourceFrame = outputCount * sourceSampleRate / targetSampleRate
        val consumed = (nextSourceFrame - monoStartFrame)
            .coerceIn(0L, mono.size.toLong())
            .toInt()
        if (consumed > 0) {
            mono = if (consumed >= mono.size) FloatArray(0) else mono.copyOfRange(consumed, mono.size)
            monoStartFrame += consumed
        }
        return values.toArray()
    }
}

private class FloatArrayBuilder(initialCapacity: Int = 2_048) {
    private var data = FloatArray(initialCapacity)
    private var size = 0

    fun add(value: Float) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = value.coerceIn(-1f, 1f)
    }

    fun toArray(): FloatArray = data.copyOf(size)
}

internal fun trimPcmToStart(
    timestampMs: Long,
    samples: FloatArray,
    startMs: Long,
    sampleRate: Int
): Pair<Long, FloatArray>? {
    if (samples.isEmpty()) return null
    require(sampleRate > 0)
    if (startMs <= timestampMs) return timestampMs to samples
    val durationMs = samples.size * 1_000L / sampleRate
    if (timestampMs + durationMs <= startMs) return null
    val skip = (((startMs - timestampMs) * sampleRate + 999L) / 1_000L)
        .coerceIn(0L, samples.size.toLong())
        .toInt()
    if (skip >= samples.size) return null
    return startMs to samples.copyOfRange(skip, samples.size)
}

internal fun moonshineLineCue(
    lineId: Long,
    text: String?,
    startSeconds: Float,
    durationSeconds: Float,
    absoluteStartMs: Long = 0L
): Pair<Long, SubtitleCue>? {
    val clean = text?.trim().orEmpty()
    if (clean.isEmpty() || !startSeconds.isFinite() || !durationSeconds.isFinite()) return null
    val startMs = absoluteStartMs.coerceAtLeast(0L) +
        (startSeconds * 1_000).toLong().coerceAtLeast(0)
    val durationMs = (durationSeconds * 1_000).toLong().coerceAtLeast(1)
    return lineId to SubtitleCue(startMs, startMs + durationMs, clean)
}
