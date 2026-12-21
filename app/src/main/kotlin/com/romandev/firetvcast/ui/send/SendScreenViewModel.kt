package com.romandev.firetvcast.ui.send

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.romandev.firetvcast.data.AdbClient
import com.romandev.firetvcast.data.MediaProxyController
import com.romandev.firetvcast.data.ResolveOutcome
import com.romandev.firetvcast.data.SendHistoryStore
import com.romandev.firetvcast.data.ServerOption
import com.romandev.firetvcast.data.TvHostStore
import com.romandev.firetvcast.data.UrlResolver
import dadb.AdbAuthException
import dadb.AdbConnectException
import dadb.AdbTimeoutException
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SendScreenViewModel(
  private val urlResolver: UrlResolver,
  private val adbClient: AdbClient,
  private val tvHostStore: TvHostStore,
  private val historyStore: SendHistoryStore,
  private val mediaProxyController: MediaProxyController,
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

  private val _remoteControlMessage = MutableStateFlow<String?>(null)

  /** Mensaje de error de un control remoto (volumen/avance); null si el último intento salió bien. */
  val remoteControlMessage: StateFlow<String?> = _remoteControlMessage.asStateFlow()

  fun send(url: String) {
    val trimmedUrl = url.trim()
    val host = tvHostStore.get()
    knownServers = null
    failedServerUrls.clear()
    lastAttemptedServerUrl = null
    lastInputUrl = trimmedUrl
    when {
      host == null -> _state.value = SendState.NoTvSelected
      !looksLikeHttpUrl(trimmedUrl) -> _state.value = SendState.InvalidUrl
      else -> resolveAndSend(host, trimmedUrl)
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

  /** Adelanta o retrocede la reproducción en curso 10 segundos (solo con nuestro propio reproductor). */
  fun seek(forward: Boolean) = seekBy(if (forward) SEEK_STEP_MS else -SEEK_STEP_MS)

  /** Salta el opening: adelanta 1:10 de un golpe (solo con nuestro propio reproductor). */
  fun skipOpening() = seekBy(SKIP_OPENING_MS)

  private fun seekBy(amountMs: Long) {
    val host = tvHostStore.get() ?: return
    viewModelScope.launch {
      adbClient.seekRelative(host, amountMs).fold(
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

  /** Pausa o reanuda la reproducción en curso (solo funciona con nuestro propio reproductor). */
  fun togglePlayPause() {
    val host = tvHostStore.get() ?: return
    viewModelScope.launch {
      adbClient.togglePlayPause(host).fold(
        onSuccess = { _remoteControlMessage.value = null },
        onFailure = { _remoteControlMessage.value = friendlyRemoteControlMessage(it) },
      )
    }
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
        lastInputUrl?.let(historyStore::add)
        _state.value = SendState.Success(mediaUrl)
      },
      onFailure = { _state.value = SendState.Failure(friendlySendMessage(it), it.toString()) },
    )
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
    is AdbConnectException -> "No se pudo conectar con la tele. Revisa que esté en la misma Wi-Fi."
    else -> "No se pudo enviar el video a la tele (${throwable::class.simpleName})."
  }

  private fun friendlyRemoteControlMessage(throwable: Throwable): String = when (throwable) {
    is AdbTimeoutException -> "La tele no respondió a tiempo."
    is AdbConnectException -> "No se pudo conectar con la tele."
    else -> "No se pudo mandar el comando (${throwable::class.simpleName})."
  }

  override fun onCleared() {
    super.onCleared()
    // El servicio en primer plano del proxy solo hace falta mientras el usuario está viendo
    // esta pantalla — ver [MediaProxyController.buildProxyUrl].
    mediaProxyController.stop()
  }

  companion object {
    private const val SEEK_STEP_MS = 10_000L
    private const val SKIP_OPENING_MS = 70_000L
  }
}

sealed interface SendState {
  object Idle : SendState
  object Resolving : SendState
  data class TryingServer(val server: ServerOption) : SendState
  data class Sending(val mediaUrl: String) : SendState
  data class Success(val mediaUrl: String) : SendState
  object NoTvSelected : SendState
  object InvalidUrl : SendState
  data class ChooseServer(val servers: List<ServerOption>, val failedServerUrls: Set<String>) : SendState
  data class Failure(val friendlyMessage: String, val detail: String) : SendState
}
