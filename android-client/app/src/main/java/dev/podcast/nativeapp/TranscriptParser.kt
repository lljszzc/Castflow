package dev.podcast.nativeapp

import java.io.StringReader
import java.net.URI
import java.util.Locale
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import org.w3c.dom.Node

enum class SubtitleSource {
    Native,
    OnDevice
}

data class SubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

data class EpisodeSubtitle(
    val source: SubtitleSource,
    val language: String,
    val cues: List<SubtitleCue>,
    val complete: Boolean = true,
    val coverageStartMs: Long = 0L
)

data class TranscriptRef(
    val url: String,
    val type: String? = null,
    val language: String? = null
)

data class FeedEpisodeTranscripts(
    val guid: String? = null,
    val link: String? = null,
    val audioUrl: String? = null,
    val title: String? = null,
    val transcripts: List<TranscriptRef> = emptyList()
)

data class PodcastFeedTranscripts(
    val channelLanguage: String? = null,
    val episodes: List<FeedEpisodeTranscripts> = emptyList()
)

internal data class EpisodeTranscriptKeys(
    val audioUrl: String,
    val guid: String,
    val title: String
)

object PodcastTranscriptParser {
    private const val defaultCueDurationMs = 4_000L
    private val timingLine = Regex(
        """(\d{1,2}:)?\d{1,2}:\d{2}[.,]\d{1,3}\s*-->\s*(\d{1,2}:)?\d{1,2}:\d{2}[.,]\d{1,3}"""
    )
    private val timeExpression = Regex(
        """(?:(\d{1,2}):)?(\d{1,2}):(\d{2})(?:[.,](\d{1,3}))?"""
    )
    private val htmlTagRegex = Regex("<[^>]*>")
    private val whitespaceRegex = Regex("\\s+")
    private val durationUnitRegex = Regex("""^([0-9]+(?:\.[0-9]+)?)(ms|s|m|h)$""", RegexOption.IGNORE_CASE)
    private val nonAlphaNumRegex = Regex("[^\\p{L}\\p{N}]+")

    fun extractFeedTranscripts(xml: String): PodcastFeedTranscripts {
        if (xml.isBlank()) return PodcastFeedTranscripts()
        val document = parseXml(xml)
        val channel = document.getElementsByTagName("channel").item(0) as? Element
        val channelLanguage = channel?.let { firstChildText(it, "language") }
        val itemNodes = document.getElementsByTagName("item")
        val episodes = (0 until itemNodes.length).mapNotNull { index ->
            val item = itemNodes.item(index) as? Element ?: return@mapNotNull null
            val guid = firstChildText(item, "guid")
            val link = firstChildText(item, "link")
            val title = firstChildText(item, "title")
            val enclosure = firstChildElement(item, "enclosure")
            val audioUrl = enclosure?.getAttribute("url")?.trim()?.takeIf(String::isNotEmpty)
                ?: firstChildElement(item, "content")?.getAttribute("url")?.trim()?.takeIf(String::isNotEmpty)
            val refs = descendants(item, "transcript").mapNotNull { node ->
                val url = node.getAttribute("url").trim().ifBlank { node.getAttribute("href").trim() }
                if (url.isEmpty()) null else TranscriptRef(
                    url = url,
                    type = node.getAttribute("type").trim().takeIf(String::isNotEmpty)?.lowercase(Locale.ROOT),
                    language = node.getAttribute("language").trim().takeIf(String::isNotEmpty)
                )
            }
            if (guid == null && link == null && audioUrl == null && title == null && refs.isEmpty()) null
            else FeedEpisodeTranscripts(guid, link, audioUrl, title, refs)
        }
        return PodcastFeedTranscripts(channelLanguage, episodes)
    }

    fun bestSyncedRef(refs: List<TranscriptRef>, preferredLanguage: String? = null): TranscriptRef? {
        val language = preferredLanguage?.substringBefore('-')?.substringBefore('_')?.lowercase(Locale.ROOT)
        fun normalizedType(value: String?): String? = value?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
        val preferred = language?.let { base ->
            refs.firstOrNull {
                normalizedType(it.type) in syncedTypes && it.language?.lowercase(Locale.ROOT)
                    ?.substringBefore('-')?.substringBefore('_') == base
            }
        }
        if (preferred != null) return preferred
        syncedTypes.firstNotNullOfOrNull { type -> refs.firstOrNull { normalizedType(it.type) == type } }?.let { return it }
        return refs.firstOrNull { it.type == null && looksSynced(it.url) }
            ?: refs.firstOrNull { looksSynced(it.url) }
    }

