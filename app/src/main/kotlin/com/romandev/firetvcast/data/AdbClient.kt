package com.romandev.firetvcast.data

import android.content.Context
import dadb.AdbKeyPair
import dadb.Dadb
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface AdbClient {
  suspend fun testConnection(host: String, port: Int = 5555): Result<String>

  /** Manda a la tele el intent de reproducir [mediaUrl] (enlace directo a un archivo de video). */
  suspend fun launchVideo(host: String, mediaUrl: String, port: Int = 5555): Result<Unit>

  /**
   * Adelanta o retrocede [amountMs] (negativo para retroceder) la reproducción en curso. Solo
   * funciona si el video se está reproduciendo en nuestro propio [PlayerActivity][com.romandev
   * .firetvcast.receiver.PlayerActivity] (requiere exactitud de seek que un reproductor de
   * terceros no expone por ADB).
   */
  suspend fun seekRelative(host: String, amountMs: Long, port: Int = 5555): Result<Unit>

  /** Sube o baja un paso el volumen del sistema de la tele. */
  suspend fun adjustVolume(host: String, up: Boolean, port: Int = 5555): Result<Unit>

  /** Pausa o reanuda la reproducción en curso (solo con nuestro propio reproductor). */
  suspend fun togglePlayPause(host: String, port: Int = 5555): Result<Unit>

  /** Salta a una posición exacta de la reproducción en curso (solo con nuestro reproductor). */
  suspend fun seekTo(host: String, positionMs: Long, port: Int = 5555): Result<Unit>

  /**
   * Posición/duración actuales de la reproducción en curso, para la barra de progreso. `null`
   * si no hay ningún video en nuestro reproductor en ese momento (solo funciona con él).
   */
  suspend fun getPlaybackStatus(host: String, port: Int = 5555): Result<PlaybackStatus?>
}

data class PlaybackStatus(
  val positionMs: Long,
  val durationMs: Long,
  val isPlaying: Boolean,
  /** Hasta dónde ya se descargó/cacheó, para pintar el carril de buffer en la barra. */
  val bufferedPositionMs: Long,
)

/**
 * Cliente ADB por red hacia la tele. La llave RSA se genera y guarda en el almacenamiento
 * privado de la app (no en `~/.android/adbkey`: ese default de dadb asume un home de JVM de
 * escritorio que no existe en el sandbox de Android).
 */
class DefaultAdbClient(context: Context) : AdbClient {

  private val privateKeyFile = File(context.filesDir, "adbkey")
  private val publicKeyFile = File(context.filesDir, "adbkey.pub")

  private val keyPair: AdbKeyPair by lazy {
    if (!privateKeyFile.exists() || !publicKeyFile.exists()) {
      AdbKeyPair.generate(privateKeyFile, publicKeyFile)
    }
    AdbKeyPair.read(privateKeyFile, publicKeyFile)
  }

