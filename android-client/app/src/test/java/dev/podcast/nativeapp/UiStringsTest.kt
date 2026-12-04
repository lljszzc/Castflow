package dev.podcast.nativeapp

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UiStringsTest {
    private fun resourceKeys(path: String): Set<String> {
        val file = sequenceOf(File(path), File("app/$path")).firstOrNull(File::isFile)
            ?: error("Missing resource file: $path")
        return Regex("""<string\s+name="([^"]+)"""")
            .findAll(file.readText())
            .map { it.groupValues[1] }
            .toSet()
    }

    @Test
    fun localizedStringKeySetsMatch() {
        val english = resourceKeys("src/main/res/values/strings.xml")
        val simplified = resourceKeys("src/main/res/values-zh/strings.xml")
        val traditional = resourceKeys("src/main/res/values-b+zh+Hant/strings.xml")

        assertEquals(english, simplified)
        assertEquals(english, traditional)
    }

    @Test
    fun uiStringMappingsHaveUniqueKeys() {
        val keys = uiStringMappings.map { it.first }
        assertEquals(keys.size, keys.distinct().size)
    }

    @Test
    fun playbackButtonAndSettingsHeadingUseDistinctResources() {
        assertEquals(R.string.ui_025, uiStringResource("播放"))
        assertEquals(R.string.ui_157, uiStringResource("播放设置"))
        assertTrue(uiStringResource("播放") != uiStringResource("播放设置"))
    }

    @Test
    fun userFacingServiceAndUpdateFailuresAreMapped() {
        assertEquals(R.string.ui_118, uiStringResource("暂时无法获取服务令牌"))
        assertEquals(R.string.ui_182, uiStringResource("暂时无法获取服务配置"))
        assertEquals(R.string.ui_183, uiStringResource("GitHub 请求失败（%s）"))
        assertEquals(R.string.ui_184, uiStringResource("GitHub 下载失败（%s）"))
        assertEquals(R.string.ui_185, uiStringResource("更新安装包无效"))
        assertEquals(R.string.ui_186, uiStringResource("版本号不是有效的 SemVer"))
    }

    @Test
    fun simplifiedAndTraditionalEditorialHeadingsResolveToTheSameResources() {
        assertEquals(R.string.category_25, uiStringResource("紀錄片"))
        assertEquals(R.string.category_25, uiStringResource("纪录片"))
        assertEquals(R.string.category_29, uiStringResource("語言學習"))
        assertEquals(R.string.category_29, uiStringResource("语言学习"))
    }

    @Test
    fun chineseUiAndErrorLiteralsHavePresentationMappings() {
        val sourceRoot = sequenceOf(
            File("src/main/java/dev/podcast/nativeapp"),
            File("app/src/main/java/dev/podcast/nativeapp")
        ).first(File::isDirectory)
        val literals = sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name != "UiStrings.kt" }
            .flatMap { file ->
                file.readLines().asSequence().mapIndexed { index, line ->
                    Triple(file, index + 1, line)
                }
            }
            .flatMap { (file, line, text) ->
                Regex(""""((?:\\.|[^"\\])*)"""")
                    .findAll(text)
                    .map { match -> Triple(file, line, match.groupValues[1]) }
            }
            .filter { (_, _, text) ->
                text.any { it.code in 0x3400..0x9FFF } && '$' !in text
            }
            .toList()

        literals.forEach { (file, line, text) ->
            assertTrue(
                "${file.path}:$line has no UI string mapping: $text",
                hasUiStringMapping(text)
            )
        }
    }
}
