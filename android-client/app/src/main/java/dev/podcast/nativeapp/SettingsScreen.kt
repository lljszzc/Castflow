package dev.podcast.nativeapp

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.hazeSource

@Composable
fun SettingsScreen(
    themeSelection: ThemeSelection,
    onThemeSelection: (ThemeSelection) -> Unit,
    region: String,
    signedIn: Boolean,
    preferences: LibraryPreferences,
    player: Player?,
    subtitles: SubtitleManager,
    autoCheckUpdatesEnabled: Boolean,
    onAutoCheckUpdatesChanged: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onManageDownloads: () -> Unit,
    onManageAccount: () -> Unit,
    onCheckUpdate: () -> Unit
) {
    val colors = CastflowTokens.colors
    val context = LocalContext.current
    BackHandler(onBack = onDismiss)
    var wifiOnly by remember { mutableStateOf(preferences.prefs.getBoolean("wifiOnly", true)) }
    var speed by remember { mutableStateOf(preferences.prefs.getFloat("speed", 1f)) }
    val onDeviceSubtitles by subtitles.enabled.collectAsStateWithLifecycle()
    val subtitleLanguage by subtitles.language.collectAsStateWithLifecycle()
    val subtitleVariant by subtitles.variant.collectAsStateWithLifecycle()
    val subtitleModel by subtitles.modelState.collectAsStateWithLifecycle()
    var showSubtitleLanguage by remember { mutableStateOf(false) }
    var showSubtitleVariant by remember { mutableStateOf(false) }
    val settingsGlass = LocalGlassState.current

    Surface(
        Modifier.fillMaxSize(),
        color = colors.background,
        contentColor = colors.text
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .hazeSource(settingsGlass, zIndex = 2f)
                // The source must wrap the opaque page background or lower app layers bleed through.
                .background(colors.background)
        ) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            SettingsHeader(onDismiss)
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp)
                    .padding(bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
            AppIdentityCard()
            SettingsSectionLabel("外观")
            SettingsCard {
                ThemeChoiceRow(
                    title = "跟随系统",
                    subtitle = "使用设备的外观设置",
                    selected = themeSelection.mode == ThemeMode.FollowSystem,
                    onClick = { onThemeSelection(themeSelection.copy(mode = ThemeMode.FollowSystem)) }
                )
                SettingsDivider()
                ThemeChoiceRow(
                    title = "浅色",
                    subtitle = "保持明亮界面",
                    selected = themeSelection.mode == ThemeMode.Light,
                    onClick = { onThemeSelection(themeSelection.copy(mode = ThemeMode.Light)) }
                )
                SettingsDivider()
                ThemeChoiceRow(
                    title = "深色",
                    subtitle = "手动使用深色界面",
                    selected = themeSelection.mode == ThemeMode.Dark,
                    onClick = { onThemeSelection(themeSelection.copy(mode = ThemeMode.Dark)) }
                )
            }
            SettingsSectionLabel("深色外观")
            SettingsCard {
                ThemeChoiceRow(
                    title = "深灰色",
                    subtitle = "柔和的中性深灰背景",
                    selected = themeSelection.darkTheme == DarkTheme.DarkGray,
                    onClick = { onThemeSelection(themeSelection.copy(darkTheme = DarkTheme.DarkGray)) }
                )
                SettingsDivider()
                ThemeChoiceRow(
                    title = "OLED 纯黑",
                    subtitle = "纯黑背景，适合 OLED 屏幕",
                    selected = themeSelection.darkTheme == DarkTheme.OledBlack,
                    onClick = { onThemeSelection(themeSelection.copy(darkTheme = DarkTheme.OledBlack)) }
                )
            }
            SettingsSectionLabel("播放设置")
            SettingsCard {
                SettingsActionRow(
                    title = "默认播放速度",
                    subtitle = "${speed}×",
                    icon = Icons.Rounded.Speed,
                    onClick = {
                        speed = when {
                            speed < 1.125f -> 1.25f
                            speed < 1.375f -> 1.5f
                            speed < 1.75f -> 2f
                            else -> 1f
                        }
                        preferences.prefs.edit { putFloat("speed", speed) }
                        player?.setPlaybackSpeed(speed)
                    }
                )
                SettingsDivider()
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(1f, 1.25f, 1.5f, 2f).forEach { option ->
                        SpeedChoice(
                            speed = option,
                            selected = speed == option,
                            modifier = Modifier.weight(1f)
                        ) {
                            speed = option
                            preferences.prefs.edit { putFloat("speed", option) }
                            player?.setPlaybackSpeed(option)
                        }
                    }
                }
            }
            SettingsSectionLabel("字幕")
            SettingsCard {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SettingsIcon(Icons.Rounded.Subtitles)
                    Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
                        LocalizedText("端侧字幕", fontSize = 18.sp)
                        LocalizedText(
                            "原生字幕默认启用；端侧识别使用 Moonshine 模型，可能增加耗电",
                            color = colors.secondaryText,
                            fontSize = 13.sp
                        )
                    }
                    GlassToggle(
                        checked = onDeviceSubtitles,
                        onCheckedChange = subtitles::setOnDeviceEnabled
                    )
                }
                SettingsDivider()
                SettingsActionRow(
                    title = "端侧识别语言",
                    subtitle = SubtitleLanguages.displayName(subtitleLanguage),
                    icon = Icons.Rounded.Language,
                    onClick = { if (!subtitleModel.busy) showSubtitleLanguage = true }
                )
                SettingsDivider()
                SettingsActionRow(
                    title = "模型规格",
                    subtitle = if (subtitleVariant == SubtitleModelVariant.TinyStreaming) {
                        "Tiny · 更省电"
                    } else {
                        "Small · 更准确"
                    },
                    icon = Icons.Rounded.Tune,
                    onClick = { if (!subtitleModel.busy) showSubtitleVariant = true }
                )
                SettingsDivider()
                SettingsActionRow(
                    title = "Moonshine 模型",
                    subtitle = when {
                        subtitleModel.busy ->
                            "端侧模型下载中 ${(subtitleModel.downloadProgress * 100).toInt()}%"
                        subtitleModel.ready ->
                            "已下载 · ${Formatter.formatShortFileSize(context, subtitleModel.storageBytes)}"
                        subtitleModel.error != null -> subtitleModel.error.orEmpty()
                        subtitleModel.storageBytes > 0 ->
                            "未下载 · ${Formatter.formatShortFileSize(context, subtitleModel.storageBytes)}"
                        subtitleModel.expectedBytes > 0 ->
                            "未下载 · ${Formatter.formatShortFileSize(context, subtitleModel.expectedBytes)}"
                        else -> "未下载"
                    },
                    icon = Icons.Rounded.Download,
                    onClick = {
                        if (subtitleModel.busy) {
                            Unit
                        } else if (subtitleModel.ready) {
                            subtitles.deleteModel()
                        } else {
                            subtitles.clearModelError()
                            subtitles.downloadModel()
                        }
                    }
                ) {
                    LocalizedText(
                        when {
                            subtitleModel.busy -> "下载中"
                            subtitleModel.ready -> "删除"
                            else -> "下载"
                        },
                        color = if (subtitleModel.ready) colors.error else colors.accent,
                        fontSize = 13.sp
                    )
                }
                if (subtitleModel.busy) {
                    LinearProgressIndicator(
                        progress = { subtitleModel.downloadProgress },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        color = colors.accent,
                        trackColor = colors.accentContainer
                    )
                }
            }
            SettingsSectionLabel("下载")
            SettingsCard {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SettingsIcon(Icons.AutoMirrored.Rounded.VolumeUp)
                    Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
                        LocalizedText("仅 Wi-Fi 下载", fontSize = 18.sp)
                        LocalizedText("避免使用移动数据下载音频", color = colors.secondaryText, fontSize = 13.sp)
                    }
                    GlassToggle(
                        checked = wifiOnly,
                        onCheckedChange = {
                            wifiOnly = it
                            preferences.prefs.edit { putBoolean("wifiOnly", it) }
                        }
                    )
                }
                SettingsDivider()
                SettingsActionRow(
                    title = "管理下载",
                    subtitle = "查看本机已下载单集",
                    icon = Icons.Rounded.Download,
                    onClick = onManageDownloads
                )
            }
            SettingsSectionLabel("账户")
            SettingsCard {
                SettingsActionRow(
                    title = "Apple 账户",
                    subtitle = if (signedIn) "已登录 · 地区 ${region.uppercase()}" else "未登录",
                    icon = Icons.Rounded.Person,
                    onClick = onManageAccount
                )
            }
            SettingsSectionLabel("应用")
            SettingsCard {
                SettingsActionRow(
                    title = "检查更新",
                    subtitle = "获取最新版本与更新日志",
                    icon = Icons.Rounded.Refresh,
                    onClick = onCheckUpdate
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LocalizedText(
                            "v${BuildConfig.VERSION_NAME}",
                            color = colors.secondaryText,
                            fontSize = 13.sp,
                            maxLines = 1
                        )
                        LocalizedIcon(Icons.Rounded.ChevronRight, null, tint = colors.secondaryText)
                    }
                }
                SettingsDivider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 72.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SettingsIcon(Icons.Rounded.Autorenew)
                    Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
                        LocalizedText("自动检查更新（每 48 小时）", fontSize = 18.sp)
                        LocalizedText(
                            "仅在应用启动时静默检测",
                            color = colors.secondaryText,
                            fontSize = 13.sp
                        )
                    }
                    GlassToggle(
                        checked = autoCheckUpdatesEnabled,
                        onCheckedChange = onAutoCheckUpdatesChanged
                    )
                }
            }
                LocalizedText(
                "下载、播放进度与界面设置保存在本机；账户凭据仅保留在 Apple 官方登录会话中。",
                color = colors.secondaryText,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                )
            }
        }
        }
    }
    if (showSubtitleLanguage) {
        SoftOptions(
            "端侧识别语言",
            SubtitleLanguages.supported.map { code ->
                SubtitleLanguages.displayName(code) to {
                    subtitles.setLanguage(code)
                    showSubtitleLanguage = false
                }
            },
            { showSubtitleLanguage = false }
        )
    }
    if (showSubtitleVariant) {
        SoftOptions(
            "模型规格",
            SubtitleModelVariant.supportedFor(subtitleLanguage).map { variant ->
                (if (variant == SubtitleModelVariant.TinyStreaming) {
                    "Tiny · 更省电"
                } else {
                    "Small · 更准确"
                }) to {
                    subtitles.setVariant(variant)
                    showSubtitleVariant = false
                }
            },
            { showSubtitleVariant = false }
        )
    }
}

