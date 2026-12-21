package com.romandev.firetvcast.receiver

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import java.io.File

/**
 * Reproductor de la tele. Reemplaza depender de que haya instalado un reproductor de terceros
 * (ej. VLC): al ser nuestro, sí se puede hacer un seek exacto (`ACTION_SEEK_RELATIVE`), cosa que
 * un `am start` por ADB no permite controlar sobre un reproductor ajeno.
 */
class PlayerActivity : Activity() {

  private var player: ExoPlayer? = null
  private var playerView: PlayerView? = null
  private var homeView: TextView? = null
  private var statusView: TextView? = null
  private var currentUriString: String? = null

  private val resumePrefs: SharedPreferences by lazy {
    getSharedPreferences("playback_resume", MODE_PRIVATE)
  }

  private var cache: SimpleCache? = null

  private fun getOrCreateCache(): SimpleCache =
    cache ?: SimpleCache(File(cacheDir, "media_cache"), LeastRecentlyUsedCacheEvictor(CACHE_MAX_BYTES)).also {
      cache = it
    }

  private val controlReceiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
      val exoPlayer = player ?: return
      when (intent.action) {
        ACTION_SEEK_RELATIVE -> {
          val amountMs = intent.getLongExtra(EXTRA_SEEK_AMOUNT_MS, 0L)
          if (amountMs != 0L) {
            exoPlayer.seekTo((exoPlayer.currentPosition + amountMs).coerceAtLeast(0L))
          }
        }
        ACTION_PLAY_PAUSE -> exoPlayer.playWhenReady = !exoPlayer.playWhenReady
        ACTION_SEEK_TO -> {
          val positionMs = intent.getLongExtra(EXTRA_SEEK_POSITION_MS, -1L)
          if (positionMs >= 0L) exoPlayer.seekTo(positionMs)
        }
      }
    }
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    // Sin esto, la tele entra en modo reposo/protector de pantalla a mitad de la reproducción
    // (visto en vivo: se puso el fondo de pantalla de reposo encima del video).
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

    val root = FrameLayout(this)
    val player = PlayerView(this).apply {
      useController = true
      controllerAutoShow = false
    }
    val home = TextView(this).apply {
      text = "Fire TV Cast\n\nEsperando un video desde el teléfono..."
      setTextColor(Color.WHITE)
      textSize = 20f
      gravity = Gravity.CENTER
      setBackgroundColor(Color.BLACK)
    }
    val status = TextView(this).apply {
      setTextColor(Color.WHITE)
      textSize = 18f
      gravity = Gravity.CENTER
      setBackgroundColor(0xCC000000.toInt())
      visibility = View.GONE
    }
    root.addView(player, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    root.addView(home, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    root.addView(status, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    playerView = player
    homeView = home
    statusView = status
    setContentView(root)

    playVideoFrom(intent)
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    playVideoFrom(intent)
  }

  override fun onStart() {
    super.onStart()
    val filter = IntentFilter().apply {
      addAction(ACTION_SEEK_RELATIVE)
      addAction(ACTION_SEEK_TO)
      addAction(ACTION_PLAY_PAUSE)
    }
    ContextCompat.registerReceiver(this, controlReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
  }

  override fun onStop() {
    super.onStop()
    runCatching { unregisterReceiver(controlReceiver) }
  }

  override fun onPause() {
    super.onPause()
    // Guarda dónde se quedó por si la reproducción se interrumpe (la tele se apaga, se cierra la
    // app, etc.) — se retoma automáticamente la próxima vez que se mande ese mismo video.
    saveResumePosition()
  }

  override fun onDestroy() {
    super.onDestroy()
    player?.release()
    player = null
    ActivePlayer.player = null
    cache?.release()
    cache = null
  }

  private fun playVideoFrom(intent: Intent) {
    val videoUri = intent.data
    if (videoUri == null) {
      showHome()
      return
    }
    showPlayer()
    hideStatus()
    player?.release()
    // Buffer grande a propósito: si se deja pausado un rato, que seguir bajando el video por
    // delante (dentro del cache) para que un adelantar después no tenga que ir a la red.
    val loadControl = DefaultLoadControl.Builder()
      .setBufferDurationsMs(
        /* minBufferMs = */ 30_000,
        /* maxBufferMs = */ 300_000,
        /* bufferForPlaybackMs = */ 2_500,
        /* bufferForPlaybackAfterRebufferMs = */ 5_000,
      )
      .build()
    val exoPlayer = ExoPlayer.Builder(this)
      .setMediaSourceFactory(DefaultMediaSourceFactory(cachedHttpDataSourceFactory()))
      .setLoadControl(loadControl)
      .build()
    player = exoPlayer
    ActivePlayer.player = exoPlayer
    playerView?.player = exoPlayer
    val uriString = videoUri.toString()
    currentUriString = uriString
    exoPlayer.addListener(object : Player.Listener {
      override fun onPlaybackStateChanged(playbackState: Int) {
        when (playbackState) {
          Player.STATE_BUFFERING -> showStatus("Cargando video...")
          Player.STATE_READY -> hideStatus()
          Player.STATE_ENDED -> clearResumePosition(uriString)
        }
      }

      override fun onPlayerError(error: PlaybackException) {
        showStatus("No se pudo reproducir: ${friendlyPlaybackError(error)}")
      }
    })
    exoPlayer.setMediaItem(MediaItem.fromUri(videoUri))
    val resumePositionMs = resumePrefs.getLong(uriString, 0L)
    exoPlayer.prepare()
    if (resumePositionMs > MIN_RESUME_POSITION_MS) {
      exoPlayer.seekTo(resumePositionMs)
    }
    exoPlayer.playWhenReady = true
  }

  private fun cachedHttpDataSourceFactory(): CacheDataSource.Factory =
    CacheDataSource.Factory()
      .setCache(getOrCreateCache())
      .setUpstreamDataSourceFactory(DefaultHttpDataSource.Factory())

  private fun saveResumePosition() {
    val uriString = currentUriString ?: return
    val exoPlayer = player ?: return
    val position = exoPlayer.currentPosition
    val duration = exoPlayer.duration
    val finishedOrInvalid = duration > 0 && position >= duration - MIN_RESUME_POSITION_MS
    val edited = resumePrefs.edit()
    if (position > MIN_RESUME_POSITION_MS && !finishedOrInvalid) {
      edited.putLong(uriString, position)
    } else {
      edited.remove(uriString)
    }
    edited.apply()
  }

  private fun clearResumePosition(uriString: String) {
    resumePrefs.edit().remove(uriString).apply()
  }

  private fun showPlayer() {
    playerView?.visibility = View.VISIBLE
    homeView?.visibility = View.GONE
  }

  private fun showHome() {
    playerView?.visibility = View.GONE
    homeView?.visibility = View.VISIBLE
    hideStatus()
  }

  // Para que no se quede la pantalla en negro sin ninguna pista de qué está pasando (cargando,
  // o falló de verdad) — se vio en vivo con mp4upload tras un error de red.
  private fun showStatus(text: String) {
    statusView?.text = text
    statusView?.visibility = View.VISIBLE
  }

  private fun hideStatus() {
    statusView?.visibility = View.GONE
  }

  private fun friendlyPlaybackError(error: PlaybackException): String =
    when (val cause = error.cause) {
      is HttpDataSource.InvalidResponseCodeException ->
        "el servidor respondió con error ${cause.responseCode}"
      is HttpDataSource.HttpDataSourceException -> "no se pudo conectar (revisa la red)"
      else -> error.errorCodeName.removePrefix("ERROR_CODE_").replace('_', ' ').lowercase()
    }

  companion object {
    const val ACTION_SEEK_RELATIVE = "com.romandev.firetvcast.receiver.action.SEEK_RELATIVE"
    const val ACTION_SEEK_TO = "com.romandev.firetvcast.receiver.action.SEEK_TO"
    const val ACTION_PLAY_PAUSE = "com.romandev.firetvcast.receiver.action.PLAY_PAUSE"
    const val EXTRA_SEEK_AMOUNT_MS = "amountMs"
    const val EXTRA_SEEK_POSITION_MS = "positionMs"
    private const val MIN_RESUME_POSITION_MS = 5_000L
    private const val CACHE_MAX_BYTES = 500L * 1024 * 1024
  }
}
