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
   * Manda [videoUrl] (un enlace de YouTube) a SmartTube si está instalada en la tele. Si no, abre
   * Downloader con [smartTubeApkUrl] cargada (mejor esfuerzo: no hay forma confirmada de que
   * Downloader autorrellene la URL recibida por intent) para que Roman instale SmartTube desde
   * ahí. Si ni Downloader está instalada, abre su ficha en la Amazon Appstore.
   */
  suspend fun launchYoutubeVideo(
    host: String,
    videoUrl: String,
    smartTubeApkUrl: String,
    port: Int = 5555,
  ): Result<YoutubeLaunchOutcome>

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

  /**
   * Manda una tecla de medios estándar de Android (confirmado en vivo contra una tele real:
   * SmartTube sí responde a estas, porque publica su propia `MediaSession` — a diferencia de
   * [togglePlayPause]/[seekRelative], que solo entienden el broadcast propio de nuestro
   * reproductor). No hay forma de pedir por esta vía un salto a una posición exacta (solo
   * play/pausa y avance/retroceso de tamaño fijo), así que [seekTo] no tiene equivalente para
   * SmartTube.
   */
  suspend fun sendMediaKeyEvent(host: String, keycode: MediaKeyCode, port: Int = 5555): Result<Unit>

  /**
   * Posición/buffer actuales que SmartTube publica en su `MediaSession`, leídos de
   * `dumpsys media_session` (confirmado en vivo contra una tele real). `null` si SmartTube no
   * tiene ahora mismo una sesión activa ahí (se cerró, no hay nada reproduciéndose) — no es un
   * error, solo nada que mostrar todavía. No trae la duración total del video: eso se calcula
   * aparte, antes de mandarlo — ver [YoutubeDurationResolver].
   */
  suspend fun getSmartTubePlaybackPosition(host: String, port: Int = 5555): Result<SmartTubePlaybackPosition?>

  /**
   * Ayuda a instalar la app receptora propia ([RECEIVER_PACKAGE]) en la tele, por si todavía no
   * está publicada en la Amazon Appstore: si ya está instalada, no abre nada (solo lo reporta); si
   * no, abre Downloader con [receiverApkUrl] cargada — mismo mecanismo ya confirmado en vivo con
   * [launchYoutubeVideo] para SmartTube; si tampoco Downloader está instalada, abre su ficha en la
   * Amazon Appstore.
   */
  suspend fun installReceiver(host: String, receiverApkUrl: String, port: Int = 5555): Result<ReceiverInstallOutcome>
}

/** Resultado de [AdbClient.installReceiver]. */
enum class ReceiverInstallOutcome { ALREADY_INSTALLED, OPENED_DOWNLOADER, OPENED_APPSTORE_FOR_DOWNLOADER }

data class SmartTubePlaybackPosition(val positionMs: Long, val bufferedPositionMs: Long, val isPlaying: Boolean)

enum class MediaKeyCode(internal val androidKeycodeName: String) {
  PLAY_PAUSE("KEYCODE_MEDIA_PLAY_PAUSE"),
  FAST_FORWARD("KEYCODE_MEDIA_FAST_FORWARD"),
  REWIND("KEYCODE_MEDIA_REWIND"),
}

/** Resultado de [AdbClient.launchYoutubeVideo]: a qué paso llegó la cadena SmartTube → Downloader
 * → Amazon Appstore. */
