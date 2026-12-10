package dev.podcast.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptSubtitleTest {
    private val feed = """
        <?xml version="1.0" encoding="UTF-8"?>
        <rss version="2.0"
            xmlns:podcast="https://podcastindex.org/namespace/1.0"
            xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
          <channel>
            <language>en-US</language>
            <item>
              <title>Episode One</title>
              <guid isPermaLink="false">guid-1</guid>
              <enclosure url="https://cdn.example.com/one.mp3" type="audio/mpeg"/>
              <podcast:transcript url="https://cdn.example.com/one.vtt" type="text/vtt" language="en"/>
            </item>
            <item>
              <title>Episode Two</title>
              <guid isPermaLink="false">guid-2</guid>
              <enclosure url="https://cdn.example.com/two.mp3" type="audio/mpeg"/>
              <podcast:transcript url="https://cdn.example.com/two.srt" type="application/x-subrip" language="zh"/>
            </item>
          </channel>
        </rss>
    """.trimIndent()

    @Test
    fun rssTranscriptReferencesMatchGuidAudioAndPreferredLanguage() {
        val parsed = PodcastTranscriptParser.extractFeedTranscripts(feed)
        assertEquals("en-US", parsed.channelLanguage)
        assertEquals(2, parsed.episodes.size)

        val byGuid = PodcastTranscriptParser.findEpisode(
            parsed,
            EpisodeTranscriptKeys("", "guid-2", "")
        )
        assertEquals("Episode Two", byGuid?.title)
        assertEquals("https://cdn.example.com/two.srt", byGuid?.transcripts?.single()?.url)

        val byAudio = PodcastTranscriptParser.findEpisode(
            parsed,
            EpisodeTranscriptKeys("https://cdn.example.com/one.mp3#t=0", "", "")
        )
        assertEquals("guid-1", byAudio?.guid)
        assertEquals(
            "https://cdn.example.com/two.srt",
            PodcastTranscriptParser.bestSyncedRef(parsed.episodes[1].transcripts, "zh-Hans")?.url
        )
        assertEquals(
            "https://cdn.example.com/mislabeled.vtt",
            PodcastTranscriptParser.bestSyncedRef(
                listOf(TranscriptRef("https://cdn.example.com/mislabeled.vtt", "text/plain")),
                "en"
            )?.url
        )
    }

    @Test
    fun webVttAndSrtDecodeIntoOrderedCues() {
        val vtt = """
            WEBVTT

            00:00:01.000 --> 00:00:03.500
            <v>Hello</v> world

            00:03.600 --> 00:05.000
            Second line
        """.trimIndent()
        val cues = PodcastTranscriptParser.parseTranscript(vtt, "text/vtt").orEmpty()
        assertEquals(2, cues.size)
        assertEquals(1_000, cues[0].startMs)
        assertEquals(3_500, cues[0].endMs)
        assertEquals("Hello world", cues[0].text)

        val srt = """
            1
            00:00:01,200 --> 00:00:02,400
            SRT line
        """.trimIndent()
        assertEquals(1_200L, PodcastTranscriptParser.parseTranscript(srt, "application/x-subrip")?.single()?.startMs)
    }

    @Test
    fun podcastIndexJsonAndTtmlUseTheirDeclaredTimelines() {
        val json = """
            {"segments":[
              {"startTime":1.2,"endTime":2.5,"body":"First"},
              {"startTime":2.6,"body":"Second"}
            ]}
        """.trimIndent()
        val jsonCues = PodcastTranscriptParser.parseTranscript(json, "application/json").orEmpty()
        assertEquals(1_200, jsonCues[0].startMs)
        assertEquals(2_500, jsonCues[0].endMs)
        assertEquals("Second", jsonCues[1].text)

        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body><div>
                <p begin="00:00:03.000" end="00:00:04.500">TTML <span>line</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val ttmlCues = PodcastTranscriptParser.parseTranscript(ttml, "application/ttml+xml").orEmpty()
        assertEquals(3_000, ttmlCues.single().startMs)
        assertEquals(4_500, ttmlCues.single().endMs)
        assertEquals("TTML line", ttmlCues.single().text)
    }

    @Test
    fun moonshineCompletedLinesBecomeReadableCues() {
        val cue = moonshineLineCue(42, "hello world", 1.0f, 1.2f)
        assertEquals(42L, cue?.first)
        assertEquals("hello world", cue?.second?.text)
        assertEquals(1_000L, cue?.second?.startMs)
        assertEquals(2_200L, cue?.second?.endMs)
        assertEquals(null, moonshineLineCue(1, " ", 0f, 1f))
    }

    @Test
    fun moonshineSupportsEightLanguagesAndTinyByDefault() {
        assertEquals(8, SubtitleLanguages.supported.size)
        assertEquals(SubtitleLanguages.Tagalog, SubtitleLanguages.normalize("fil-PH"))
        assertEquals(SubtitleLanguages.Arabic, SubtitleLanguages.normalize("ara"))
        assertEquals(SubtitleLanguages.Mandarin, SubtitleLanguages.normalize("cmn-Hans"))
        assertEquals(
            listOf(SubtitleModelVariant.TinyStreaming, SubtitleModelVariant.SmallStreaming),
            SubtitleModelVariant.supportedFor(SubtitleLanguages.English)
        )
        assertEquals(
            listOf(SubtitleModelVariant.TinyStreaming),
            SubtitleModelVariant.supportedFor(SubtitleLanguages.Vietnamese)
        )
        SubtitleLanguages.supported.forEach { language ->
            assertEquals(SubtitleModelVariant.TinyStreaming, SubtitleModelVariant.defaultFor(language))
        }
    }

    @Test
    fun streamingMonoResamplerHalvesRateAndAveragesChannels() {
        val resampler = PcmMonoResampler(32_000, 2, 16_000)
        val stereo = shortArrayOf(1_000, 3_000, 1_000, 3_000, 1_000, 3_000, 1_000, 3_000)
        val first = resampler.process(stereo)
        val last = resampler.finish()
        assertEquals(2, first.size + last.size)
        val samples = first + last
        assertEquals(2, samples.size)
        assertTrue(samples.all { kotlin.math.abs(it - 0.06104f) < .001f })
    }

    @Test
    fun streamingPcmChunkerBoundsNativeCallsAndFlushesTheTail() {
        val chunks = mutableListOf<FloatArray>()
        val chunker = StreamingPcmChunker(chunkSamples = 8)
        chunker.feed(FloatArray(5) { it.toFloat() }, chunks::add)
        assertTrue(chunks.isEmpty())
        chunker.feed(FloatArray(5) { (10 + it).toFloat() }, chunks::add)
        assertEquals(listOf(8), chunks.map { it.size })
        chunker.finish(chunks::add)
        assertEquals(listOf(8, 2), chunks.map { it.size })
        assertEquals(floatArrayOf(13f, 14f).toList(), chunks.last().toList())
    }

    @Test
    fun episodeDetailsFillMissingRecognitionAudioWithoutDroppingListMetadata() {
        val listed = PodcastItem(
            id = "123",
            type = "podcast-episodes",
            title = "Listed title",
            author = "Publisher",
            artwork = "https://cdn.example.com/art.jpg",
            audio = "",
            description = "",
            duration = 60_000L,
            feedUrl = ""
        )
        val details = listed.copy(
            title = "",
            audio = "https://cdn.example.com/episode.mp3",
            description = "Full description",
            feedUrl = "https://cdn.example.com/feed.xml",
            guid = "episode-guid"
        )

        val merged = mergeEpisodeMetadata(listed, details)
        assertEquals("Listed title", merged.title)
        assertEquals("https://cdn.example.com/episode.mp3", merged.audio)
        assertEquals("https://cdn.example.com/feed.xml", merged.feedUrl)
        assertEquals("episode-guid", merged.guid)
        assertEquals("Full description", merged.description)
    }

    @Test
    fun moonshineRuntimeDisablesUnusedDecodersAndCpuFanOut() {
        val options = MoonshineRecognitionRuntime.transcriberOptions().associate { it.name to it.value }
        assertEquals("false", options["return_audio_data"])
        assertEquals("false", options["identify_speakers"])
        assertEquals("false", options["word_timestamps"])
        assertEquals("false", options["log_output_text"])
        assertEquals("15", options["vad_max_segment_duration"])
        assertEquals("cpu", options["ort_provider"])
    }

    @Test
    fun moonshineStreamRotationAvoidsSplittingAnActiveSentence() {
        assertFalse(shouldRotateMoonshineStream(299_999L, hasIncompleteLines = false))
        assertTrue(shouldRotateMoonshineStream(300_000L, hasIncompleteLines = false))
        assertFalse(shouldRotateMoonshineStream(359_999L, hasIncompleteLines = true))
        assertTrue(shouldRotateMoonshineStream(360_000L, hasIncompleteLines = true))
    }

    @Test
    fun megaphoneRedirectFallbackUsesTheReachableMediaHost() {
        val source = "https://www.podtrac.com/pts/redirect.mp3/tracking.swap.fm/track/token/" +
            "pscrb.fm/rss/p/mgln.ai/e/495/traffic.megaphone.fm/SBP1110833798.mp3"
        assertEquals(
            "https://traffic.megaphone.fm/SBP1110833798.mp3",
            megaphoneAudioFallback(source)
        )
        assertEquals(null, megaphoneAudioFallback("https://cdn.example.com/audio.mp3"))
    }

    @Test
    fun onDeviceStartUsesCurrentProgressWithAShortContextLeadIn() {
        assertEquals(112_000L, preferredOnDeviceStartMs(120_000L))
        assertEquals(0L, preferredOnDeviceStartMs(5_000L))
    }

    @Test
    fun partialSubtitleCacheIsOnlyReusedInsideItsCoverage() {
        val subtitle = EpisodeSubtitle(
            source = SubtitleSource.OnDevice,
            language = "en",
            cues = listOf(SubtitleCue(112_000L, 115_000L, "current")),
            complete = false,
            coverageStartMs = 112_000L
        )
        assertFalse(subtitleCacheUsableAt(subtitle, 60_000L))
        assertTrue(subtitleCacheUsableAt(subtitle, 112_000L))
        assertTrue(subtitleCacheUsableAt(subtitle.copy(complete = true), 0L))
    }

    @Test
    fun moonshineCueTimesAreOffsetByTheActualDecodedStart() {
        val cue = moonshineLineCue(
            lineId = 5L,
            text = "offset",
            startSeconds = 1.5f,
            durationSeconds = 2f,
            absoluteStartMs = 112_000L
        )
        assertEquals(113_500L, cue?.second?.startMs)
        assertEquals(115_500L, cue?.second?.endMs)
    }

    @Test
    fun partialSubtitleCacheReplacementPreservesCompleteAndEarlierRanges() {
        val partialAt20m = EpisodeSubtitle(
            source = SubtitleSource.OnDevice,
            language = "en",
            cues = listOf(SubtitleCue(1_200_000L, 1_204_000L, "twenty")),
            complete = false,
            coverageStartMs = 1_200_000L
        )
        val partialAt40m = partialAt20m.copy(
            cues = listOf(SubtitleCue(2_400_000L, 2_404_000L, "forty")),
            coverageStartMs = 2_400_000L
        )
        val partialAt10m = partialAt20m.copy(
            cues = listOf(SubtitleCue(600_000L, 604_000L, "ten")),
            coverageStartMs = 600_000L
        )
        val complete = partialAt20m.copy(complete = true, coverageStartMs = 0L)

        assertTrue(shouldReplaceOnDeviceSubtitleCache(null, partialAt20m))
        assertFalse(shouldReplaceOnDeviceSubtitleCache(complete, partialAt10m))
        assertFalse(shouldReplaceOnDeviceSubtitleCache(complete, complete))
        assertTrue(shouldReplaceOnDeviceSubtitleCache(partialAt20m, complete))
        assertTrue(shouldReplaceOnDeviceSubtitleCache(partialAt20m, partialAt10m))
        assertTrue(shouldReplaceOnDeviceSubtitleCache(partialAt20m, partialAt20m))
        assertFalse(shouldReplaceOnDeviceSubtitleCache(partialAt20m, partialAt40m))
    }

    @Test
    fun sequentialFallbackSkipsPcmBeforeTheRequestedStart() {
        val samples = FloatArray(32_000) { it.toFloat() }
        val trimmed = trimPcmToStart(
            timestampMs = 0L,
            samples = samples,
            startMs = 500L,
            sampleRate = 16_000
        )
        assertEquals(500L, trimmed?.first)
        assertEquals(24_000, trimmed?.second?.size)
        assertEquals(null, trimPcmToStart(0L, samples, 2_000L, 16_000))
        assertEquals(
            3_000L to samples,
            trimPcmToStart(3_000L, samples, 2_000L, 16_000)
        )
    }
}
