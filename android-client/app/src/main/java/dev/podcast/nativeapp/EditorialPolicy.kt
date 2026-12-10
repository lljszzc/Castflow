package dev.podcast.nativeapp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Only editorial UI headings are normalized; programme names retain their original spelling.
private val editorialSimplifications = mapOf(
    '兒' to '儿', '創' to '创', '靈' to '灵', '說' to '说', '書' to '书',
    '語' to '语', '談' to '谈', '樂' to '乐', '紀' to '纪', '錄' to '录',
    '個' to '个', '誌' to '志', '係' to '系', '關' to '关', '氣' to '气', '實' to '实',
    '習' to '习', '閒' to '闲', '業' to '业', '體' to '体', '會' to '会',
    '熱' to '热', '門' to '门', '節' to '节', '單' to '单', '訂' to '订',
    '閱' to '阅', '繼' to '继', '續' to '续', '聽' to '听', '發' to '发',
    '現' to '现', '學' to '学', '歷' to '历', '藝' to '艺', '術' to '术',
    '與' to '与', '類' to '类', '別' to '别', '為' to '为', '愛' to '爱',
    '歡' to '欢', '薦' to '荐', '選' to '选', '訊' to '讯', '聞' to '闻',
    '運' to '运', '動' to '动', '遊' to '游', '戲' to '戏', '電' to '电',
    '視' to '视', '應' to '应', '該' to '该', '儲' to '储'
)

fun editorialTitle(title: String): String {
    return buildString(title.length) {
        for (c in title.trim()) {
            append(editorialSimplifications[c] ?: c)
        }
    }
}
fun uniqueEditorialSections(sections: List<EditorialSection>): List<EditorialSection> {
    val result = linkedMapOf<String,EditorialSection>()
    sections.forEach { section ->
        val title = editorialTitle(section.title)
        val previous = result[title]
        result[title] = if(previous == null) section.copy(title = title) else previous.copy(items = (previous.items+section.items).distinctBy { it.type+":"+it.id })
    }
    return result.values.toList()
}

enum class DiscoveryChart(val shelfId: String, val section: String, val title: String) {
    Shows("chart-shows", "节目", "热门节目排行"),
    Episodes("chart-episodes", "单集", "热门单集排行"),
    Subscribers("chart-subscribers", "订阅节目", "订阅节目排行")
}

fun mergeDiscovery(previews: List<EditorialSection>, editorial: List<EditorialSection>): List<EditorialSection> {
    val byTitle = editorial.associateBy { editorialTitle(it.title) }
    val titles = previews.map { it.title }.toSet()
    return previews.map { preview ->
        if (preview.items.isEmpty()) preview.copy(items = byTitle[preview.title]?.items.orEmpty().take(6)) else preview
    } + editorial.filter { editorialTitle(it.title) !in titles }
}

internal fun shelfCardWidth(availableWidth: Dp, spacing: Dp = 12.dp): Dp =
    ((availableWidth - spacing * 2) / 2.35f).coerceIn(108.dp, 138.dp)

internal fun visibleThirdCardWidth(availableWidth: Dp, spacing: Dp = 12.dp): Dp =
    (availableWidth - shelfCardWidth(availableWidth, spacing) * 2 - spacing * 2).coerceAtLeast(0.dp)