enum class YoutubeLaunchOutcome { SENT_TO_SMARTTUBE, OPENED_DOWNLOADER, OPENED_APPSTORE_FOR_DOWNLOADER }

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

  /**
   * Abre la conexión, corre [block] y la cierra, con límite de tiempo real: `Dadb.create(...)`
   * es una llamada bloqueante de `java.net.Socket`, no una función suspendida de Kotlin — un
   * `withTimeout` de corrutina alrededor de ella no sirve de nada, porque el hilo nunca llega a
   * un punto de suspensión mientras está bloqueado esperando el socket (confirmado en vivo:
   * Roman seguía viendo la UI girar para siempre con ese wrapper puesto). El límite real tiene
   * que dárselo al propio socket: `dadb` ya soporta `connectTimeout`/`socketTimeout` (los pasa a
   * `Socket.connect(...)`/`setSoTimeout(...)`) y traduce un `SocketTimeoutException` a su propio
   * [dadb.AdbTimeoutException] — sin pasarlos, el default de la librería es `0` (sin límite).
   * [CONNECT_TIMEOUT_MS] cubre solo abrir el TCP (la tele ya se sabe alcanzable por el
   * descubrimiento previo, así que no hace falta mucho margen); [SOCKET_TIMEOUT_MS] cubre toda
   * lectura posterior, incluyendo esperar a que el usuario acepte el diálogo de autorización en
   * la pantalla de la tele.
   */
  private fun <T> withAdb(host: String, port: Int, block: (Dadb) -> T): T =
    Dadb.create(host, port, keyPair, CONNECT_TIMEOUT_MS, SOCKET_TIMEOUT_MS).use(block)

  override suspend fun testConnection(host: String, port: Int): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        withAdb(host, port) { dadb ->
          val response = dadb.shell("echo ok")
          "exitCode=${response.exitCode} output=${response.output.trim()}"
        }
      }
    }

  override suspend fun launchVideo(host: String, mediaUrl: String, port: Int): Result<Unit> =
    withContext(Dispatchers.IO) {
      runCatching {
        withAdb(host, port) { dadb ->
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

  override suspend fun launchYoutubeVideo(
    host: String,
    videoUrl: String,
    smartTubeApkUrl: String,
    port: Int,
  ): Result<YoutubeLaunchOutcome> =
    withContext(Dispatchers.IO) {
      runCatching {
        withAdb(host, port) { dadb ->
          val shellSafeVideoUrl = videoUrl.replace("'", "'\\''")
          val shellSafeApkUrl = smartTubeApkUrl.replace("'", "'\\''")
          val response = dadb.shell(buildYoutubeLaunchCommand(shellSafeVideoUrl, shellSafeApkUrl))
          check(response.exitCode == 0) {
            "exitCode=${response.exitCode} output=${response.output.trim()}"
          }
          parseYoutubeLaunchOutcome(response.output)
        }
      }
    }

  override suspend fun seekRelative(host: String, amountMs: Long, port: Int): Result<Unit> =
    withContext(Dispatchers.IO) {
      runCatching {
        withAdb(host, port) { dadb ->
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
        withAdb(host, port) { dadb ->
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
        withAdb(host, port) { dadb ->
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
        withAdb(host, port) { dadb ->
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
        withAdb(host, port) { dadb ->
          val response = dadb.shell("content query --uri content://$RECEIVER_STATUS_AUTHORITY/status")
          check(response.exitCode == 0) {
            "exitCode=${response.exitCode} output=${response.output.trim()}"
          }
          val match = STATUS_ROW_REGEX.find(response.output) ?: return@withAdb null
          val (positionMs, durationMs, isPlaying, bufferedPositionMs) = match.destructured
          PlaybackStatus(positionMs.toLong(), durationMs.toLong(), isPlaying == "1", bufferedPositionMs.toLong())
        }
      }
    }

  override suspend fun sendMediaKeyEvent(host: String, keycode: MediaKeyCode, port: Int): Result<Unit> =
    withContext(Dispatchers.IO) {
      runCatching {
        withAdb(host, port) { dadb ->
          val response = dadb.shell("input keyevent ${keycode.androidKeycodeName}")
          check(response.exitCode == 0) {
            "exitCode=${response.exitCode} output=${response.output.trim()}"
          }
        }
      }
    }

  override suspend fun getSmartTubePlaybackPosition(host: String, port: Int): Result<SmartTubePlaybackPosition?> =
    withContext(Dispatchers.IO) {
      runCatching {
        withAdb(host, port) { dadb ->
          val response = dadb.shell("dumpsys media_session")
          check(response.exitCode == 0) {
            "exitCode=${response.exitCode} output=${response.output.trim()}"
          }
          parseSmartTubePlaybackPosition(response.output)
        }
      }
    }

  override suspend fun installReceiver(host: String, receiverApkUrl: String, port: Int): Result<ReceiverInstallOutcome> =
    withContext(Dispatchers.IO) {
      runCatching {
        withAdb(host, port) { dadb ->
          val shellSafeApkUrl = receiverApkUrl.replace("'", "'\\''")
          val response = dadb.shell(buildReceiverInstallCommand(shellSafeApkUrl))
          check(response.exitCode == 0) {
            "exitCode=${response.exitCode} output=${response.output.trim()}"
          }
          parseReceiverInstallOutcome(response.output)
        }
      }
    }

  private fun parseSmartTubePlaybackPosition(dumpsysOutput: String): SmartTubePlaybackPosition? {
    val match = SMARTTUBE_SESSION_REGEX.find(dumpsysOutput) ?: return null
    val (state, position, buffered) = match.destructured
    return SmartTubePlaybackPosition(
      positionMs = position.toLong(),
      bufferedPositionMs = buffered.toLong(),
      isPlaying = state.toInt() == PLAYBACK_STATE_PLAYING,
    )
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

  /**
   * Prueba en orden: SmartTube instalada → le manda el video; si no, Downloader instalada → lo
   * abre con la URL del APK de SmartTube; si tampoco, abre la ficha de Downloader en la Amazon
   * Appstore. Cada rama termina en un `echo` marcador para que [parseYoutubeLaunchOutcome] sepa
   * a cuál llegó sin una segunda ida y vuelta a la tele.
   */
  private fun buildYoutubeLaunchCommand(shellSafeVideoUrl: String, shellSafeApkUrl: String): String {
    val sendToSmartTubeArgs = "-a android.intent.action.VIEW -d '$shellSafeVideoUrl' -p $SMARTTUBE_PACKAGE"
    // Downloader no tiene un intent-filter VIEW para https genérico (confirmado probando en vivo:
    // "am start" con la URL cruda devuelve "unable to resolve Intent" aunque reporte exitCode 0,
    // así que no abría nada ni avisaba del error) — usa su propio esquema `downloader://` con la
    // URL real pegada después, documentado por el propio proyecto para "compartir" una descarga.
    val openDownloaderArgs = "-a android.intent.action.VIEW -d 'downloader://$shellSafeApkUrl' -p $DOWNLOADER_PACKAGE"
    val openAppstoreArgs = "-a android.intent.action.VIEW -d '$DOWNLOADER_APPSTORE_URL'"
    return "if pm list packages $SMARTTUBE_PACKAGE | grep -q $SMARTTUBE_PACKAGE; then " +
      "am start $sendToSmartTubeArgs && echo RESULT:SENT; " +
      "elif pm list packages $DOWNLOADER_PACKAGE | grep -q $DOWNLOADER_PACKAGE; then " +
      "am start $openDownloaderArgs && echo RESULT:DOWNLOADER; " +
      "else " +
      "am start $openAppstoreArgs && echo RESULT:APPSTORE; " +
      "fi"
  }

  private fun parseYoutubeLaunchOutcome(output: String): YoutubeLaunchOutcome = when {
    output.contains("RESULT:SENT") -> YoutubeLaunchOutcome.SENT_TO_SMARTTUBE
    output.contains("RESULT:DOWNLOADER") -> YoutubeLaunchOutcome.OPENED_DOWNLOADER
    else -> YoutubeLaunchOutcome.OPENED_APPSTORE_FOR_DOWNLOADER
  }

  /**
   * Si [RECEIVER_PACKAGE] ya está instalado, solo lo reporta (no hay nada que abrir — reinstalar
   * encima para actualizar es un paso aparte que Roman decide hacer a propósito, no automático).
   * Si no, mismo mecanismo que [buildYoutubeLaunchCommand]: Downloader con la URL del APK, o su
   * ficha en la Amazon Appstore si Downloader tampoco está.
   */
  private fun buildReceiverInstallCommand(shellSafeApkUrl: String): String {
    val openDownloaderArgs = "-a android.intent.action.VIEW -d 'downloader://$shellSafeApkUrl' -p $DOWNLOADER_PACKAGE"
    val openAppstoreArgs = "-a android.intent.action.VIEW -d '$DOWNLOADER_APPSTORE_URL'"
    return "if pm list packages $RECEIVER_PACKAGE | grep -q $RECEIVER_PACKAGE; then " +
      "echo RESULT:ALREADY_INSTALLED; " +
      "elif pm list packages $DOWNLOADER_PACKAGE | grep -q $DOWNLOADER_PACKAGE; then " +
      "am start $openDownloaderArgs && echo RESULT:DOWNLOADER; " +
      "else " +
      "am start $openAppstoreArgs && echo RESULT:APPSTORE; " +
      "fi"
  }

  private fun parseReceiverInstallOutcome(output: String): ReceiverInstallOutcome = when {
    output.contains("RESULT:ALREADY_INSTALLED") -> ReceiverInstallOutcome.ALREADY_INSTALLED
    output.contains("RESULT:DOWNLOADER") -> ReceiverInstallOutcome.OPENED_DOWNLOADER
    else -> ReceiverInstallOutcome.OPENED_APPSTORE_FOR_DOWNLOADER
  }

  companion object {
    // Solo abrir el TCP — la tele ya se sabe alcanzable por el descubrimiento previo.
    private const val CONNECT_TIMEOUT_MS = 5_000
    // Cubre cualquier lectura posterior, incluyendo esperar a que el usuario acepte el diálogo
    // de autorización en la pantalla de la tele (caso legítimo, no un cuelgue).
    private const val SOCKET_TIMEOUT_MS = 20_000
    private const val RECEIVER_PACKAGE = "com.romandev.firetvcast.receiver"
    private const val RECEIVER_ACTIVITY = ".PlayerActivity"
    private const val RECEIVER_SEEK_ACTION = "com.romandev.firetvcast.receiver.action.SEEK_RELATIVE"
    private const val RECEIVER_SEEK_TO_ACTION = "com.romandev.firetvcast.receiver.action.SEEK_TO"
    private const val RECEIVER_PLAY_PAUSE_ACTION = "com.romandev.firetvcast.receiver.action.PLAY_PAUSE"
    private const val RECEIVER_STATUS_AUTHORITY = "com.romandev.firetvcast.receiver.status"
    // Confirmado en vivo contra una tele real (2026-12-21): el release "stable" actual del
    // proyecto (el mismo que descarga `SmartTubeReleaseResolver`) instala con este id, no con
    // "com.liskovsoft.smarttubetv" (nombre viejo de versiones más antiguas).
    private const val SMARTTUBE_PACKAGE = "org.smarttube.stable"
    private const val DOWNLOADER_PACKAGE = "com.esaba.downloader"
    private const val DOWNLOADER_APPSTORE_URL = "http://www.amazon.com/gp/mas/dl/android?p=$DOWNLOADER_PACKAGE"
    private val STATUS_ROW_REGEX =
      Regex("""position_ms=(-?\d+),\s*duration_ms=(-?\d+),\s*is_playing=(\d+),\s*buffered_position_ms=(-?\d+)""")
    // PlaybackStateCompat.STATE_PLAYING.
    private const val PLAYBACK_STATE_PLAYING = 3
    // Busca el bloque de sesión de SmartTube en "dumpsys media_session" y lee su PlaybackState
    // inmediatamente después (formato confirmado en vivo contra una tele real: "position=" y
    // "buffered position=" vienen en esa misma línea, no antes).
    private val SMARTTUBE_SESSION_REGEX = Regex(
      "${Regex.escape(SMARTTUBE_PACKAGE)} ${Regex.escape(SMARTTUBE_PACKAGE)}/${Regex.escape(SMARTTUBE_PACKAGE)}" +
        """[\s\S]*?state=PlaybackState \{state=(\d+), position=(-?\d+), buffered position=(-?\d+)""",
    )
  }
}