    internal fun findEpisode(
        feed: PodcastFeedTranscripts,
        keys: EpisodeTranscriptKeys
    ): FeedEpisodeTranscripts? {
        val audio = normalizeMediaUrl(keys.audioUrl)
        val guid = keys.guid.trim()
        val title = normalizedTitle(keys.title)
        return feed.episodes.firstOrNull { guid.isNotBlank() && it.guid?.trim() == guid }
            ?: feed.episodes.firstOrNull { audio.isNotBlank() && normalizeMediaUrl(it.audioUrl.orEmpty()) == audio }
            ?: feed.episodes.firstOrNull { title.isNotBlank() && normalizedTitle(it.title.orEmpty()) == title }
    }

    fun parseTranscript(content: String, declaredType: String?): List<SubtitleCue>? {
        val type = declaredType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
        val trimmed = content.trimStart()
        return when {
            type == "text/vtt" || trimmed.startsWith("WEBVTT", ignoreCase = true) -> parseTimedCueBlocks(content)
            type == "application/x-subrip" || type == "text/srt" -> parseTimedCueBlocks(content)
            type == "application/json" -> parsePodcastIndexJson(content)
            type in ttmlTypes || trimmed.startsWith("<tt", ignoreCase = true) -> parseTtml(content)
            else -> when {
                trimmed.startsWith("{") -> parsePodcastIndexJson(content)
                timingLine.containsMatchIn(content.take(8_192)) -> parseTimedCueBlocks(content)
                trimmed.startsWith("<") -> parseTtml(content)
                else -> null
            }
        }
    }

    fun parseTimedCueBlocks(content: String): List<SubtitleCue> {
        val lines = content.lineSequence().toList()
        val cues = mutableListOf<SubtitleCue>()
        var index = 0
        while (index < lines.size) {
            val line = lines[index].trimEnd()
            if (!timingLine.containsMatchIn(line)) {
                index++
                continue
            }
            val parts = line.split("-->")
            val start = parseTimestamp(parts.getOrNull(0).orEmpty())
            val end = parseTimestamp(parts.getOrNull(1).orEmpty())
            if (start == null || end == null) {
                index++
                continue
            }
            index++
            val payload = StringBuilder()
            while (index < lines.size) {
                val value = lines[index]
                if (value.isBlank() || timingLine.containsMatchIn(value.trimEnd())) break
                if (payload.isNotEmpty()) payload.append('\n')
                payload.append(value.trim())
                index++
            }
            val text = cleanCueText(payload.toString())
            if (text.isNotBlank()) cues += SubtitleCue(start, maxOf(start, end), text)
        }
        return cues
    }

    fun parsePodcastIndexJson(content: String): List<SubtitleCue>? {
        val segments = runCatching { JSONObject(content).optJSONArray("segments") }.getOrNull() ?: return null
        val values = mutableListOf<Triple<Long, Long?, String>>()
        for (index in 0 until segments.length()) {
            val segment = segments.optJSONObject(index) ?: continue
            val start = segment.optDouble("startTime", Double.NaN)
                .takeIf(Double::isFinite) ?: segment.optDouble("start", Double.NaN).takeIf(Double::isFinite) ?: continue
            val end = segment.optDouble("endTime", Double.NaN).takeIf(Double::isFinite)
                ?: segment.optDouble("end", Double.NaN).takeIf(Double::isFinite)
            val body = segment.optString("body").ifBlank { segment.optString("text") }
            val text = cleanCueText(body)
            if (text.isNotBlank()) values += Triple((start * 1_000).toLong(), end?.let { (it * 1_000).toLong() }, text)
        }
        return values.mapIndexedNotNull { index, (start, end, text) ->
            val resolvedEnd = end ?: values.getOrNull(index + 1)?.first?.minus(1) ?: start + defaultCueDurationMs
            text.takeIf(String::isNotBlank)?.let { SubtitleCue(start, maxOf(start, resolvedEnd), it) }
        }
    }

