package com.romandev.firetvcast.ui.send

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.romandev.firetvcast.data.AdbClient
import com.romandev.firetvcast.data.TvHostStore
import com.romandev.firetvcast.data.UrlResolver
import dadb.AdbAuthException
import dadb.AdbConnectException
import dadb.AdbTimeoutException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SendScreenViewModel(
  private val urlResolver: UrlResolver,
  private val adbClient: AdbClient,
  private val tvHostStore: TvHostStore,
) : ViewModel() {

  val tvHost: String? get() = tvHostStore.get()

  private val _state = MutableStateFlow<SendState>(SendState.Idle)
  val state: StateFlow<SendState> = _state.asStateFlow()

  fun send(url: String) {
    val trimmedUrl = url.trim()
    val host = tvHostStore.get()
    when {
      host == null -> _state.value = SendState.NoTvSelected
      !looksLikeHttpUrl(trimmedUrl) -> _state.value = SendState.InvalidUrl
      else -> sendToTv(host, trimmedUrl)
    }
  }

  fun resetState() {
    _state.value = SendState.Idle
  }

  private fun sendToTv(host: String, url: String) {
    viewModelScope.launch {
      _state.value = SendState.Resolving
      val mediaUrl = urlResolver.resolveDirectMediaUrl(url).fold(
        onSuccess = { it },
        onFailure = {
          _state.value = SendState.Failure(friendlyResolveMessage(it), it.toString())
          return@launch
        },
      )
      _state.value = SendState.Sending(mediaUrl)
      adbClient.launchVideo(host, mediaUrl).fold(
        onSuccess = { _state.value = SendState.Success(mediaUrl) },
        onFailure = { _state.value = SendState.Failure(friendlySendMessage(it), it.toString()) },
      )
    }
  }

  private fun looksLikeHttpUrl(url: String): Boolean =
    url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

  private fun friendlyResolveMessage(throwable: Throwable): String = when (throwable) {
    is TimeoutCancellationException ->
      "No se encontró un video directo en esa página en el tiempo esperado. Funciona mejor con " +
        "un enlace directo al archivo (.mp4, .m3u8) o páginas simples sin reproductor complejo."
    else -> "No se pudo analizar ese enlace (${throwable::class.simpleName})."
  }

  private fun friendlySendMessage(throwable: Throwable): String = when (throwable) {
    is AdbAuthException ->
      "La tele pidió autorizar esta conexión. Revisa su pantalla, acepta el diálogo y vuelve a " +
        "intentar."
    is AdbTimeoutException -> "La tele no respondió a tiempo. Revisa que esté encendida."
    is AdbConnectException -> "No se pudo conectar con la tele. Revisa que esté en la misma Wi-Fi."
    else -> "No se pudo enviar el video a la tele (${throwable::class.simpleName})."
  }
}

sealed interface SendState {
  object Idle : SendState
  object Resolving : SendState
  data class Sending(val mediaUrl: String) : SendState
  data class Success(val mediaUrl: String) : SendState
  object NoTvSelected : SendState
  object InvalidUrl : SendState
  data class Failure(val friendlyMessage: String, val detail: String) : SendState
}
