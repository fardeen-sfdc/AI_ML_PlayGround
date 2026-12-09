package com.dastaan.bench.player

import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.dastaan.bench.engine.BookEngine
import com.dastaan.bench.engine.Playback
import com.dastaan.bench.engine.PlayerCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Plays a book page by page and appends each new page the moment the reader finishes it.
 * If playback catches up with the reader it waits ("Preparing next page…") and resumes by itself.
 */
class PlaybackService : MediaSessionService() {

    private lateinit var player: ExoPlayer
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var bookJob: Job? = null
    private var bookId: String? = null
    private val queued = ArrayList<Int>()        // page numbers, in playlist order
    private var waiting = false

    override fun onCreate() {
        super.onCreate()
        BookEngine.init(this)
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        session = MediaSession.Builder(this, player).build()

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = saveProgress()
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    val id = bookId ?: return
                    val book = BookEngine.store.get(id) ?: return
                    val last = queued.lastOrNull() ?: return
                    waiting = last < book.pageCount
                }
            }
        })

        scope.launch { BookEngine.listenBook.collect { id -> if (id != null && id != bookId) attach(id) } }
        scope.launch { BookEngine.commands.collect { handle(it) } }
        scope.launch {
            var tick = 0
            while (isActive) {
                publish()
                if (++tick % 20 == 0) saveProgress()
                delay(250)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    private fun item(id: String, page: Int, title: String): MediaItem =
        MediaItem.Builder()
            .setMediaId("$id:$page")
            .setUri(Uri.fromFile(BookEngine.store.audioFile(id, page)))
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist("Page $page").build())
            .build()

    /** Loads a book from its saved page and keeps appending pages as they become ready. */
    private fun attach(id: String, fromPage: Int? = null) {
        bookJob?.cancel()
        bookId = id
        queued.clear()
        waiting = false
        player.stop()
        player.clearMediaItems()
        val book = BookEngine.store.get(id) ?: return
        val start = fromPage ?: book.lastPage.coerceIn(book.startPage, book.pageCount)
        val resumeMs = if (fromPage == null) book.lastPositionMs else 0L

        fun appendReady() {
            val ready = BookEngine.store.readyPages(id)
            var next = (queued.lastOrNull() ?: (start - 1)) + 1
            val added = ArrayList<MediaItem>()
            while (next <= book.pageCount && next in ready) {
                added += item(id, next, book.title); queued += next; next++
            }
            if (added.isEmpty()) return
            val firstNew = player.mediaItemCount
            player.addMediaItems(added)
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            if (waiting) {
                waiting = false
                player.seekTo(firstNew, 0)
                player.play()
            }
        }

        appendReady()
        if (player.mediaItemCount > 0 && resumeMs > 0) player.seekTo(0, resumeMs)
        bookJob = scope.launch { BookEngine.production.collect { appendReady() } }
    }

    private fun handle(c: PlayerCommand) {
        when (c) {
            PlayerCommand.Play -> {
                if (player.playbackState == Player.STATE_ENDED) waiting = true
                if (player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) player.prepare()
                player.play()
            }
            PlayerCommand.Pause -> { waiting = false; player.pause() }
            is PlayerCommand.SeekBy -> {
                val target = (player.currentPosition + c.ms).coerceAtLeast(0)
                val dur = player.duration
                if (dur != C.TIME_UNSET && target > dur && player.hasNextMediaItem()) player.seekToNextMediaItem()
                else player.seekTo(target.coerceAtMost(if (dur == C.TIME_UNSET) target else dur))
            }
            is PlayerCommand.Speed -> player.playbackParameters = PlaybackParameters(c.speed)
            PlayerCommand.Reload -> bookId?.let { id -> attach(id, currentPage()) }
            is PlayerCommand.Jump -> {
                val id = bookId ?: return
                val idx = queued.indexOf(c.page)
                if (idx >= 0) { player.seekTo(idx, 0); player.play() }
                else {
                    BookEngine.store.get(id)?.let { BookEngine.store.save(it.copy(lastPage = c.page, lastPositionMs = 0)) }
                    attach(id, c.page)
                    if (player.mediaItemCount > 0) { player.prepare(); player.play() }
                    else waiting = true   // start as soon as that page is ready
                    BookEngine.playback.value = BookEngine.playback.value.copy(page = c.page)
                }
            }
        }
        publish()
    }

    private fun currentPage(): Int = queued.getOrNull(player.currentMediaItemIndex) ?: BookEngine.playback.value.page

    private fun publish() {
        val id = bookId ?: return
        BookEngine.playback.value = Playback(
            bookId = id,
            page = currentPage(),
            positionMs = player.currentPosition.coerceAtLeast(0),
            durationMs = player.duration.takeIf { it != C.TIME_UNSET } ?: 0,
            playing = player.isPlaying,
            waiting = waiting,
            speed = player.playbackParameters.speed,
        )
    }

    private fun saveProgress() {
        val id = bookId ?: return
        if (queued.isEmpty()) return
        val book = BookEngine.store.get(id) ?: return
        BookEngine.store.save(book.copy(lastPage = currentPage(), lastPositionMs = player.currentPosition.coerceAtLeast(0)))
    }

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        saveProgress()
        scope.cancel()
        session?.release()
        player.release()
        session = null
        super.onDestroy()
    }
}
