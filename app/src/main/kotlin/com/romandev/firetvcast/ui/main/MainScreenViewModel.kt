package com.romandev.firetvcast.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.romandev.firetvcast.data.AdbClient
import com.romandev.firetvcast.data.AdbDeviceDiscovery
import com.romandev.firetvcast.data.ReceiverInstallOutcome
import com.romandev.firetvcast.data.ReceiverReleaseResolver
import com.romandev.firetvcast.data.TvHostStore
import dadb.AdbAuthException
import dadb.AdbConnectException
import dadb.AdbTimeoutException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class MainScreenViewModel(
  private val adbClient: AdbClient,
  private val deviceDiscovery: AdbDeviceDiscovery,
  private val tvHostStore: TvHostStore,
  private val receiverReleaseResolver: ReceiverReleaseResolver,
) : ViewModel() {

  private val _tvHost = MutableStateFlow(tvHostStore.get())
  val tvHost: StateFlow<String?> = _tvHost.asStateFlow()

  private val _discoveryState = MutableStateFlow<DiscoveryState>(DiscoveryState.Idle)
  val discoveryState: StateFlow<DiscoveryState> = _discoveryState.asStateFlow()

  private val _adbTestState = MutableStateFlow<AdbTestState>(AdbTestState.Idle)
  val adbTestState: StateFlow<AdbTestState> = _adbTestState.asStateFlow()

  private val _receiverInstallState = MutableStateFlow<ReceiverInstallState>(ReceiverInstallState.Idle)
  val receiverInstallState: StateFlow<ReceiverInstallState> = _receiverInstallState.asStateFlow()

  init {
    // Al elegir una tele desde la lista ya se prueba sola (ver selectTvHost), pero al cerrar y
    // reabrir la app con una tele ya guardada de antes, este ViewModel se construye de nuevo sin
    // pasar por selectTvHost - se quedaba con el encabezado en gris ("seleccionada, sin probar")
    // hasta que el usuario tocaba "Probar conexión" a mano. Roman lo señaló en vivo: "se queda sin
    // conexión, siempre se tiene que validar manualmente".
    if (_tvHost.value != null) testAdbConnection()
  }

  fun discoverTv() {
    _discoveryState.value = DiscoveryState.Searching
    viewModelScope.launch {
      val found = deviceDiscovery.discover()
      _discoveryState.value = if (found.isEmpty()) {
        DiscoveryState.Empty
      } else {
        DiscoveryState.Found(found)
      }
    }
  }

  fun selectTvHost(host: String) {
    tvHostStore.set(host)
    _tvHost.value = host
    _discoveryState.value = DiscoveryState.Idle
    _adbTestState.value = AdbTestState.Idle
    testAdbConnection()
  }

  /** Quita la tele seleccionada (vuelve al estado "ninguna tele"), sin borrar nada más — para
   * elegir otra o reintentar el pareo ADB desde cero si algo quedó mal (ej. la llave RSA cambió
   * tras borrar los datos de la app y la tele sigue recordando la llave vieja). */
  fun disconnectTv() {
    tvHostStore.clear()
    _tvHost.value = null
    _adbTestState.value = AdbTestState.Idle
  }

  fun testAdbConnection() {
    val host = _tvHost.value ?: return
    _adbTestState.value = AdbTestState.Testing
    viewModelScope.launch {
      _adbTestState.value = adbClient.testConnection(host).fold(
        onSuccess = { detail -> AdbTestState.Success(detail) },
        onFailure = { throwable -> AdbTestState.Failure(friendlyMessageFor(throwable), throwable.toString()) },
      )
    }
  }

  fun installReceiver() {
    val host = _tvHost.value ?: return
    _receiverInstallState.value = ReceiverInstallState.Installing
    viewModelScope.launch {
      val apkUrl = receiverReleaseResolver.resolveApkUrl()
      _receiverInstallState.value = adbClient.installReceiver(host, apkUrl).fold(
        onSuccess = { outcome -> ReceiverInstallState.Done(outcome) },
        onFailure = { throwable -> ReceiverInstallState.Failure(friendlyMessageFor(throwable), throwable.toString()) },
      )
    }
  }

  private fun friendlyMessageFor(throwable: Throwable): String = when (throwable) {
    is AdbAuthException ->
      "La tele pidió autorizar esta conexión. Revisa su pantalla, acepta el diálogo (marca " +
        "\"Permitir siempre\") y vuelve a intentar."
    is AdbTimeoutException ->
      "La tele no respondió a tiempo. Revisa que esté encendida, en la misma red Wi-Fi, y que " +
        "la depuración ADB siga activada, y vuelve a intentar."
    is AdbConnectException ->
      "No se pudo conectar con la tele. Revisa que esté encendida y en la misma red Wi-Fi. Si " +
        "antes sí conectaba y no pidió autorizar nada ahora, prueba apagar y volver a encender " +
        "\"Depuración ADB\" en sus Opciones de desarrollador (puede pasar tras borrar los datos " +
        "de esta app)."
    else -> "Ocurrió un error inesperado (${throwable::class.simpleName})."
  }
}

sealed interface DiscoveryState {
  object Idle : DiscoveryState
  object Searching : DiscoveryState
  object Empty : DiscoveryState
  data class Found(val hosts: List<String>) : DiscoveryState
}

sealed interface AdbTestState {
  object Idle : AdbTestState
  object Testing : AdbTestState
  data class Success(val detail: String) : AdbTestState
  data class Failure(val friendlyMessage: String, val detail: String) : AdbTestState
}

sealed interface ReceiverInstallState {
  object Idle : ReceiverInstallState
  object Installing : ReceiverInstallState
  data class Done(val outcome: ReceiverInstallOutcome) : ReceiverInstallState
  data class Failure(val friendlyMessage: String, val detail: String) : ReceiverInstallState
}
