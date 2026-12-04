package dev.podcast.nativeapp

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.launch

@Composable
fun UpdateDialog(
    updater: AppUpdater,
    glassState: HazeState? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val colors = CastflowTokens.colors
    val scope = rememberCoroutineScope()
    val updateState by updater.state.collectAsState()
    var checkedVersion by remember { mutableStateOf<String?>(null) }
    var permissionRequested by remember { mutableStateOf(false) }
    var installError by remember { mutableStateOf<String?>(null) }

    suspend fun checkNow() {
        checkedVersion = null
        permissionRequested = false
        installError = null
        when (val result = updater.checkForUpdates()) {
            is UpdateCheckResult.UpToDate -> checkedVersion = result.versionName
            is UpdateCheckResult.Available,
            is UpdateCheckResult.Failed -> Unit
        }
    }

    fun install() {
        when (val result = updater.installReadyApk()) {
            InstallLaunchResult.Launched -> {
                permissionRequested = false
                installError = null
            }
            InstallLaunchResult.NeedsUnknownSourcesPermission -> {
                permissionRequested = true
                installError = null
            }
            is InstallLaunchResult.Failed -> installError = result.reason
        }
    }

    fun openGitHub(url: String) {
        if (!GitHubUpdateUrls.isAllowedReleasePage(url)) {
            Toast.makeText(context, uiText("无法打开 GitHub", context), Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, url.toUri())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            Toast.makeText(context, uiText("无法打开浏览器", context), Toast.LENGTH_SHORT).show()
        }
    }

    fun copyGitHub(url: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("GitHub Release", url))
        Toast.makeText(context, uiText("已复制链接", context), Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(Unit) {
        val current = updater.state.value
        if (current == UpdateState.Idle) {
            checkNow()
        }
    }

    CompositionLocalProvider(LocalGlassState provides (glassState ?: LocalGlassState.current)) {
        SoftSheet(onDismissRequest = onDismiss) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                LocalizedText("检查更新", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                when (val current = updateState) {
                    UpdateState.Idle -> {
                        val version = checkedVersion
                        if (version == null) {
                            LocalizedText("正在检查更新", color = colors.secondaryText)
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = colors.accent,
                                trackColor = colors.accentContainer
                            )
                        } else {
                            LocalizedText("已是最新版本", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            LocalizedText("版本 $version", color = colors.secondaryText)
                            SoftTextButton(onClick = { scope.launch { checkNow() } }) {
                                LocalizedText("再次检查")
                            }
                        }
                    }
                    UpdateState.Checking -> {
                        LocalizedText("正在检查更新", color = colors.secondaryText)
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = colors.accent,
                            trackColor = colors.accentContainer
                        )
                    }
                    is UpdateState.Available -> {
                        ReleaseDetails(current.release)
                        val asset = current.release.apkAsset
                        if (asset == null) {
                            LocalizedText(
                                "此版本未提供可下载的安装包",
                                color = colors.secondaryText
                            )
                        } else {
                            SoftFilledButton(
                                onClick = updater::startDownload,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                LocalizedText("立即更新")
                            }
                        }
                        SoftTextButton(onClick = { openGitHub(current.release.htmlUrl) }) {
                            LocalizedText("前往 GitHub 下载")
                        }
                        SoftTextButton(onClick = { copyGitHub(current.release.htmlUrl) }) {
                            LocalizedText("复制链接")
                        }
                    }
                    is UpdateState.Downloading -> {
                        updater.availableRelease?.let { ReleaseDetails(it) }
                        LocalizedText(
                            "正在下载更新 ${(current.progress * 100).toInt()}%",
                            color = colors.secondaryText
                        )
                        LocalizedText(
                            downloadBytesText(context, current.downloadedBytes, current.totalBytes),
                            color = colors.secondaryText,
                            fontSize = 13.sp
                        )
                        LinearProgressIndicator(
                            progress = { current.progress },
                            modifier = Modifier.fillMaxWidth(),
                            color = colors.accent,
                            trackColor = colors.accentContainer
                        )
                        SoftTextButton(onClick = updater::cancelDownload) {
                            LocalizedText("取消下载")
                        }
                    }
                    is UpdateState.ReadyToInstall -> {
                        updater.availableRelease?.let { ReleaseDetails(it) }
                        LocalizedText("更新已下载", color = colors.secondaryText)
                        if (permissionRequested) {
                            LocalizedText(
                                "允许安装未知应用",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (installError != null) {
                            LocalizedText("无法启动安装器", color = colors.error)
                            LocalizedText(installError.orEmpty(), color = colors.secondaryText, fontSize = 13.sp)
                        }
                        SoftFilledButton(
                            onClick = ::install,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            LocalizedText(if (permissionRequested) "打开安装权限" else "安装更新")
                        }
                    }
                    is UpdateState.Error -> {
                        LocalizedText(
                            if (current.retryAction == RetryAction.DOWNLOAD) {
                                "更新下载失败"
                            } else {
                                "无法检查更新"
                            },
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        LocalizedText(current.message, color = colors.secondaryText)
                        SelectionContainer {
                            Text(
                                current.releasePageUrl,
                                color = colors.accent,
                                fontSize = 13.sp,
                                lineHeight = 18.sp
                            )
                        }
                        SoftFilledButton(
                            onClick = {
                                if (current.retryAction == RetryAction.DOWNLOAD &&
                                    updater.availableRelease != null
                                ) {
                                    updater.startDownload()
                                } else {
                                    scope.launch { checkNow() }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            LocalizedText("重试")
                        }
                        SoftTextButton(onClick = { openGitHub(current.releasePageUrl) }) {
                            LocalizedText("前往 GitHub 手动下载")
                        }
                        SoftTextButton(onClick = { copyGitHub(current.releasePageUrl) }) {
                            LocalizedText("复制链接")
                        }
                    }
                }
                SoftTextButton(onClick = onDismiss) { LocalizedText("取消") }
            }
        }
    }
}

@Composable
private fun ReleaseDetails(release: GitHubRelease) {
    val colors = CastflowTokens.colors
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LocalizedText("发现新版本", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        LocalizedText("版本 ${release.versionName}", color = colors.secondaryText)
        release.apkAsset?.sizeBytes?.takeIf { it > 0 }?.let { size ->
            LocalizedText(
                "安装包大小 ${Formatter.formatShortFileSize(context, size)}",
                color = colors.secondaryText,
                fontSize = 13.sp
            )
        }
        if (release.changelog.isNotEmpty()) {
            LocalizedText("更新日志", fontWeight = FontWeight.SemiBold)
            Text(
                release.changelog,
                color = colors.secondaryText,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
        }
    }
}

private fun downloadBytesText(context: Context, downloadedBytes: Long, totalBytes: Long): String {
    val downloaded = Formatter.formatShortFileSize(context, downloadedBytes)
    val total = if (totalBytes > 0) {
        Formatter.formatShortFileSize(context, totalBytes)
    } else {
        "-"
    }
    return "下载中 $downloaded / $total"
}
