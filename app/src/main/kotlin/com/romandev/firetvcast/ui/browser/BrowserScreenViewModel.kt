package com.romandev.firetvcast.ui.browser

import android.os.Bundle
import android.webkit.WebResourceResponse
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.romandev.firetvcast.data.AdblockFilter
import com.romandev.firetvcast.data.BrowserHistoryStore
import com.romandev.firetvcast.data.BrowserTabsStore
import com.romandev.firetvcast.data.PersistedTab
import com.romandev.firetvcast.data.ResolveOutcome
import com.romandev.firetvcast.data.UrlResolver
import com.romandev.firetvcast.data.isYoutubeUrl
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Resultado de volver a correr [UrlResolver] sobre la página activa tras quedarse unos segundos
 * en ella (ver `BrowserScreen`'s `LaunchedEffect` con `delay`) — para que el botón de enviar
 * refleje si de verdad se encontró algo, en vez de parecer que cualquier página se puede mandar. */
sealed interface SendDetectionState {
  data object Idle : SendDetectionState
  data object Checking : SendDetectionState
  data class Found(val outcome: ResolveOutcome) : SendDetectionState
  data object NotFound : SendDetectionState
}

/** Una pestaña del navegador. No carga un `WebView` propio — ver [BrowserScreenViewModel]: todas
 * las pestañas comparten un único `WebView` reciclado, que guarda/restaura su estado de
 * navegación por pestaña (`Bundle` de [BrowserScreenViewModel.navigationStateFor]). */
data class BrowserTab(
  val id: Long,
  val url: String,
  val title: String? = null,
  val isIncognito: Boolean = false,
)

class BrowserScreenViewModel(
  private val historyStore: BrowserHistoryStore,
  private val tabsStore: BrowserTabsStore,
  private val adblockFilter: AdblockFilter,
  private val urlResolver: UrlResolver,
) : ViewModel() {

  // `Bundle` de `WebView.saveState()` por pestaña — vive solo en memoria (se pierde al matar el
  // proceso, a propósito: ver nota de arquitectura "sin límite duro, estilo Chrome" en el vault).
  // Una pestaña sin entrada aquí (nueva, o reabierta tras reiniciar la app) simplemente hace
  // `loadUrl` fresco en vez de recuperar el render exacto.
  private val navigationStates = mutableMapOf<Long, Bundle>()
  private var nextTabId: Long

  private val _tabs: MutableStateFlow<List<BrowserTab>>
  val tabs: StateFlow<List<BrowserTab>>

  private val _activeTabId: MutableStateFlow<Long?>
  val activeTabId: StateFlow<Long?>

  val adblockEnabled: StateFlow<Boolean> get() = adblockFilter.enabled

  private val _sendDetection = MutableStateFlow<SendDetectionState>(SendDetectionState.Idle)
  val sendDetection: StateFlow<SendDetectionState> = _sendDetection.asStateFlow()
  private var detectionJob: Job? = null

  init {
    val persisted = tabsStore.getAll().map { BrowserTab(id = it.id, url = it.url, title = it.title) }
    nextTabId = (persisted.maxOfOrNull { it.id } ?: -1L) + 1
    val initialTabs = persisted.ifEmpty { listOf(buildTab(HOME_URL, isIncognito = false)) }
    _tabs = MutableStateFlow(initialTabs)
    tabs = _tabs.asStateFlow()
    _activeTabId = MutableStateFlow(initialTabs.first().id)
    activeTabId = _activeTabId.asStateFlow()
  }

  val activeTab: BrowserTab?
    get() = _tabs.value.firstOrNull { it.id == _activeTabId.value }

  /** Llamado desde `WebViewClient.shouldInterceptRequest` — no nulo corta la petición en seco. */
  fun interceptRequest(url: String): WebResourceResponse? =
    if (adblockEnabled.value && adblockFilter.isBlocked(url)) adblockFilter.blockedResponse() else null

  fun toggleAdblock() = adblockFilter.setEnabled(!adblockEnabled.value)

  /** Abre [url] en una pestaña nueva y la vuelve la activa — usado por "reabrir" desde el
   * historial de navegación y al entrar con un `openUrl` pendiente. */
  fun openInNewTab(url: String, isIncognito: Boolean = false) {
    val tab = buildTab(url, isIncognito)
    _tabs.value = _tabs.value + tab
    _activeTabId.value = tab.id
    persistTabs()
    resetDetection()
  }

  fun newTab(isIncognito: Boolean = false) = openInNewTab(HOME_URL, isIncognito)

  fun switchTab(id: Long) {
    _activeTabId.value = id
    resetDetection()
  }

  fun closeTab(id: Long) {
    navigationStates.remove(id)
    val remaining = _tabs.value.filterNot { it.id == id }
    if (_activeTabId.value == id) {
      _activeTabId.value = remaining.lastOrNull()?.id
    }
    _tabs.value = remaining
    if (remaining.isEmpty()) newTab()
    persistTabs()
  }

  /** La URL de la pestaña cambió — por una navegación completa o porque el sitio actualizó su
   * propia historia sin recargar (SPA: moverse de la portada de YouTube a un video concreto no
   * dispara `onPageFinished` otra vez, solo `doUpdateVisitedHistory`). Separado de [onPageVisited]
   * para que la barra de direcciones y "Enviar esto a la tele" siempre reflejen la URL real, sin
   * escribir al historial en cada cambio interno de un SPA (sería demasiado ruido). */
  fun onUrlChanged(tabId: Long, url: String) {
    updateTab(tabId) { it.copy(url = url) }
    persistTabs()
    resetDetection()
  }

  /** La pestaña terminó de cargar una página — actualiza su metadata y, si no es incógnita, la
   * registra en el historial de navegación. [title] puede llegar antes por [onTitleChanged]; se
   * vuelve a mandar aquí porque es el punto donde ya se sabe que la carga terminó de verdad. */
  fun onPageVisited(tabId: Long, url: String, title: String?) {
    updateTab(tabId) { it.copy(url = url, title = title ?: it.title) }
    val tab = _tabs.value.firstOrNull { it.id == tabId } ?: return
    if (!tab.isIncognito) {
      viewModelScope.launch { historyStore.add(url, tab.title) }
    }
    persistTabs()
    resetDetection()
  }

  /** Se llama cuando el usuario lleva unos segundos sin cambiar de página (ver `LaunchedEffect`
   * con `delay` en `BrowserScreen`) — vuelve a correr la misma detección de contenido que ya usa
   * `SendScreen` ([UrlResolver.resolve]), para que el botón de enviar refleje si de verdad hay
   * algo que mandar en vez de parecer que cualquier página sirve.
   *
   * Un enlace de YouTube se detecta aparte, sin llamar a [UrlResolver.resolve]: YouTube no expone
   * un archivo directo sniffeable, así que ese resolver siempre termina en `Failed` para una
   * página suya — dejando el botón deshabilitado pese a que sí hay contenido que mandar (bug real
   * encontrado por Roman en vivo: el navegador encontraba el video pero no detectaba nada que
   * enviar). [isYoutubeUrl] es la misma función que usa [SendScreenViewModel][com.romandev
   * .firetvcast.ui.send.SendScreenViewModel] para decidir lo mismo del otro lado. */
  fun onDwellElapsed(url: String) {
    if (url.isBlank()) return
    detectionJob?.cancel()
    if (isYoutubeUrl(url)) {
      _sendDetection.value = SendDetectionState.Found(ResolveOutcome.Youtube(url))
      return
    }
    _sendDetection.value = SendDetectionState.Checking
    detectionJob = viewModelScope.launch {
      _sendDetection.value = when (val outcome = urlResolver.resolve(url)) {
        is ResolveOutcome.Resolved, is ResolveOutcome.Servers -> SendDetectionState.Found(outcome)
        is ResolveOutcome.Failed -> SendDetectionState.NotFound
        is ResolveOutcome.Youtube -> SendDetectionState.Found(outcome) // urlResolver no construye esto; ver arriba
      }
    }
  }

  private fun resetDetection() {
    detectionJob?.cancel()
    _sendDetection.value = SendDetectionState.Idle
  }

  fun onTitleChanged(tabId: Long, title: String?) {
    if (title.isNullOrBlank()) return
    updateTab(tabId) { it.copy(title = title) }
    persistTabs()
  }

  private fun updateTab(id: Long, transform: (BrowserTab) -> BrowserTab) {
    _tabs.value = _tabs.value.map { if (it.id == id) transform(it) else it }
  }

  fun saveNavigationState(tabId: Long, bundle: Bundle) {
    // Al cerrar la pestaña activa el WebView se suelta después: no revivir su estado.
    if (_tabs.value.any { it.id == tabId }) navigationStates[tabId] = bundle
  }

  fun navigationStateFor(tabId: Long): Bundle? = navigationStates[tabId]

  private fun buildTab(url: String, isIncognito: Boolean): BrowserTab =
    BrowserTab(id = nextTabId++, url = url, isIncognito = isIncognito)

  /** Pestañas incógnitas nunca se pasan a [BrowserTabsStore.saveAll] — no sobreviven a cerrar la
   * app, a propósito. */
  private fun persistTabs() {
    val persistable = _tabs.value.filterNot { it.isIncognito }.map { PersistedTab(it.id, it.url, it.title) }
    tabsStore.saveAll(persistable)
  }

  companion object {
    const val HOME_URL = "https://www.google.com"
  }
}