  override suspend fun testConnection(host: String, port: Int): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        Dadb.create(host, port, keyPair).use { dadb ->
          val response = dadb.shell("echo ok")
          "exitCode=${response.exitCode} output=${response.output.trim()}"
        }
      }
    }

  override suspend fun launchVideo(host: String, mediaUrl: String, port: Int): Result<Unit> =
    withContext(Dispatchers.IO) {
      runCatching {
        Dadb.create(host, port, keyPair).use { dadb ->
          // Encierra la URL en comillas simples para el shell de la tele; escapa cualquier
          // comilla simple que la propia URL traiga (poco común, pero posible en query strings).
          val shellSafeUrl = mediaUrl.replace("'", "'\\''")
          val response = dadb.shell(buildLaunchCommand(shellSafeUrl))
          check(response.exitCode == 0) {
            "exitCode=${response.exitCode} output=${response.output.trim()}"
          }
        }
      }
    }

  override suspend fun seekRelative(host: String, amountMs: Long, port: Int): Result<Unit> =
    withContext(Dispatchers.IO) {
      runCatching {
        Dadb.create(host, port, keyPair).use { dadb ->
          val response = dadb.shell(
            "am broadcast -a $RECEIVER_SEEK_ACTION --el amountMs $amountMs -p $RECEIVER_PACKAGE",
          )
          check(response.exitCode == 0) {
            "exitCode=${response.exitCode} output=${response.output.trim()}"
          }
        }
      }
    }

  override suspend fun adjustVolume(host: String, up: Boolean, port: Int): Result<Unit> =
    withContext(Dispatchers.IO) {
      runCatching {
        Dadb.create(host, port, keyPair).use { dadb ->
          val keycode = if (up) "KEYCODE_VOLUME_UP" else "KEYCODE_VOLUME_DOWN"
          val response = dadb.shell("input keyevent $keycode")
          check(response.exitCode == 0) {
            "exitCode=${response.exitCode} output=${response.output.trim()}"
          }
        }
      }
    }

  override suspend fun togglePlayPause(host: String, port: Int): Result<Unit> =
    withContext(Dispatchers.IO) {
      runCatching {
        Dadb.create(host, port, keyPair).use { dadb ->
          val response = dadb.shell("am broadcast -a $RECEIVER_PLAY_PAUSE_ACTION -p $RECEIVER_PACKAGE")
          check(response.exitCode == 0) {
            "exitCode=${response.exitCode} output=${response.output.trim()}"
          }
        }
      }
    }

  override suspend fun seekTo(host: String, positionMs: Long, port: Int): Result<Unit> =
    withContext(Dispatchers.IO) {
      runCatching {
        Dadb.create(host, port, keyPair).use { dadb ->
          val response = dadb.shell(
            "am broadcast -a $RECEIVER_SEEK_TO_ACTION --el positionMs $positionMs -p $RECEIVER_PACKAGE",
          )
          check(response.exitCode == 0) {
            "exitCode=${response.exitCode} output=${response.output.trim()}"
          }
        }
      }
    }

  override suspend fun getPlaybackStatus(host: String, port: Int): Result<PlaybackStatus?> =
    withContext(Dispatchers.IO) {
      runCatching {
        Dadb.create(host, port, keyPair).use { dadb ->
          val response = dadb.shell("content query --uri content://$RECEIVER_STATUS_AUTHORITY/status")
          check(response.exitCode == 0) {
            "exitCode=${response.exitCode} output=${response.output.trim()}"
          }
          val match = STATUS_ROW_REGEX.find(response.output) ?: return@runCatching null
          val (positionMs, durationMs, isPlaying, bufferedPositionMs) = match.destructured
          PlaybackStatus(positionMs.toLong(), durationMs.toLong(), isPlaying == "1", bufferedPositionMs.toLong())
        }
      }
    }

  /**
   * Si nuestro propio reproductor ([RECEIVER_PACKAGE]) está instalado en la tele, lo usa
   * directamente (control total: seek exacto). Si no, cae de vuelta al intent genérico de video,
   * dejando que la tele elija el reproductor que tenga (ej. VLC) — forzando antes su cierre si ya
   * estaba abierto, porque un segundo "am start" a veces solo lo trae al frente sin cargar la URL
   * nueva (visto en vivo con VLC: se quedaba reproduciendo el video anterior o la pantalla
   * girando).
   */
  private fun buildLaunchCommand(shellSafeUrl: String): String {
    val ownReceiverArgs = "-a android.intent.action.VIEW -d '$shellSafeUrl' -n $RECEIVER_PACKAGE/$RECEIVER_ACTIVITY"
    val fallbackArgs = "-a android.intent.action.VIEW -d '$shellSafeUrl' -t video/*"
    return "if pm list packages $RECEIVER_PACKAGE | grep -q $RECEIVER_PACKAGE; then " +
      "am start $ownReceiverArgs; " +
      "else " +
      "PKG=\$(cmd package resolve-activity --brief $fallbackArgs | tail -n 1 | cut -d/ -f1); " +
      "am force-stop \"\$PKG\"; " +
      "am start $fallbackArgs; " +
      "fi"
  }

  companion object {
    private const val RECEIVER_PACKAGE = "com.romandev.firetvcast.receiver"
    private const val RECEIVER_ACTIVITY = ".PlayerActivity"
    private const val RECEIVER_SEEK_ACTION = "com.romandev.firetvcast.receiver.action.SEEK_RELATIVE"
    private const val RECEIVER_SEEK_TO_ACTION = "com.romandev.firetvcast.receiver.action.SEEK_TO"
    private const val RECEIVER_PLAY_PAUSE_ACTION = "com.romandev.firetvcast.receiver.action.PLAY_PAUSE"
    private const val RECEIVER_STATUS_AUTHORITY = "com.romandev.firetvcast.receiver.status"
    private val STATUS_ROW_REGEX =
      Regex("""position_ms=(-?\d+),\s*duration_ms=(-?\d+),\s*is_playing=(\d+),\s*buffered_position_ms=(-?\d+)""")
  }
}
