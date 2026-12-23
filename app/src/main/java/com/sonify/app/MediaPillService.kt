package com.sonify.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.media.session.MediaSession
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Bridge between AudioEngine / AppViewModel and the Foreground Media Playback Service.
 * Uses explicit PLAY / PAUSE actions and keeps the foreground mediaPlayback service alive
 * across pause/resume/background cycles on Xiaomi HyperOS (HyperIsland), Samsung Now Bar & Android 13–16.
 */
object MediaPillBridge {
    const val ACTION_SYNC = "com.sonify.app.media.ACTION_SYNC"
    const val ACTION_PREV = "com.sonify.app.media.ACTION_PREV"
    const val ACTION_PLAY = "com.sonify.app.media.ACTION_PLAY"
    const val ACTION_PAUSE = "com.sonify.app.media.ACTION_PAUSE"
    const val ACTION_PLAY_PAUSE = "com.sonify.app.media.ACTION_PLAY_PAUSE"
    const val ACTION_NEXT = "com.sonify.app.media.ACTION_NEXT"
    const val ACTION_LIKE = "com.sonify.app.media.ACTION_LIKE"
    const val ACTION_STOP = "com.sonify.app.media.ACTION_STOP"

    @Volatile var mediaSessionToken: MediaSession.Token? = null
    @Volatile var currentTrack: Track? = null
    @Volatile var isPlaying: Boolean = false
    @Volatile var isLiked: Boolean = false
    @Volatile var currentArtworkBitmap: Bitmap? = null
    @Volatile var currentArtworkUrl: String = ""
    @Volatile var isServiceRunning: Boolean = false

    @Volatile var onPlay: (() -> Unit)? = null
    @Volatile var onPause: (() -> Unit)? = null
    @Volatile var onPlayPause: (() -> Unit)? = null
    @Volatile var onNext: (() -> Unit)? = null
    @Volatile var onPrevious: (() -> Unit)? = null
    @Volatile var onToggleLike: (() -> Unit)? = null
    @Volatile var onBitmapReady: ((Bitmap) -> Unit)? = null

    fun sync(
        context: Context,
        track: Track,
        playing: Boolean,
        liked: Boolean,
        artworkBitmap: Bitmap? = null
    ) {
        currentTrack = track
        isPlaying = playing
        isLiked = liked
        if (artworkBitmap != null && !artworkBitmap.isRecycled) {
            currentArtworkBitmap = artworkBitmap
            currentArtworkUrl = track.artworkUrl
        } else if (currentArtworkUrl != track.artworkUrl) {
            currentArtworkBitmap = null
        }

        val appCtx = context.applicationContext
        val intent = Intent(appCtx, MediaPillService::class.java).apply {
            action = ACTION_SYNC
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (playing || !isServiceRunning) {
                    appCtx.startForegroundService(intent)
                } else {
                    appCtx.startService(intent)
                }
            } else {
                appCtx.startService(intent)
            }
        }.onFailure {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appCtx.startForegroundService(intent)
                } else {
                    appCtx.startService(intent)
                }
            }
        }
    }

    fun stop(context: Context) {
        isPlaying = false
        isServiceRunning = false
        val appCtx = context.applicationContext
        runCatching {
            appCtx.stopService(Intent(appCtx, MediaPillService::class.java))
        }
    }
}

class MediaPillService : Service() {

