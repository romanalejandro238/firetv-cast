package com.romandev.firetvcast.ui.send

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.romandev.firetvcast.data.AdbClient
import com.romandev.firetvcast.data.MediaKeyCode
import com.romandev.firetvcast.data.MediaProxyController
import com.romandev.firetvcast.data.PageTitleResolver
import com.romandev.firetvcast.data.PlaybackCheckpoint
import com.romandev.firetvcast.data.PlaybackCheckpointStore
import com.romandev.firetvcast.data.PlaybackStatus
import com.romandev.firetvcast.data.ResolveOutcome
import com.romandev.firetvcast.data.SendHistoryStore
import com.romandev.firetvcast.data.ServerOption
import com.romandev.firetvcast.data.SmartTubeReleaseResolver
import com.romandev.firetvcast.data.TvHostStore
import com.romandev.firetvcast.data.UrlResolver
import com.romandev.firetvcast.data.YoutubeDurationResolver
import com.romandev.firetvcast.data.YoutubeLaunchOutcome
import com.romandev.firetvcast.data.YoutubeWatchProgressSyncer
import com.romandev.firetvcast.data.isYoutubeUrl
import dadb.AdbAuthException
import dadb.AdbConnectException
import dadb.AdbTimeoutException
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class SendScreenViewModel(
  private val urlResolver: UrlResolver,
  private val adbClient: AdbClient,
  private val tvHostStore: TvHostStore,
  private val historyStore: SendHistoryStore,
  private val mediaProxyController: MediaProxyController,
  private val smartTubeReleaseResolver: SmartTubeReleaseResolver,
  private val youtubeDurationResolver: YoutubeDurationResolver,
  private val pageTitleResolver: PageTitleResolver,
  private val playbackCheckpointStore: PlaybackCheckpointStore,
  private val youtubeWatchProgressSyncer: YoutubeWatchProgressSyncer,
  // Inyectable solo para poder probar la extrapolación por reloj sin depender de un sleep real.
  private val nowMs: () -> Long = System::currentTimeMillis,
) : ViewModel() {

  val tvHost: String? get() = tvHostStore.get()

  private val _state = MutableStateFlow<SendState>(SendState.Idle)
  val state: StateFlow<SendState> = _state.asStateFlow()

  // El enlace que escribió/compartió el usuario (no la URL técnica ya resuelta) — es lo que se
  // guarda en el historial, porque es lo reconocible para volver a enviarlo.
  private var lastInputUrl: String? = null

  // Se guardan aparte del estado (que sí se resetea) para poder volver a la lista de servidores
  // sin tener que repetir desde cero el análisis de la página — ver [backToServerList].
  private var knownServers: List<ServerOption>? = null
  private val failedServerUrls = mutableSetOf<String>()
  private var lastAttemptedServerUrl: String? = null

  /** Hay una lista de servidores guardada a la que se puede volver (ver [backToServerList]). */
  val canChooseAnotherServer: Boolean get() = !knownServers.isNullOrEmpty()

  // true cuando el último envío exitoso fue a SmartTube: ahí [seekBy]/[togglePlayPause] tienen
  // que mandar teclas de medios estándar (ver [MediaKeyCode]) en vez del broadcast propio, que
  // solo entiende nuestro receptor.
  private var controllingSmartTube = false

  // Duración real del video de YouTube en curso con SmartTube, calculada aparte (ver
  // [YoutubeDurationResolver]) porque SmartTube no la expone por ADB. null si no se pudo
  // calcular — entonces no hay barra de progreso completa, solo el tiempo transcurrido.
  private var smartTubeDurationMs: Long? = null
  private var smartTubeStatusPollingJob: Job? = null

  // Video de YouTube que se le está mandando a SmartTube ahora mismo (null si no hay ninguno, o si
  // lo último enviado no fue YouTube) — se usa para pedirle a [youtubeWatchProgressSyncer] que
  // homologue el progreso con la cuenta real, tanto en cuanto el sondeo detecta que terminó (ver
  // [startSmartTubeStatusPolling]) como al salir de esta pantalla sin que haya terminado (ver
  // [onCleared]/[send]).
  private var currentSmartTubeVideoUrl: String? = null

  // Para no pedir la homologación de "terminado" una y otra vez en cada tick del sondeo mientras
  // el video se queda quieto en el final — ver [maybeSyncSmartTubeProgress]. Se reinicia cada vez
  // que arranca un video nuevo.
  private var finishedSyncDone = false

  private val _remoteControlMessage = MutableStateFlow<String?>(null)

  /** Mensaje de error de un control remoto (volumen/avance); null si el último intento salió bien. */
  val remoteControlMessage: StateFlow<String?> = _remoteControlMessage.asStateFlow()

  private var statusPollingJob: Job? = null

  private val _playbackStatus = MutableStateFlow<PlaybackStatus?>(null)

  /** Posición/duración actuales, para la barra de progreso. Se refresca sola mientras hay un
   * video enviado con éxito (ver [startStatusPolling]); null si todavía no hay nada que mostrar. */
  val playbackStatus: StateFlow<PlaybackStatus?> = _playbackStatus.asStateFlow()

  init {
    tvHostStore.get()?.let(::checkAlreadyPlaying)
  }

  // Lo que [checkAlreadyPlaying] detectó como potencialmente en reproducción, a la espera de que
  // el usuario confirme con [confirmResume] o lo descarte con [declineResume] — ver esos métodos.
  // No se actúa solo sobre esto: Roman reportó en vivo que la resolución automática (versión
  // anterior de este código) mandó de vuelta a SmartTube un video de YouTube que ya había
  // terminado de ver, en el minuto en que se había mandado originalmente, en vez de reconocer que
  // ya había terminado — prefiere que la app pregunte antes de tocar nada en la tele.
  private sealed interface PendingResume {
    data class Receiver(val host: String, val status: PlaybackStatus) : PendingResume
    data class SmartTube(
      val host: String,
      val videoUrl: String?,
      val durationMs: Long?,
      val status: PlaybackStatus,
      val rawPositionMs: Long,
      val rawObservedAtMs: Long,
    ) : PendingResume
  }

  private var pendingResume: PendingResume? = null

  /**
   * Al entrar a esta pantalla (ej. tras cerrar y reabrir la app) puede que ya haya algo
   * reproduciéndose en la tele de un envío anterior, en vez de que el usuario vaya a enviar algo
   * nuevo — se revisa antes de mostrar el formulario, con [SendState.CheckingResumableSession]
   * mientras tanto (antes se quedaba sin ningún aviso, como si no estuviera pasando nada). Se
   * consulta primero el receptor propio (`getPlaybackStatus`, no-op si no tiene nada cargado) y,
   * si no hay nada ahí, SmartTube (`getSmartTubePlaybackPosition`); ninguna de las dos reporta
   * error si simplemente no hay nada reproduciéndose, solo `null`.
   *
   * Si se detecta algo, **no se actúa solo**: se guarda en [pendingResume] y se pasa a
   * [SendState.ConfirmResume], para que [confirmResume]/[declineResume] decidan qué hacer según
   * lo que el usuario responda.
   *
   * No se pisa un envío que ya esté en curso: si para cuando esta consulta (async) termina [send]
   * ya cambió el estado (ej. por un enlace compartido en [initialUrl]), se descarta el resultado
   * en vez de sobreescribirlo.
   */
  private fun checkAlreadyPlaying(host: String) {
    _state.value = SendState.CheckingResumableSession
    viewModelScope.launch {
      val receiverStatus = adbClient.getPlaybackStatus(host).getOrNull()
      if (receiverStatus != null) {
        if (_state.value != SendState.CheckingResumableSession) return@launch
        pendingResume = PendingResume.Receiver(host, receiverStatus)
        _state.value = SendState.ConfirmResume(isYoutube = false, estimatedStatus = receiverStatus)
        return@launch
      }
      val smartTubePosition = adbClient.getSmartTubePlaybackPosition(host).getOrNull()
      if (smartTubePosition == null) {
        if (_state.value == SendState.CheckingResumableSession) _state.value = SendState.Idle
        return@launch
      }
      if (_state.value != SendState.CheckingResumableSession) return@launch
      // dumpsys media_session no sirve por sí solo para recuperar la posición real: SmartTube
      // solo empuja un "position=" fresco en eventos reales (play/pausa/seek), así que si el
      // video lleva reproduciéndose sin interrupciones, ese valor puede llevar igual de tiempo sin
      // refrescarse — usarlo tal cual hacía que la barra "volviera a 0:00" al retomar, con el video
      // ya avanzado de verdad. Se prefiere el checkpoint propio (ver [PlaybackCheckpointStore]),
      // guardado en cada sondeo mientras esta pantalla estuvo abierta la última vez, y se
      // extrapola con el reloj de este teléfono (no el de la tele, que no es comparable).
      val checkpoint = playbackCheckpointStore.get()
      val recoveryNowMs = nowMs()
      val lastYoutubeUrl = historyStore.getAll().firstOrNull()?.url?.takeIf(::isYoutubeUrl)
      val resumedDurationMs: Long?
      val resumedPlaybackStatus: PlaybackStatus
      if (checkpoint != null) {
        val elapsedSincePersistedMs = (recoveryNowMs - checkpoint.wallClockMs).coerceAtLeast(0L)
        val extrapolatedPositionMs = checkpoint.positionMs + if (checkpoint.isPlaying) elapsedSincePersistedMs else 0L
        val cappedPositionMs = checkpoint.durationMs
          .takeIf { it > 0 }
          ?.let { extrapolatedPositionMs.coerceAtMost(it) }
          ?: extrapolatedPositionMs
        resumedDurationMs = checkpoint.durationMs.takeIf { it > 0 }
        resumedPlaybackStatus =
          PlaybackStatus(cappedPositionMs, checkpoint.durationMs, smartTubePosition.isPlaying, smartTubePosition.bufferedPositionMs)
      } else {
        // Sin checkpoint todavía (ej. primera vez tras actualizar la app) — se recae en el
        // comportamiento anterior: duración recalculada desde el historial, posición cruda de
        // dumpsys tal cual (puede verse en 0:00 si lleva rato sin refrescarse, pero no es peor que
        // antes de este cambio).
        resumedDurationMs = lastYoutubeUrl?.let { youtubeDurationResolver.resolveDurationMs(it) }
        if (_state.value != SendState.CheckingResumableSession) return@launch
        resumedPlaybackStatus = PlaybackStatus(
          smartTubePosition.positionMs,
          resumedDurationMs ?: 0L,
          smartTubePosition.isPlaying,
          smartTubePosition.bufferedPositionMs,
        )
      }
      pendingResume = PendingResume.SmartTube(
        host = host,
        videoUrl = lastYoutubeUrl,
        durationMs = resumedDurationMs,
        status = resumedPlaybackStatus,
        rawPositionMs = smartTubePosition.positionMs,
        // Se ancla retrocediendo desde recoveryNowMs lo que ya se extrapoló (resumedPlaybackStatus
        // .positionMs - smartTubePosition.positionMs), para que si se confirma, el primer sondeo
        // real siga extrapolando desde ahí en vez de reiniciar.
        rawObservedAtMs = recoveryNowMs - (resumedPlaybackStatus.positionMs - smartTubePosition.positionMs),
      )
      _state.value = SendState.ConfirmResume(isYoutube = true, estimatedStatus = resumedPlaybackStatus)
    }
  }

  /** El usuario confirmó que sigue viendo lo que [checkAlreadyPlaying] detectó — recién ahora se
   * actúa sobre la tele: se muestra el control remoto correspondiente y arranca el sondeo. */
  fun confirmResume() {
    val pending = pendingResume ?: return
    pendingResume = null
    when (pending) {
      is PendingResume.Receiver -> {
        controllingSmartTube = false
        _playbackStatus.value = pending.status
        _state.value = SendState.Success(mediaUrl = "", resumed = true)
        startStatusPolling(pending.host)
      }
      is PendingResume.SmartTube -> {
        controllingSmartTube = true
        smartTubeDurationMs = pending.durationMs
        currentSmartTubeVideoUrl = pending.videoUrl
        finishedSyncDone = false
        _playbackStatus.value = pending.status
        _state.value = SendState.YoutubeSuccess(
          videoUrl = pending.videoUrl.orEmpty(),
          durationAvailable = pending.durationMs != null,
          resumed = true,
        )
        startSmartTubeStatusPolling(
          pending.host,
          knownRawPositionMs = pending.rawPositionMs,
          knownRawObservedAtMs = pending.rawObservedAtMs,
        )
      }
    }
  }

  /** El usuario dijo que no es lo que sigue viendo (ej. ya terminó ese video) — se descarta sin
   * tocar la tele, y se limpia el checkpoint para no seguir ofreciendo retomar algo que ya no es
   * vigente la próxima vez que se abra esta pantalla. */
  fun declineResume() {
    pendingResume = null
    playbackCheckpointStore.clear()
    _playbackStatus.value = null
    _state.value = SendState.Idle
  }

  fun send(url: String) {
    // Si ya se estaba mandando otro video de YouTube por SmartTube, se homologa su progreso antes
    // de perder el rastro de cuál era (ver [syncOnLeavingSmartTubeVideo]/[onCleared]) — si no, un
    // segundo envío explícito en la misma sesión (sin cerrar la app de por medio) dejaría ese
    // primer video sin homologar.
    syncOnLeavingSmartTubeVideo()
    val trimmedUrl = url.trim()
    val host = tvHostStore.get()
    knownServers = null
    failedServerUrls.clear()
    lastAttemptedServerUrl = null
    lastInputUrl = trimmedUrl
    controllingSmartTube = false
    pendingResume = null
    smartTubeStatusPollingJob?.cancel()
    smartTubeDurationMs = null
    currentSmartTubeVideoUrl = null
    finishedSyncDone = false
    // Un envío explícito es de un video distinto al que pudiera estar recuperado por checkpoint
    // (ver checkAlreadyPlaying) — se limpia para no arrastrar la posición/duración de otro video
    // si algo vuelve a leer el checkpoint antes de que el primer sondeo de este envío lo refresque.
    playbackCheckpointStore.clear()
    when {
      host == null -> _state.value = SendState.NoTvSelected
      !looksLikeHttpUrl(trimmedUrl) -> _state.value = SendState.InvalidUrl
      isYoutubeUrl(trimmedUrl) -> sendYoutubeLink(host, trimmedUrl)
      else -> resolveAndSend(host, trimmedUrl)
    }
  }

  /** YouTube no expone un archivo directo razonable para [UrlResolver], y aunque lo hiciera,
   * Roman prefiere verlo con SmartTube en la tele — ver [AdbClient.launchYoutubeVideo]. */
  private fun sendYoutubeLink(host: String, url: String) {
    viewModelScope.launch {
      _state.value = SendState.CheckingYoutubeApp
      val apkUrl = smartTubeReleaseResolver.resolveStableApkUrl()
      adbClient.launchYoutubeVideo(host, url, apkUrl).fold(
        onSuccess = { outcome ->
          _state.value = when (outcome) {
            YoutubeLaunchOutcome.SENT_TO_SMARTTUBE -> {
              lastInputUrl?.let { recordHistory(it) }
              controllingSmartTube = true
              currentSmartTubeVideoUrl = url
              finishedSyncDone = false
              smartTubeDurationMs = youtubeDurationResolver.resolveDurationMs(url)
              _playbackStatus.value = null
              startSmartTubeStatusPolling(host)
              SendState.YoutubeSuccess(url, durationAvailable = smartTubeDurationMs != null)
            }
            YoutubeLaunchOutcome.OPENED_DOWNLOADER -> SendState.YoutubeAppMissing(apkUrl, downloaderOpened = true)
            YoutubeLaunchOutcome.OPENED_APPSTORE_FOR_DOWNLOADER ->
              SendState.YoutubeAppMissing(apkUrl, downloaderOpened = false)
          }
        },
        onFailure = { _state.value = SendState.Failure(friendlySendMessage(it), it.toString()) },
      )
    }
  }

  /** El usuario eligió un servidor de la lista. */
  fun chooseServer(server: ServerOption) {
    val host = tvHostStore.get() ?: return
    lastAttemptedServerUrl = server.url
    viewModelScope.launch {
      _state.value = SendState.TryingServer(server)
      when (val outcome = urlResolver.resolveServer(server.url)) {
        is ResolveOutcome.Resolved -> sendMediaUrl(host, outcome.mediaUrl, outcome.referer)
        else -> {
          failedServerUrls += server.url
          _state.value = SendState.ChooseServer(knownServers.orEmpty(), failedServerUrls.toSet())
        }
      }
    }
  }

  /**
   * El usuario dice que lo que se mandó no funcionó de verdad en la tele (aunque la app haya
   * dicho "enviado") y quiere probar otro servidor de la lista ya encontrada, sin repetir el
   * análisis de la página desde cero.
   */
  fun backToServerList() {
    val servers = knownServers ?: return
    lastAttemptedServerUrl?.let { failedServerUrls += it }
    _state.value = SendState.ChooseServer(servers, failedServerUrls.toSet())
  }

  fun resetState() {
    _state.value = SendState.Idle
  }

  /** Adelanta o retrocede la reproducción en curso. Con SmartTube es un salto fijo de ~10s (tecla
   * de medios estándar — ver [MediaKeyCode]); con nuestro propio reproductor es exacto. */
  fun seek(forward: Boolean) = seekBy(if (forward) SEEK_STEP_MS else -SEEK_STEP_MS)

  /** Salta el opening: adelanta 1:10 de un golpe (solo con nuestro propio reproductor: SmartTube
   * no expone una forma de pedir un salto de un tamaño exacto por tecla de medios). */
  fun skipOpening() = seekBy(SKIP_OPENING_MS)

  private fun seekBy(amountMs: Long) {
    val host = tvHostStore.get() ?: return
    viewModelScope.launch {
      val result = if (controllingSmartTube) {
        val keycode = if (amountMs > 0) MediaKeyCode.FAST_FORWARD else MediaKeyCode.REWIND
        adbClient.sendMediaKeyEvent(host, keycode)
      } else {
        adbClient.seekRelative(host, amountMs)
      }
      result.fold(
        onSuccess = { _remoteControlMessage.value = null },
        onFailure = { _remoteControlMessage.value = friendlyRemoteControlMessage(it) },
      )
    }
  }

  /** Sube o baja un paso el volumen de la tele. */
  fun adjustVolume(up: Boolean) {
    val host = tvHostStore.get() ?: return
    viewModelScope.launch {
      adbClient.adjustVolume(host, up).fold(
        onSuccess = { _remoteControlMessage.value = null },
        onFailure = { _remoteControlMessage.value = friendlyRemoteControlMessage(it) },
      )
    }
  }

  /** Pausa o reanuda la reproducción en curso, con nuestro propio reproductor o con SmartTube
   * (tecla de medios estándar — ver [MediaKeyCode]). */
  fun togglePlayPause() {
    val host = tvHostStore.get() ?: return
    viewModelScope.launch {
      val result = if (controllingSmartTube) {
        adbClient.sendMediaKeyEvent(host, MediaKeyCode.PLAY_PAUSE)
      } else {
        adbClient.togglePlayPause(host)
      }
      result.fold(
        onSuccess = { _remoteControlMessage.value = null },
        onFailure = { _remoteControlMessage.value = friendlyRemoteControlMessage(it) },
      )
    }
  }

  /** El usuario soltó la barra de progreso en [fraction] (0f a 1f) de la duración actual. Sin
   * efecto con SmartTube: no expone un salto a una posición exacta por ADB (la UI ya deshabilita
   * el arrastre en ese caso, pero se cubre aquí también por si acaso). */
  fun seekToFraction(fraction: Float) {
    if (controllingSmartTube) return
    val host = tvHostStore.get() ?: return
    val durationMs = _playbackStatus.value?.durationMs?.takeIf { it > 0 } ?: return
    val positionMs = (durationMs * fraction.coerceIn(0f, 1f)).toLong()
    viewModelScope.launch {
      adbClient.seekTo(host, positionMs).fold(
        onSuccess = {
          _remoteControlMessage.value = null
          // Refleja el salto ya mismo, sin esperar al siguiente tick del polling.
          _playbackStatus.value = _playbackStatus.value?.copy(positionMs = positionMs)
        },
        onFailure = { _remoteControlMessage.value = friendlyRemoteControlMessage(it) },
      )
    }
  }

  private fun startStatusPolling(host: String) {
    statusPollingJob?.cancel()
    statusPollingJob = viewModelScope.launch {
      while (isActive) {
        adbClient.getPlaybackStatus(host).onSuccess { status -> _playbackStatus.value = status }
        delay(STATUS_POLL_INTERVAL_MS)
      }
    }
  }

  /** Igual que [startStatusPolling] pero para SmartTube: combina la posición/buffer en vivo (ver
   * [AdbClient.getSmartTubePlaybackPosition]) con [smartTubeDurationMs], calculada aparte una
   * sola vez. Si falla una lectura puntual, simplemente no actualiza nada en ese tick (no hay
   * `onFailure`) — es sondeo de fondo, no debe tirar ningún error visible por una falla pasajera.
   *
   * `position=` de `dumpsys media_session` es una foto de la última actualización que SmartTube
   * empujó a su `MediaSession` (play/pausa/seek/buffering) — no un valor que SmartTube refresque
   * en cada consulta nuestra. Leerlo tal cual deja la barra congelada entre esos eventos aunque el
   * video sí siga avanzando (confirmado en vivo por Roman: el tiempo total se ve bien, pero la
   * barra no se mueve). Se extrapola localmente: mientras el valor crudo no cambie y esté
   * reproduciendo, se suma el intervalo de sondeo ya transcurrido; en cuanto el valor crudo sí
   * cambia (seek, seguir reproduciendo tras pausa), se vuelve a sincronizar con él — mismo patrón
   * que usa `PlaybackStateCompat.getPosition()` en Android con `position`/`lastPositionUpdateTime`,
   * solo que aquí no se expone ese segundo dato por `dumpsys`, así que se aproxima con nuestro
   * propio intervalo de sondeo en su lugar. */
  /**
   * Extrapola con el reloj de pared real ([nowMs]) en vez de contar sondeos: así, un primer
   * sondeo que llegue casi de inmediato tras [checkAlreadyPlaying] (seedeado con
   * [knownRawPositionMs]/[knownRawObservedAtMs], lo que ya se mostraba al retomar una sesión) no
   * suma de golpe un intervalo entero de más solo porque el valor crudo seguía siendo el mismo —
   * solo suma el tiempo que de verdad pasó desde que ese valor se observó.
   */
  private fun startSmartTubeStatusPolling(
    host: String,
    knownRawPositionMs: Long? = null,
    knownRawObservedAtMs: Long? = null,
  ) {
    smartTubeStatusPollingJob?.cancel()
    smartTubeStatusPollingJob = viewModelScope.launch {
      var lastRawPositionMs: Long? = knownRawPositionMs
      var lastRawObservedAtMs = knownRawObservedAtMs ?: nowMs()
      while (isActive) {
        adbClient.getSmartTubePlaybackPosition(host).onSuccess { position ->
          if (position == null) {
            // SmartTube ya no reporta una sesión activa. Si todavía no había ninguna (el video
            // apenas está arrancando), no es nada raro: se sigue sondeando igual. Pero si ya hubo
            // una, lo más probable es que el video haya terminado y el reproductor se haya cerrado
            // solo — antes esto borraba playbackStatus a null en este mismo tick, lo que dejaba la
            // pantalla en 0:00/--:-- como si nunca se hubiera mandado nada, y de paso impedía
            // homologar "terminado" al salir (syncOnLeavingSmartTubeVideo necesita playbackStatus
            // != null) — confirmado en vivo por Roman: terminó un video y no se homologó nada en
            // su cuenta real de YouTube.
            if (_playbackStatus.value != null) {
              handleSmartTubeSessionEnded()
              return@launch
            }
            return@onSuccess
          }
          val now = nowMs()
          if (position.positionMs != lastRawPositionMs) {
            lastRawPositionMs = position.positionMs
            lastRawObservedAtMs = now
          }
          val elapsedSinceRawMs = if (position.isPlaying) (now - lastRawObservedAtMs).coerceAtLeast(0L) else 0L
          val extrapolatedPositionMs = position.positionMs + elapsedSinceRawMs
          val cappedPositionMs = smartTubeDurationMs
            ?.let { duration -> extrapolatedPositionMs.coerceAtMost(duration) }
            ?: extrapolatedPositionMs
          val status = PlaybackStatus(cappedPositionMs, smartTubeDurationMs ?: 0L, position.isPlaying, position.bufferedPositionMs)
          playbackCheckpointStore.set(PlaybackCheckpoint(cappedPositionMs, smartTubeDurationMs ?: 0L, position.isPlaying, now))
          // En cuanto el sondeo mismo detecta que el video llegó al final no hace falta esperar a
          // que Roman salga de esta pantalla (ver [maybeSyncFinishedSmartTubeVideo]) — si no, un
          // video visto completo sin cerrar la app ni mandar otro se queda sin homologar nunca.
          maybeSyncFinishedSmartTubeVideo(status)
          _playbackStatus.value = status
        }
        delay(STATUS_POLL_INTERVAL_MS)
      }
    }
  }

  /** SmartTube dejó de reportar una sesión activa después de que sí la hubo — ver el comentario en
   * [startSmartTubeStatusPolling]. Congela lo último conocido en vez de borrarlo a null (para que
   * la pantalla no se vea como si nada se hubiera mandado) y le pide a
   * [syncOnLeavingSmartTubeVideo] homologar con eso, por si el sondeo no llegó a detectar la
   * transición a "terminado" antes de que la sesión desapareciera (ej. SmartTube cierra el
   * reproductor apenas termina, antes del siguiente tick). El sondeo ya no tiene nada más que
   * consultar, así que no sigue (ver [startSmartTubeStatusPolling]: esto corre justo antes de un
   * `return@launch`). */
  private fun handleSmartTubeSessionEnded() {
    val status = _playbackStatus.value ?: return
    _playbackStatus.value = status.copy(isPlaying = false)
    syncOnLeavingSmartTubeVideo()
    finishedSyncDone = true
  }

  private fun resolveAndSend(host: String, url: String) {
    viewModelScope.launch {
      _state.value = SendState.Resolving
      when (val outcome = urlResolver.resolve(url)) {
        is ResolveOutcome.Resolved -> sendMediaUrl(host, outcome.mediaUrl, outcome.referer)
        is ResolveOutcome.Servers -> {
          knownServers = outcome.servers
          handleServers(host, outcome.servers)
        }
        is ResolveOutcome.Failed ->
          _state.value = SendState.Failure(friendlyResolveMessage(outcome.error), outcome.error.toString())
        // No debería pasar: resolveAndSend solo se llama tras ya descartar isYoutubeUrl(url) en
        // sendLink — UrlResolver.resolve nunca construye este caso por su cuenta (solo lo arma
        // BrowserScreenViewModel, sin pasar por acá).
        is ResolveOutcome.Youtube -> Unit
      }
    }
  }

  /** Si solo hay un servidor, se avisa y se prueba directo — no hay entre qué elegir. Si hay
   * varios, se le deja escoger al usuario desde el principio, en vez de adivinar cuál intentar. */
  private suspend fun handleServers(host: String, servers: List<ServerOption>) {
    if (servers.size == 1) {
      val only = servers.first()
      lastAttemptedServerUrl = only.url
      _state.value = SendState.TryingServer(only)
      when (val outcome = urlResolver.resolveServer(only.url)) {
        is ResolveOutcome.Resolved -> sendMediaUrl(host, outcome.mediaUrl, outcome.referer)
        is ResolveOutcome.Failed ->
          _state.value = SendState.Failure(friendlyResolveMessage(outcome.error), outcome.error.toString())
        is ResolveOutcome.Servers -> Unit // no debería pasar: resolveServer no devuelve más servidores
        is ResolveOutcome.Youtube -> Unit // no debería pasar: ver resolveAndSend
      }
    } else {
      _state.value = SendState.ChooseServer(servers, failedServerUrls = emptySet())
    }
  }

  private suspend fun sendMediaUrl(host: String, mediaUrl: String, referer: String?) {
    _state.value = SendState.Sending(mediaUrl)
    val urlToSend = if (referer != null) {
      runCatching { mediaProxyController.buildProxyUrl(mediaUrl, referer) }.getOrElse {
        _state.value = SendState.Failure(friendlyProxyMessage(it), it.toString())
        return
      }
    } else {
      mediaUrl
    }
    adbClient.launchVideo(host, urlToSend).fold(
      onSuccess = {
        lastInputUrl?.let { recordHistory(it) }
        _state.value = SendState.Success(mediaUrl)
        _playbackStatus.value = null
        startStatusPolling(host)
      },
      onFailure = { _state.value = SendState.Failure(friendlySendMessage(it), it.toString()) },
    )
  }

  /** Resuelve un título legible para el enlace que el usuario mandó (no la URL técnica ya
   * resuelta) antes de guardarlo en el historial — no bloquea el éxito del envío en sí, que ya se
   * reportó arriba; si el título tarda o falla, [PageTitleResolver] ya trae su propio fallback
   * (nombre de archivo o dominio), nunca lo deja vacío. */
  private fun recordHistory(url: String) {
    viewModelScope.launch {
      val title = pageTitleResolver.resolve(url)
      historyStore.add(url, title)
    }
  }

  private fun looksLikeHttpUrl(url: String): Boolean =
    url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

  private fun friendlyResolveMessage(throwable: Throwable): String = when (throwable) {
    is TimeoutException ->
      "No se encontró un video directo en esa página en el tiempo esperado. Funciona mejor con " +
        "un enlace directo al archivo (.mp4, .m3u8) o páginas simples sin reproductor complejo."
    else -> "No se pudo analizar ese enlace (${throwable::class.simpleName})."
  }

  private fun friendlyProxyMessage(throwable: Throwable): String =
    "No se pudo preparar el envío (${throwable.message ?: throwable::class.simpleName}). Revisa que " +
      "el teléfono esté conectado a la misma Wi-Fi que la tele."

  private fun friendlySendMessage(throwable: Throwable): String = when (throwable) {
    is AdbAuthException ->
      "La tele pidió autorizar esta conexión. Revisa su pantalla, acepta el diálogo y vuelve a " +
        "intentar."
    is AdbTimeoutException -> "La tele no respondió a tiempo. Revisa que esté encendida."
    is AdbConnectException ->
      "No se pudo conectar con la tele. Revisa que esté en la misma Wi-Fi. Si antes sí conectaba " +
        "y no pidió autorizar nada ahora, prueba apagar y volver a encender \"Depuración ADB\" " +
        "en sus Opciones de desarrollador."
    else -> "No se pudo enviar el video a la tele (${throwable::class.simpleName})."
  }

  private fun friendlyRemoteControlMessage(throwable: Throwable): String = when (throwable) {
    is AdbTimeoutException -> "La tele no respondió a tiempo."
    is AdbConnectException -> "No se pudo conectar con la tele."
    else -> "No se pudo mandar el comando (${throwable::class.simpleName})."
  }

  // Visibilidad ampliada (el default de ViewModel es protected) a propósito: los tests la
  // necesitan para parar el polling de [startStatusPolling] al terminar — si no, es un bucle que
  // no se cancela solo y, bajo UnconfinedTestDispatcher, gira sin fin consumiendo CPU real.
  public override fun onCleared() {
    super.onCleared()
    // Por si se sale de esta pantalla con un video a medias (no terminado — eso ya se homologa
    // solo desde el sondeo, ver [maybeSyncFinishedSmartTubeVideo]) — para que esa posición también
    // quede reflejada en la cuenta real en vez de perderse.
    syncOnLeavingSmartTubeVideo()
    statusPollingJob?.cancel()
    smartTubeStatusPollingJob?.cancel()
    // El servicio en primer plano del proxy solo hace falta mientras el usuario está viendo
    // esta pantalla — ver [MediaProxyController.buildProxyUrl].
    mediaProxyController.stop()
  }

  /** Llamado desde cada tick del sondeo de SmartTube ([startSmartTubeStatusPolling]): en cuanto
   * detecta que el video llegó al final, pide homologar "completo" sin esperar a que Roman salga
   * de esta pantalla — si no, un video visto completo sin cerrar la app ni mandar otro se queda
   * sin homologar para siempre (confirmado en vivo: Roman vio uno completo sin salir de la
   * pantalla y no se homologó). Solo reacciona a esa transición una vez ([finishedSyncDone]): no
   * dispara un WebView nuevo en cada tick mientras el video sigue a medias — eso, si hace falta
   * (se sale de esta pantalla antes de que termine), lo cubre [syncOnLeavingSmartTubeVideo].
   *
   * "Terminado" se aproxima con [FINISHED_EPSILON_MS]: no hay una señal explícita de "este video
   * se acabó" por ADB, solo la posición/duración ya conocidas. */
  private fun maybeSyncFinishedSmartTubeVideo(status: PlaybackStatus) {
    if (finishedSyncDone) return
    val url = currentSmartTubeVideoUrl ?: return
    if (!controllingSmartTube || status.durationMs <= 0) return
    if (status.positionMs < status.durationMs - FINISHED_EPSILON_MS) return
    finishedSyncDone = true
    youtubeWatchProgressSyncer.sync(url, status.positionMs, status.durationMs, finished = true)
  }

  /** Llamado al salir de esta pantalla ([onCleared]) o al mandar otro video ([send]) mientras uno
   * de YouTube seguía en curso por SmartTube: homologa la posición en la que se quedó, terminado o
   * no. Si ya se homologó como terminado desde el sondeo ([maybeSyncFinishedSmartTubeVideo]) no
   * hace falta pedirlo de nuevo. */
  private fun syncOnLeavingSmartTubeVideo() {
    if (finishedSyncDone) return
    val url = currentSmartTubeVideoUrl ?: return
    val status = _playbackStatus.value ?: return
    if (!controllingSmartTube || status.durationMs <= 0) return
    val finished = status.positionMs >= status.durationMs - FINISHED_EPSILON_MS
    youtubeWatchProgressSyncer.sync(url, status.positionMs, status.durationMs, finished)
  }

  companion object {
    private const val SEEK_STEP_MS = 10_000L
    private const val SKIP_OPENING_MS = 70_000L
    private const val STATUS_POLL_INTERVAL_MS = 1_000L
    private const val FINISHED_EPSILON_MS = 5_000L
  }
}