@Composable
private fun SettingsHeader(onDismiss: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(76.dp).padding(horizontal = 14.dp)) {
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .size(48.dp)
                .glassTap(onDismiss),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(CastflowTokens.colors.muted)
                    .border(.75.dp, CastflowTokens.colors.glassBorder, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                LocalizedIcon(Icons.AutoMirrored.Rounded.ArrowBack, "返回")
            }
        }
        LocalizedText(
            "设置",
            Modifier.align(Alignment.Center),
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun AppIdentityCard() {
    val colors = CastflowTokens.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.muted)
            .padding(horizontal = 18.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(44.dp)
                .background(colors.accentContainer, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            LocalizedIcon(Icons.AutoMirrored.Rounded.VolumeUp, null, Modifier.size(24.dp), tint = colors.accent)
        }
        Column(Modifier.padding(start = 14.dp)) {
            LocalizedText("Castflow", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            LocalizedText(
                "版本 ${BuildConfig.VERSION_NAME}",
                color = colors.secondaryText,
                fontSize = 13.sp
            )
        }
    }
}

@Composable
private fun SettingsSectionLabel(text: String) {
    LocalizedText(
        text,
        color = CastflowTokens.colors.secondaryText,
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp)
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    val colors = CastflowTokens.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.muted)
    ) {
        content()
    }
}