    companion object {
        const val MEDIA_CHANNEL_ID = "sonify_media_playback_channel"
        const val UPDATES_CHANNEL_ID = "sonify_updates_channel"
        const val NOTIFICATION_ID = 11026
        private const val PAUSE_FOREGROUND_GRACE_MS = 30L * 60L * 1000L
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var artworkLoadJob: Job? = null
    private var pauseDetachJob: Job? = null
    @Volatile private var isInForeground = false

    override fun onCreate() {
        super.onCreate()
        MediaPillBridge.isServiceRunning = true
        ensureChannels()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        MediaPillBridge.isServiceRunning = true

        when (intent?.action) {
            MediaPillBridge.ACTION_PREV -> {
                ensureForegroundSafe()
                MediaPillBridge.onPrevious?.invoke()
                return START_STICKY
            }
            MediaPillBridge.ACTION_PLAY -> {
                MediaPillBridge.isPlaying = true
                val trk = MediaPillBridge.currentTrack
                if (trk != null) {
                    postOrUpdateNotification(trk, MediaPillBridge.currentArtworkBitmap)
                } else {
                    promotePlaceholderForegroundIfNeeded()
                }
                MediaPillBridge.onPlay?.invoke()
                return START_STICKY
            }
            MediaPillBridge.ACTION_PAUSE -> {
                MediaPillBridge.isPlaying = false
                val trk = MediaPillBridge.currentTrack
                if (trk != null) {
                    postOrUpdateNotification(trk, MediaPillBridge.currentArtworkBitmap)
                } else {
                    promotePlaceholderForegroundIfNeeded()
                }
                // Explicit pause only — NEVER falls back to toggle so pause can never accidentally resume!
                MediaPillBridge.onPause?.invoke()
                return START_STICKY
            }
            MediaPillBridge.ACTION_PLAY_PAUSE -> {
                ensureForegroundSafe()
                MediaPillBridge.onPlayPause?.invoke()
                return START_STICKY
            }
            MediaPillBridge.ACTION_NEXT -> {
                ensureForegroundSafe()
                MediaPillBridge.onNext?.invoke()
                return START_STICKY
            }
            MediaPillBridge.ACTION_LIKE -> {
                ensureForegroundSafe()
                MediaPillBridge.onToggleLike?.invoke()
                return START_STICKY
            }
            MediaPillBridge.ACTION_STOP -> {
                pauseDetachJob?.cancel()
                // Swiping away or stopping the notification MUST pause active audio immediately!
                MediaPillBridge.isPlaying = false
                MediaPillBridge.onPause?.invoke()
                stopForegroundCompat(removeNotification = true)
                MediaPillBridge.isServiceRunning = false
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val track = MediaPillBridge.currentTrack
        if (track == null) {
            // Satisfy Android 12+ startForegroundService contract before stopping to avoid ForegroundServiceDidNotStartInTimeException
            promotePlaceholderForegroundIfNeeded()
            pauseDetachJob?.cancel()
            stopForegroundCompat(removeNotification = true)
            MediaPillBridge.isServiceRunning = false
            stopSelf()
            return START_NOT_STICKY
        }

        postOrUpdateNotification(track, MediaPillBridge.currentArtworkBitmap)

        val artUrl = track.artworkUrl
        if (MediaPillBridge.currentArtworkBitmap == null || (artUrl.isNotBlank() && MediaPillBridge.currentArtworkUrl != artUrl)) {
            loadArtworkAndRefresh(track, artUrl)
        }

        return START_STICKY
    }

    private fun ensureForegroundSafe() {
        val track = MediaPillBridge.currentTrack
        if (track != null) {
            if (!isInForeground) {
                postOrUpdateNotification(track, MediaPillBridge.currentArtworkBitmap)
            }
        } else {
            promotePlaceholderForegroundIfNeeded()
        }
    }

    private fun promotePlaceholderForegroundIfNeeded() {
        if (isInForeground) return
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, MEDIA_CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notif = builder
            .setSmallIcon(android.R.drawable.ic_media_pause)
            .setContentTitle("OmniBeat")
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .build()
        promoteOrUpdateForeground(notif)
    }

    private fun loadArtworkAndRefresh(track: Track, artUrl: String) {
        artworkLoadJob?.cancel()
        artworkLoadJob = serviceScope.launch {
            // 1. Check locally saved offline artwork first (works 100% offline with 0 network latency!)
            val localBmp = OfflineArtworkStore.getLocalArtworkFile(applicationContext, track.id)?.let { f ->
                runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
            }
            val bmp = localBmp ?: if (artUrl.isNotBlank()) {
                runCatching {
                    val req = ImageRequest.Builder(applicationContext)
                        .data(upgradeArtworkUrlGlobal(artUrl))
                        .allowHardware(false)
                        .size(512)
                        .build()
                    ((applicationContext.imageLoader.execute(req) as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
                }.getOrNull()
            } else null

            if (bmp != null && MediaPillBridge.currentTrack?.id == track.id) {
                MediaPillBridge.currentArtworkBitmap = bmp
                MediaPillBridge.currentArtworkUrl = artUrl
                MediaPillBridge.onBitmapReady?.invoke(bmp)
                withContext(Dispatchers.Main) {
                    if (MediaPillBridge.currentTrack?.id == track.id) {
                        postOrUpdateNotification(track, bmp)
                    }
                }
            }
        }
    }

    private fun postOrUpdateNotification(track: Track, artwork: Bitmap?) {
        val notification = buildMediaNotification(track, artwork)
        val playing = MediaPillBridge.isPlaying

        if (playing) {
            pauseDetachJob?.cancel()
            promoteOrUpdateForeground(notification)
        } else {
            if (!isInForeground) {
                promoteOrUpdateForeground(notification)
            } else {
                notifySilently(notification)
            }
            pauseDetachJob?.cancel()
            pauseDetachJob = serviceScope.launch {
                delay(PAUSE_FOREGROUND_GRACE_MS)
                withContext(Dispatchers.Main) {
                    if (!MediaPillBridge.isPlaying && isInForeground) {
                        stopForegroundCompat(removeNotification = false)
                    }
                }
            }
        }
    }

    private fun promoteOrUpdateForeground(notification: Notification) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            isInForeground = true
        }.onFailure {
            notifySilently(notification)
        }
    }

    private fun notifySilently(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                return
            }
        }
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat(removeNotification: Boolean) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(if (removeNotification) STOP_FOREGROUND_REMOVE else STOP_FOREGROUND_DETACH)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(removeNotification)
            }
        }
        isInForeground = false
    }

    private fun buildMediaNotification(track: Track, artwork: Bitmap?): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            this, 100, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prevAction = Notification.Action.Builder(
            android.R.drawable.ic_media_previous,
            "Previous",
            serviceActionPi(MediaPillBridge.ACTION_PREV, 101, foreground = true)
        ).build()

        val playOrPauseAction = if (MediaPillBridge.isPlaying) {
            Notification.Action.Builder(
                android.R.drawable.ic_media_pause,
                "Pause",
                serviceActionPi(MediaPillBridge.ACTION_PAUSE, 102, foreground = true)
            ).build()
        } else {
            Notification.Action.Builder(
                android.R.drawable.ic_media_play,
                "Play",
                serviceActionPi(MediaPillBridge.ACTION_PLAY, 106, foreground = true)
            ).build()
        }

        val nextAction = Notification.Action.Builder(
            android.R.drawable.ic_media_next,
            "Next",
            serviceActionPi(MediaPillBridge.ACTION_NEXT, 103, foreground = true)
        ).build()

        val likeAction = Notification.Action.Builder(
            if (MediaPillBridge.isLiked) android.R.drawable.btn_star_big_on else android.R.drawable.btn_star_big_off,
            if (MediaPillBridge.isLiked) "Liked" else "Like",
            serviceActionPi(MediaPillBridge.ACTION_LIKE, 104, foreground = true)
        ).build()

        val mediaStyle = Notification.MediaStyle()
            .setShowActionsInCompactView(0, 1, 2)
        MediaPillBridge.mediaSessionToken?.let { token ->
            mediaStyle.setMediaSession(token)
        }

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, MEDIA_CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        val smallIconRes = if (MediaPillBridge.isPlaying) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause

        builder
            .setSmallIcon(smallIconRes)
            .setContentTitle(track.title)
            .setContentText(track.artist)
            .setSubText(if (track.isPodcastOrAudiobook) "Podcast" else track.album.ifBlank { "OmniBeat" })
            .setContentIntent(contentPi)
            .setDeleteIntent(serviceActionPi(MediaPillBridge.ACTION_STOP, 105, foreground = false))
            .setOngoing(MediaPillBridge.isPlaying)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .addAction(prevAction)
            .addAction(playOrPauseAction)
            .addAction(nextAction)
            .addAction(likeAction)
            .setStyle(mediaStyle)

        if (artwork != null && !artwork.isRecycled) {
            builder.setLargeIcon(artwork)
        }

        return builder.build()
    }

    private fun serviceActionPi(action: String, reqCode: Int, foreground: Boolean): PendingIntent {
        val intent = Intent(this, MediaPillService::class.java).apply { this.action = action }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return if (foreground && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(this, reqCode, intent, flags)
        } else {
            PendingIntent.getService(this, reqCode, intent, flags)
        }
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val mediaChannel = NotificationChannel(
            MEDIA_CHANNEL_ID,
            "OmniBeat Playback & Top Pill",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Media controls, lock screen, and top-bar Dynamic Pill"
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(null, null)
            enableVibration(false)
        }
        nm.createNotificationChannel(mediaChannel)

        val updatesChannel = NotificationChannel(
            UPDATES_CHANNEL_ID,
            "OmniBeat Releases & Podcasts",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "New releases, concerts, and podcast episodes from followed artists"
        }
        nm.createNotificationChannel(updatesChannel)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!MediaPillBridge.isPlaying) {
            pauseDetachJob?.cancel()
            stopForegroundCompat(removeNotification = true)
            MediaPillBridge.isServiceRunning = false
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        pauseDetachJob?.cancel()
        artworkLoadJob?.cancel()
        serviceScope.cancel()
        MediaPillBridge.isServiceRunning = false
        stopForegroundCompat(removeNotification = true)
        super.onDestroy()
    }
}

