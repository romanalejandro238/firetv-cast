package com.romandev.firetvcast.data

import android.content.Context

/**
 * Último estado de reproducción de SmartTube que esta app alcanzó a ver mientras tenía la
 * pantalla de control remoto abierta y sondeando (ver
 * [com.romandev.firetvcast.ui.send.SendScreenViewModel]), junto con el reloj de pared de este
 * teléfono en ese momento ([wallClockMs], `System.currentTimeMillis()`) — para poder extrapolar
 * la posición real al retomar una sesión tras cerrar y reabrir la app.
 *
 * No se puede confiar en el `position=` crudo de `dumpsys media_session` por sí solo para esto:
 * SmartTube (como cualquier `MediaSession`) solo lo actualiza en eventos reales (play/pausa/seek),
 * no en cada consulta — si el video lleva un rato reproduciéndose sin ninguna interrupción, ese
 * valor puede llevar igual de tiempo sin refrescarse. Este checkpoint, en cambio, se guarda en
 * cada sondeo propio (cada ~1s mientras la pantalla está abierta), así que su [wallClockMs] sí es
 * reciente de verdad, y permite calcular cuánto avanzó desde entonces con el reloj del teléfono
 * (no el de la tele, que no es comparable).
 */
data class PlaybackCheckpoint(
  val positionMs: Long,
  val durationMs: Long,
  val isPlaying: Boolean,
  val wallClockMs: Long,
)

interface PlaybackCheckpointStore {
  fun get(): PlaybackCheckpoint?
  fun set(checkpoint: PlaybackCheckpoint)
  fun clear()
}

class DefaultPlaybackCheckpointStore(context: Context) : PlaybackCheckpointStore {

  private val prefs = context.getSharedPreferences("firetv_cast_playback_checkpoint", Context.MODE_PRIVATE)

  override fun get(): PlaybackCheckpoint? {
    if (!prefs.contains(KEY_WALL_CLOCK)) return null
    return PlaybackCheckpoint(
      positionMs = prefs.getLong(KEY_POSITION, 0L),
      durationMs = prefs.getLong(KEY_DURATION, 0L),
      isPlaying = prefs.getBoolean(KEY_IS_PLAYING, false),
      wallClockMs = prefs.getLong(KEY_WALL_CLOCK, 0L),
    )
  }

  override fun set(checkpoint: PlaybackCheckpoint) {
    prefs.edit()
      .putLong(KEY_POSITION, checkpoint.positionMs)
      .putLong(KEY_DURATION, checkpoint.durationMs)
      .putBoolean(KEY_IS_PLAYING, checkpoint.isPlaying)
      .putLong(KEY_WALL_CLOCK, checkpoint.wallClockMs)
      .apply()
  }

  override fun clear() {
    prefs.edit().clear().apply()
  }

  private companion object {
    const val KEY_POSITION = "position_ms"
    const val KEY_DURATION = "duration_ms"
    const val KEY_IS_PLAYING = "is_playing"
    const val KEY_WALL_CLOCK = "wall_clock_ms"
  }
}