sealed interface SendState {
  object Idle : SendState

  /** Comprobando si ya hay algo reproduciéndose en la tele de un envío anterior (ver
   * [SendScreenViewModel.checkAlreadyPlaying]), antes de mostrar el formulario para enviar algo
   * nuevo. */
  object CheckingResumableSession : SendState

  /** [SendScreenViewModel.checkAlreadyPlaying] detectó algo potencialmente en reproducción, pero
   * en vez de resolverlo solo se le pregunta al usuario — ver
   * [SendScreenViewModel.confirmResume]/[SendScreenViewModel.declineResume]. [isYoutube]: si es
   * SmartTube (true) o el receptor propio (false). [estimatedStatus]: posición/duración estimadas
   * para mostrar algo de contexto en la pregunta (puede no estar disponible). */
  data class ConfirmResume(val isYoutube: Boolean, val estimatedStatus: PlaybackStatus?) : SendState
  object Resolving : SendState
  data class TryingServer(val server: ServerOption) : SendState
  data class Sending(val mediaUrl: String) : SendState

  /** [resumed]: true cuando no se acaba de enviar nada en esta pantalla, sino que se detectó algo
   * ya en reproducción al entrar (ver [SendScreenViewModel.checkAlreadyPlaying]) — cambia el texto
   * mostrado, no el control remoto en sí. */
  data class Success(val mediaUrl: String, val resumed: Boolean = false) : SendState
  object NoTvSelected : SendState
  object InvalidUrl : SendState
  data class ChooseServer(val servers: List<ServerOption>, val failedServerUrls: Set<String>) : SendState
  data class Failure(val friendlyMessage: String, val detail: String) : SendState

  /** Buscando SmartTube/Downloader en la tele (ver [AdbClient.launchYoutubeVideo]). */
  object CheckingYoutubeApp : SendState

  /** El enlace de YouTube se mandó a SmartTube. [durationAvailable]: si se pudo calcular la
   * duración real del video (ver [YoutubeDurationResolver]) para la barra de progreso completa;
   * si no, solo se muestra el tiempo transcurrido, sin duración ni barra llenándose. [resumed]:
   * igual que en [Success], true si se detectó ya en reproducción al entrar en vez de acabarse de
   * enviar. */
  data class YoutubeSuccess(val videoUrl: String, val durationAvailable: Boolean, val resumed: Boolean = false) :
    SendState

  /** SmartTube no está instalada. [apkUrl] es la liga del APK ya resuelta (ver
   * [SmartTubeReleaseResolver]), por si Roman la tiene que pegar a mano. [downloaderOpened] dice
   * si se abrió Downloader con esa liga (true) o su ficha en la Amazon Appstore (false, porque
   * tampoco Downloader estaba instalada). */
  data class YoutubeAppMissing(val apkUrl: String, val downloaderOpened: Boolean) : SendState
}
