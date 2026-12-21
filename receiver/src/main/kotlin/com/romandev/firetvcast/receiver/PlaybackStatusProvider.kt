package com.romandev.firetvcast.receiver

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Player
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Expone la posición/duración del video en curso para que el teléfono las consulte con
 * `adb shell content query` — es la única vía de ida y vuelta que hay (los broadcasts que manda
 * el teléfono son de un solo sentido).
 */
class PlaybackStatusProvider : ContentProvider() {

  override fun onCreate(): Boolean = true

  override fun query(
    uri: Uri,
    projection: Array<String>?,
    selection: String?,
    selectionArgs: Array<String>?,
    sortOrder: String?,
  ): Cursor {
    // ExoPlayer solo se puede leer desde el hilo principal, pero `content query` (adb) llama a
    // este método desde un hilo de Binder — se salta al main y se espera el resultado, porque
    // query() tiene que devolver algo de forma síncrona.
    val cursor = MatrixCursor(arrayOf("position_ms", "duration_ms", "is_playing", "buffered_position_ms"))
    val latch = CountDownLatch(1)
    var positionMs = -1L
    var durationMs = -1L
    var bufferedPositionMs = -1L
    var isPlaying = false
    var hasPlayer = false
    Handler(Looper.getMainLooper()).post {
      ActivePlayer.player?.let { player ->
        hasPlayer = true
        positionMs = player.currentPosition
        durationMs = player.duration.takeIf { it != C.TIME_UNSET && it >= 0 } ?: -1L
        bufferedPositionMs = player.bufferedPosition
        isPlaying = player.playWhenReady && player.playbackState != Player.STATE_ENDED
      }
      latch.countDown()
    }
    latch.await(2, TimeUnit.SECONDS)
    if (hasPlayer) {
      cursor.addRow(arrayOf(positionMs, durationMs, if (isPlaying) 1 else 0, bufferedPositionMs))
    }
    return cursor
  }

  override fun getType(uri: Uri): String? = null

  override fun insert(uri: Uri, values: ContentValues?): Uri? = null

  override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0

  override fun update(
    uri: Uri,
    values: ContentValues?,
    selection: String?,
    selectionArgs: Array<String>?,
  ): Int = 0
}
