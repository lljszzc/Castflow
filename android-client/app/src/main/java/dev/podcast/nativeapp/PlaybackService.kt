package dev.podcast.nativeapp
import androidx.core.net.toUri

import androidx.core.content.edit

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.media3.common.Player
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import org.json.JSONArray
import org.json.JSONObject
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackService : MediaSessionService() {
    companion object { var active: PlaybackService? = null; private set }
    private data class QueueItemSnapshot(
        val id: String,
        val uri: String,
        val title: String?,
        val author: String?,
        val artwork: String?
    )
    private data class QueueSnapshot(
        val includeItems: Boolean,
        val items: List<QueueItemSnapshot>,
        val index: Int,
        val position: Long
    )
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val sleep = Runnable { session?.player?.pause() }
    fun setSleep(minutes: Int) { handler.removeCallbacks(sleep); if (minutes > 0) handler.postDelayed(sleep, minutes * 60_000L) }
    private var session: MediaSession? = null
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncLock = Mutex()
    private val graph by lazy { CastflowGraph.get(this) }
    private val progress by lazy { graph.progress }
    private val api by lazy { graph.api }
    private fun captureQueue(includeItems: Boolean): QueueSnapshot? {
        val p = session?.player ?: return null
        val items = if (includeItems) {
            buildList {
                for (i in 0 until p.mediaItemCount) {
                    val media = p.getMediaItemAt(i)
                    val uri = media.localConfiguration?.uri ?: continue
                    add(
                        QueueItemSnapshot(
                            media.mediaId,
                            uri.toString(),
                            media.mediaMetadata.title?.toString(),
                            media.mediaMetadata.artist?.toString(),
                            media.mediaMetadata.artworkUri?.toString()
                        )
                    )
                }
            }
        } else {
            emptyList()
        }
        return QueueSnapshot(
            includeItems,
            items,
            p.currentMediaItemIndex.coerceAtLeast(0),
            p.currentPosition.coerceAtLeast(0)
        )
    }
    private fun writeQueue(snapshot: QueueSnapshot) {
        getSharedPreferences("playback-queue", MODE_PRIVATE).edit {
            if (snapshot.includeItems) {
                val items = JSONArray()
                snapshot.items.forEach { item ->
                    items.put(
                        JSONObject().put("id", item.id).put("uri", item.uri)
                            .put("title", item.title).put("author", item.author).put("artwork", item.artwork)
                    )
                }
                putString("items", items.toString())
            }
            putInt("index", snapshot.index).putLong("position", snapshot.position)
        }
    }
    private fun checkpoint(includeQueueItems: Boolean = false, bounded: Boolean = false): Job? {
        val player = session?.player ?: return null
        val queue = captureQueue(includeQueueItems)
        val id = player.currentMediaItem?.mediaId?.takeIf { it.matches(Regex("\\d+")) }
        val value = if (id != null && player.currentPosition > 0) {
            progress.record(id, player.currentPosition, player.playbackState == Player.STATE_ENDED)
        } else null
        val signedIn = graph.mediaUserToken() != null
        return syncScope.launch {
            syncLock.withLock {
                queue?.let { writeQueue(it) }
                if (signedIn) {
                    val sync = suspend {
                        if (id != null && value != null) runCatching { progress.sync(id, value, api) }
                        runCatching { progress.flushPending(api) }
                        Unit
                    }
                    if (bounded) withTimeoutOrNull(5_000) { sync() } else sync()
                }
            }
        }
    }
    private val tick = object : Runnable { override fun run() { if (session?.player?.isPlaying == true) { checkpoint(); handler.postDelayed(this, 15_000L) } } }
    override fun onCreate() {
        super.onCreate()
        active = this
        val player = ExoPlayer.Builder(this).build()
        player.setAudioAttributes(androidx.media3.common.AudioAttributes.Builder().setUsage(androidx.media3.common.C.USAGE_MEDIA).setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
        player.setHandleAudioBecomingNoisy(true)
        val activity = android.app.PendingIntent.getActivity(this, 1,
            android.content.Intent(this, MainActivity::class.java).setAction("dev.podcast.OPEN_PLAYER")
                .addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(this, player).setSessionActivity(activity).setCallback(object : MediaSession.Callback {
            override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                return if(controller.packageName == packageName || controller.isTrusted) super.onConnect(session,controller) else MediaSession.ConnectionResult.reject()
            }
        }).build()
        runCatching {
            val prefs = getSharedPreferences("playback-queue",MODE_PRIVATE)
            val restored = JSONArray(prefs.getString("items","[]")).items().map { item ->
                MediaItem.Builder().setMediaId(item.getString("id")).setUri(item.getString("uri")).setMediaMetadata(MediaMetadata.Builder().setTitle(item.optString("title")).setArtist(item.optString("author")).setArtworkUri(item.optString("artwork").toUri()).build()).build()
            }
            if(restored.isNotEmpty()) { player.setMediaItems(restored,prefs.getInt("index",0).coerceIn(0,restored.lastIndex),prefs.getLong("position",0)); player.prepare() }
        }
        if (graph.mediaUserToken() != null) syncScope.launch { syncLock.withLock { runCatching { progress.flushPending(api) } } }
        player.addListener(object : Player.Listener {
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) { checkpoint(includeQueueItems = true) }
            override fun onEvents(player: Player, events: Player.Events) {
                val playingChanged = events.contains(Player.EVENT_IS_PLAYING_CHANGED)
                if (playingChanged) {
                    handler.removeCallbacks(tick)
                    if (player.isPlaying) handler.postDelayed(tick, 15_000L)
                }
                if ((playingChanged && !player.isPlaying) ||
                    (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) && player.playbackState == Player.STATE_ENDED)) checkpoint()
            }
        })
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session
    override fun onDestroy() {
        val finalCheckpoint = checkpoint(includeQueueItems = true, bounded = true)
        handler.removeCallbacks(tick)
        handler.removeCallbacks(sleep)
        active = null
        session?.run { player.release(); release() }
        if (finalCheckpoint != null) {
            finalCheckpoint.invokeOnCompletion { syncScope.cancel() }
        } else {
            syncScope.cancel()
        }
        super.onDestroy()
    }
}