object SonifyNotificationHelper {
    private const val PREF_LAST_NOTIF_MS = "last_local_update_notif_ms"

    fun postUpdateIfAllowed(
        context: Context,
        title: String,
        body: String,
        deepLinkUri: String? = null,
        notificationId: Int = 22001
    ) {
        val appCtx = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(appCtx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                return
            }
        }
        val prefs = appCtx.getSharedPreferences("sonify_prefs", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val last = prefs.getLong(PREF_LAST_NOTIF_MS, 0L)
        if (now - last < 6L * 60L * 60L * 1000L) return
        prefs.edit().putLong(PREF_LAST_NOTIF_MS, now).apply()

        runCatching {
            val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(
                    MediaPillService.UPDATES_CHANNEL_ID,
                    "OmniBeat Releases & Podcasts",
                    NotificationManager.IMPORTANCE_DEFAULT
                )
                nm.createNotificationChannel(ch)
            }
            val openIntent = Intent(appCtx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (!deepLinkUri.isNullOrBlank()) {
                    action = Intent.ACTION_VIEW
                    data = android.net.Uri.parse(deepLinkUri)
                }
            }
            val pi = PendingIntent.getActivity(
                appCtx, notificationId, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(appCtx, MediaPillService.UPDATES_CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(appCtx)
            }
            val notif = builder
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            nm.notify(notificationId, notif)
        }
    }
}
