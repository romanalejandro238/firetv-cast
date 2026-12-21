package com.romandev.firetvcast.receiver

import androidx.media3.exoplayer.ExoPlayer

/** Referencia al reproductor en curso, para que [PlaybackStatusProvider] pueda leer su posición
 * y duración en vivo sin depender de un segundo canal de eventos. */
object ActivePlayer {
  @Volatile
  var player: ExoPlayer? = null
}
