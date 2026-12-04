package dev.podcast.nativeapp

data class CachedPage(
    val rows: List<PodcastItem>,
    val shelves: List<EditorialSection>,
    val categories: List<BrowseCategory>,
    val warning: String,
    val cursors: List<String>,
    val time: Long = android.os.SystemClock.elapsedRealtime()
)

internal object PageMemory {
    private var accountDigest: ByteArray? = null
    val positions = mutableMapOf<String, Pair<Int, Int>>()
    val pages = object : LinkedHashMap<String, CachedPage>(24, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedPage>?) = size > 24
    }

    fun validate(token: String?): Boolean {
        val digest = token?.let { java.security.MessageDigest.getInstance("SHA-256").digest(it.toByteArray()) }
        if (accountDigest.contentEquals(digest)) return false
        pages.clear()
        positions.clear()
        accountDigest = digest
        return true
    }

    fun clear() {
        accountDigest = null
        pages.clear()
        positions.clear()
    }
}