@Composable
private fun SettingsActionRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit = {
        LocalizedIcon(
            Icons.Rounded.ChevronRight,
            null,
            tint = CastflowTokens.colors.secondaryText
        )
    }
) {
    val colors = CastflowTokens.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .glassTap(onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingsIcon(icon)
        Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
            LocalizedText(title, fontSize = 18.sp)
            LocalizedText(subtitle, color = colors.secondaryText, fontSize = 13.sp)
        }
        trailing()
    }
}

@Composable
private fun ThemeChoiceRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = CastflowTokens.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 62.dp)
            .glassTap(onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            LocalizedText(title, fontSize = 18.sp)
            LocalizedText(subtitle, color = colors.secondaryText, fontSize = 13.sp)
        }
        SettingsSelectionDot(selected)
    }
}

@Composable
private fun SettingsSelectionDot(selected: Boolean) {
    val colors = CastflowTokens.colors
    Box(
        Modifier
            .size(24.dp)
            .border(1.dp, if (selected) colors.accent else colors.dividerStrong, CircleShape)
            .padding(5.dp),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Box(Modifier.fillMaxSize().background(colors.accent, CircleShape))
        }
    }
}

@Composable
private fun SettingsIcon(icon: ImageVector) {
    val colors = CastflowTokens.colors
    Box(
        Modifier
            .size(34.dp)
            .background(colors.elevated.copy(alpha = if (colors.isDark) .50f else .68f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        LocalizedIcon(icon, null, Modifier.size(20.dp), tint = colors.text)
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        Modifier.padding(start = 63.dp, end = 16.dp),
        color = CastflowTokens.colors.divider
    )
}

@Composable
private fun SpeedChoice(
    speed: Float,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = CastflowTokens.colors
    Box(
        modifier
            .height(42.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) colors.accentContainer else colors.elevated.copy(alpha = .46f))
            .border(
                1.dp,
                if (selected) colors.choiceBorder else Color.Transparent,
                RoundedCornerShape(14.dp)
            )
            .glassTap(onClick),
        contentAlignment = Alignment.Center
    ) {
        LocalizedText(
            "${speed}×",
            color = if (selected) colors.accent else colors.text,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}