    fun parseTtml(content: String): List<SubtitleCue>? = runCatching {
        val document = parseXml(content)
        val paragraphs = descendants(document.documentElement, "p")
        paragraphs.mapNotNull { paragraph ->
            val begin = parseTimestamp(paragraph.getAttribute("begin")) ?: return@mapNotNull null
            val end = parseTimestamp(paragraph.getAttribute("end"))
                ?: parseTimestamp(paragraph.getAttribute("dur"))?.let { begin + it }
                ?: begin + defaultCueDurationMs
            val text = cleanCueText(paragraph.textContent.orEmpty())
            if (text.isBlank()) null else SubtitleCue(begin, maxOf(begin, end), text)
        }.sortedBy { it.startMs }
    }.getOrNull()

    fun cleanCueText(raw: String): String = raw
        .lineSequence()
        .map { line -> line.replace(htmlTagRegex, "").trim() }
        .filter(String::isNotEmpty)
        .joinToString(" ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
        .replace(whitespaceRegex, " ")
        .trim()

    private fun parseTimestamp(raw: String): Long? {
        val cleaned = raw.trim().substringBefore(' ')
        if (cleaned.isBlank()) return null
        cleaned.toDoubleOrNull()?.let { return (it * 1_000).toLong().coerceAtLeast(0) }
        durationUnitRegex
            .find(cleaned)?.let { match ->
                val value = match.groupValues[1].toDoubleOrNull() ?: return@let
                val multiplier = when (match.groupValues[2].lowercase(Locale.ROOT)) {
                    "h" -> 3_600_000.0
                    "m" -> 60_000.0
                    "s" -> 1_000.0
                    else -> 1.0
                }
                return (value * multiplier).toLong().coerceAtLeast(0)
            }
        val match = timeExpression.find(cleaned) ?: return null
        val hours = match.groupValues[1].toLongOrNull() ?: 0L
        val minutes = match.groupValues[2].toLongOrNull() ?: return null
        val seconds = match.groupValues[3].toLongOrNull() ?: return null
        val millis = match.groupValues[4].padEnd(3, '0').toLongOrNull() ?: 0L
        return ((hours * 3_600 + minutes * 60 + seconds) * 1_000) + millis
    }

    private fun parseXml(value: String): org.w3c.dom.Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "") }
            runCatching { setAttribute("http://javax.xml.XMLConstants/property/accessExternalSchema", "") }
        }
        return factory.newDocumentBuilder().parse(org.xml.sax.InputSource(StringReader(value)))
    }

    private fun firstChildElement(parent: Element, localName: String): Element? =
        descendants(parent, localName).firstOrNull()

    private fun firstChildText(parent: Element, localName: String): String? =
        firstChildElement(parent, localName)?.textContent?.trim()?.takeIf(String::isNotEmpty)

    private fun descendants(parent: Node, localName: String): List<Element> {
        val nodes = parent.ownerDocument?.getElementsByTagNameNS("*", localName)
        if (nodes != null && parent === parent.ownerDocument?.documentElement) {
            return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
        }
        val result = mutableListOf<Element>()
        fun walk(node: Node) {
            for (index in 0 until node.childNodes.length) {
                val child = node.childNodes.item(index)
                if (child is Element) {
                    val name = child.localName ?: child.nodeName.substringAfter(':')
                    if (name.equals(localName, ignoreCase = true)) result += child
                    walk(child)
                }
            }
        }
        walk(parent)
        return result
    }

    private fun normalizeMediaUrl(value: String): String = runCatching {
        val uri = URI(value.trim())
        if (uri.scheme.isNullOrBlank() || uri.host.isNullOrBlank()) value.trim()
        else "${uri.scheme.lowercase(Locale.ROOT)}://${uri.host.lowercase(Locale.ROOT)}${uri.path.orEmpty()}"
    }.getOrDefault(value.trim())

    private fun normalizedTitle(value: String): String =
        cleanCueText(value).lowercase(Locale.ROOT).replace(nonAlphaNumRegex, "")

    private fun looksSynced(url: String): Boolean {
        val path = runCatching { URI(url).path.orEmpty() }.getOrDefault(url).lowercase(Locale.ROOT)
        return path.endsWith(".vtt") || path.endsWith(".srt") || path.endsWith(".json") || path.endsWith(".ttml") || path.endsWith(".xml")
    }

    private val syncedTypes = listOf(
        "text/vtt",
        "application/x-subrip",
        "text/srt",
        "application/json",
        "application/ttml+xml",
        "application/xml",
        "text/xml"
    )
    private val ttmlTypes = setOf("application/ttml+xml", "application/xml", "text/xml")
}
