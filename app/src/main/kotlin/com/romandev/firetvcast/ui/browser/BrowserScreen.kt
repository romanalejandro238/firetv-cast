package com.romandev.firetvcast.ui.browser

import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.romandev.firetvcast.data.DefaultAdblockFilter
import com.romandev.firetvcast.data.DefaultBrowserHistoryStore
import com.romandev.firetvcast.data.DefaultBrowserTabsStore
import com.romandev.firetvcast.data.WebViewUrlResolver
import com.romandev.firetvcast.ui.theme.FireTVCastTheme
import kotlinx.coroutines.delay

@Composable
fun BrowserScreen(
  openUrl: String?,
  onBack: () -> Unit,
  onSendToTv: (String) -> Unit,
  onOpenHistory: () -> Unit,
  modifier: Modifier = Modifier,
  viewModel: BrowserScreenViewModel = run {
    val context = LocalContext.current.applicationContext
    viewModel {
      BrowserScreenViewModel(
        DefaultBrowserHistoryStore(context),
        DefaultBrowserTabsStore(context),
        DefaultAdblockFilter(context),
        WebViewUrlResolver(context),
      )
    }
  },
) {
  val tabs by viewModel.tabs.collectAsStateWithLifecycle()
  val activeTabId by viewModel.activeTabId.collectAsStateWithLifecycle()
  val adblockEnabled by viewModel.adblockEnabled.collectAsStateWithLifecycle()
  val sendDetection by viewModel.sendDetection.collectAsStateWithLifecycle()

  // rememberSaveable: al volver de "Enviar" la pantalla se recompone y no debe abrir otra copia.
  var openUrlConsumed by rememberSaveable(openUrl) { mutableStateOf(false) }
  LaunchedEffect(openUrl) {
    if (!openUrlConsumed && !openUrl.isNullOrBlank()) {
      openUrlConsumed = true
      viewModel.openInNewTab(openUrl)
    }
  }

  val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: return

  BrowserScreen(
    tabs = tabs,
    activeTab = activeTab,
    adblockEnabled = adblockEnabled,
    sendDetection = sendDetection,
    onBack = onBack,
    onSendToTv = { onSendToTv(activeTab.url) },
    onOpenHistory = onOpenHistory,
    onNewTab = viewModel::newTab,
    onNewIncognitoTab = { viewModel.newTab(isIncognito = true) },
    onSwitchTab = viewModel::switchTab,
    onCloseTab = viewModel::closeTab,
    onToggleAdblock = viewModel::toggleAdblock,
    onPageVisited = viewModel::onPageVisited,
    onTabUrlChanged = viewModel::onUrlChanged,
    onTitleChanged = viewModel::onTitleChanged,
    onDwellElapsed = viewModel::onDwellElapsed,
    interceptRequest = viewModel::interceptRequest,
    saveNavigationState = viewModel::saveNavigationState,
    navigationStateFor = viewModel::navigationStateFor,
    modifier = modifier,
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrowserScreen(
  tabs: List<BrowserTab>,
  activeTab: BrowserTab,
  adblockEnabled: Boolean = true,
  sendDetection: SendDetectionState = SendDetectionState.Idle,
  onBack: () -> Unit = {},
  onSendToTv: () -> Unit = {},
  onOpenHistory: () -> Unit = {},
  onNewTab: () -> Unit = {},
  onNewIncognitoTab: () -> Unit = {},
  onSwitchTab: (Long) -> Unit = {},
  onCloseTab: (Long) -> Unit = {},
  onToggleAdblock: () -> Unit = {},
  onPageVisited: (Long, String, String?) -> Unit = { _, _, _ -> },
  onTabUrlChanged: (Long, String) -> Unit = { _, _ -> },
  onTitleChanged: (Long, String?) -> Unit = { _, _ -> },
  onDwellElapsed: (String) -> Unit = {},
  interceptRequest: (String) -> WebResourceResponse? = { null },
  saveNavigationState: (Long, Bundle) -> Unit = { _, _ -> },
  navigationStateFor: (Long) -> Bundle? = { null },
  modifier: Modifier = Modifier,
) {
  var addressText by remember(activeTab.id) { mutableStateOf(activeTab.url) }
  var loadProgress by remember { mutableIntStateOf(100) }
  var canGoBack by remember(activeTab.id) { mutableStateOf(false) }
  var canGoForward by remember(activeTab.id) { mutableStateOf(false) }
  var showMenu by remember { mutableStateOf(false) }
  val webViewRef = remember { mutableStateOf<WebView?>(null) }
  val focusManager = LocalFocusManager.current

  // El gesto/botón de volver del sistema debe navegar dentro del historial de la página primero
  // (como cualquier navegador) y solo salir de esta pantalla cuando ya no hay a dónde retroceder
  // dentro del WebView — sin esto, Android lo trataba como "salir de la vista" siempre.
  BackHandler(enabled = canGoBack) { webViewRef.value?.goBack() }

  // Espera a que el usuario se quede unos segundos en la misma página (sin cambiar de pestaña ni
  // de URL) antes de volver a correr la detección — evita relanzarla en cada letra tecleada o en
  // cada redirección intermedia de la carga.
  LaunchedEffect(activeTab.id, activeTab.url) {
    delay(DWELL_BEFORE_DETECTION_MS)
    onDwellElapsed(activeTab.url)
  }

  val incognitoColor = MaterialTheme.colorScheme.tertiaryContainer
  val incognitoContentColor = MaterialTheme.colorScheme.onTertiaryContainer
  val normalColor = MaterialTheme.colorScheme.primaryContainer
  val normalContentColor = MaterialTheme.colorScheme.onPrimaryContainer
  val barColor = if (activeTab.isIncognito) incognitoColor else normalColor
  val barContentColor = if (activeTab.isIncognito) incognitoContentColor else normalContentColor

  Scaffold(
    modifier = modifier,
    topBar = {
      CenterAlignedTopAppBar(
        title = {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (activeTab.isIncognito) {
              Icon(
                Icons.Filled.VisibilityOff,
                contentDescription = "Pestaña de incógnito",
                modifier = Modifier.size(18.dp),
              )
            }
            Text(if (activeTab.isIncognito) "Navegador (incógnito)" else "Navegador")
          }
        },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
          }
        },
        actions = {
          IconButton(onClick = onOpenHistory) {
            Icon(Icons.Filled.History, contentDescription = "Historial de navegación")
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = barColor,
          titleContentColor = barContentColor,
          navigationIconContentColor = barContentColor,
          actionIconContentColor = barContentColor,
        ),
      )
    },
  ) { innerPadding ->
    Column(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
      if (tabs.size > 1) {
        TabStrip(tabs = tabs, activeTabId = activeTab.id, onSwitchTab = onSwitchTab, onCloseTab = onCloseTab)
      }

      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        OutlinedTextField(
          value = addressText,
          onValueChange = { addressText = it },
          modifier = Modifier.weight(1f),
          singleLine = true,
          keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, keyboardType = KeyboardType.Uri),
          keyboardActions = KeyboardActions(onGo = {
            focusManager.clearFocus()
            webViewRef.value?.loadUrl(normalizeAddress(addressText))
          }),
        )
        SendToTvButton(sendDetection = sendDetection, onClick = onSendToTv)
        Box {
          IconButton(onClick = { showMenu = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = "Más opciones")
          }
          DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
            DropdownMenuItem(
              text = { Text("Atrás") },
              leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) },
              enabled = canGoBack,
              onClick = { showMenu = false; webViewRef.value?.goBack() },
            )
            DropdownMenuItem(
              text = { Text("Adelante") },
              leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null) },
              enabled = canGoForward,
              onClick = { showMenu = false; webViewRef.value?.goForward() },
            )
            DropdownMenuItem(
              text = { Text("Recargar") },
              leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
              onClick = { showMenu = false; webViewRef.value?.reload() },
            )
            HorizontalDivider()
            DropdownMenuItem(
              text = { Text("Nueva pestaña") },
              leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null) },
              onClick = { showMenu = false; onNewTab() },
            )
            DropdownMenuItem(
              text = { Text("Nueva pestaña de incógnito") },
              leadingIcon = { Icon(Icons.Filled.VisibilityOff, contentDescription = null) },
              onClick = { showMenu = false; onNewIncognitoTab() },
            )
            DropdownMenuItem(
              text = { Text(if (adblockEnabled) "Adblock: activado" else "Adblock: desactivado") },
              leadingIcon = { Icon(Icons.Filled.Block, contentDescription = null) },
              onClick = { showMenu = false; onToggleAdblock() },
            )
          }
        }
      }

      if (loadProgress in 1..99) {
        LinearProgressIndicator(
          progress = { loadProgress / 100f },
          modifier = Modifier.fillMaxWidth(),
        )
      }

      BrowserWebView(
        tab = activeTab,
        interceptRequest = interceptRequest,
        onPageVisited = onPageVisited,
        onTabUrlChanged = onTabUrlChanged,
        onTitleChanged = onTitleChanged,
        onProgressChanged = { loadProgress = it },
        onNavStateChanged = { back, forward -> canGoBack = back; canGoForward = forward },
        onUrlChanged = { addressText = it },
        saveNavigationState = saveNavigationState,
        navigationStateFor = navigationStateFor,
        webViewRef = webViewRef,
        modifier = Modifier.weight(1f).fillMaxWidth(),
      )
    }
  }
}

@Composable
private fun TabStrip(
  tabs: List<BrowserTab>,
  activeTabId: Long,
  onSwitchTab: (Long) -> Unit,
  onCloseTab: (Long) -> Unit,
) {
  LazyRow(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    items(tabs, key = { it.id }) { tab ->
      val isActive = tab.id == activeTabId
      Card(
        onClick = { onSwitchTab(tab.id) },
        colors = CardDefaults.cardColors(
          containerColor = if (isActive) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        ),
      ) {
        Row(
          modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          if (tab.isIncognito) {
            Icon(Icons.Filled.VisibilityOff, contentDescription = null, modifier = Modifier.size(14.dp))
          }
          Text(
            text = (tab.title ?: tab.url).take(MAX_TAB_LABEL_CHARS),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
          )
          IconButton(onClick = { onCloseTab(tab.id) }, modifier = Modifier.size(20.dp)) {
            Icon(Icons.Filled.Close, contentDescription = "Cerrar pestaña", modifier = Modifier.size(14.dp))
          }
        }
      }
    }
  }
}

/**
 * Botón de "Enviar esto a la tele" que refleja [sendDetection] en vez de parecer que cualquier
 * página se puede mandar: deshabilitado y atenuado mientras no se ha encontrado nada o se
 * confirmó que no hay nada que mandar, un spinner mientras se está revisando, y solo se habilita
 * (con el ícono resaltado) cuando [UrlResolver][com.romandev.firetvcast.data.UrlResolver] — el
 * mismo que ya usa `SendScreen` — encontró contenido de verdad.
 */
@Composable
private fun SendToTvButton(sendDetection: SendDetectionState, onClick: () -> Unit) {
  when (sendDetection) {
    is SendDetectionState.Checking ->
      IconButton(onClick = {}, enabled = false) {
        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
      }
    is SendDetectionState.Found ->
      // Más vistoso que solo el ícono resaltado: una etiqueta encima y un fondo de color propio,
      // para que sea obvio de un vistazo que SÍ hay algo listo para enviar — pedido por Roman tras
      // probar en vivo que el ícono solo no se notaba lo suficiente.
      Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
          "¡Encontrado!",
          style = MaterialTheme.typography.labelSmall,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.primary,
        )
        IconButton(
          onClick = onClick,
          modifier = Modifier.background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
        ) {
          Icon(
            Icons.AutoMirrored.Filled.Send,
            contentDescription = "Enviar esto a la tele — se encontró contenido",
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
          )
        }
      }
    SendDetectionState.Idle, SendDetectionState.NotFound ->
      IconButton(onClick = {}, enabled = false) {
        Icon(
          Icons.AutoMirrored.Filled.Send,
          contentDescription = "No se detectó contenido para enviar en esta página",
          tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
        )
      }
  }
}

/**
 * Un único `WebView` reciclado para todas las pestañas (decisión de arquitectura acordada con
 * Roman: más liviano en RAM que una instancia por pestaña). Al cambiar de pestaña activa
 * ([tab] cambia de id), guarda el `Bundle` de navegación de la que se deja
 * (`WebView.saveState()`) y restaura el de la nueva si existe, o hace `loadUrl` fresco si no
 * (pestaña nueva, o reabierta tras reiniciar la app — ningún `Bundle` sobrevive a la muerte del
 * proceso, a propósito).
 */
@Composable
private fun BrowserWebView(
  tab: BrowserTab,
  interceptRequest: (String) -> WebResourceResponse?,
  onPageVisited: (Long, String, String?) -> Unit,
  onTabUrlChanged: (Long, String) -> Unit,
  onTitleChanged: (Long, String?) -> Unit,
  onProgressChanged: (Int) -> Unit,
  onNavStateChanged: (Boolean, Boolean) -> Unit,
  onUrlChanged: (String) -> Unit,
  saveNavigationState: (Long, Bundle) -> Unit,
  navigationStateFor: (Long) -> Bundle?,
  webViewRef: androidx.compose.runtime.MutableState<WebView?>,
  modifier: Modifier = Modifier,
) {
  // Un WebView por pestaña *activa* (sigue habiendo uno solo vivo): al cambiar de id, `key`
  // suelta el anterior y crea otro. Reutilizar la misma instancia dejaba que los avisos tardíos de
  // la página saliente se apuntaran a la pestaña entrante y le sobrescribieran la URL.
  key(tab.id) {
    AndroidView(
      modifier = modifier,
      factory = { context ->
        val isDebuggable =
          (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (isDebuggable) {
          // Permite inspeccionar el WebView en vivo desde chrome://inspect en una PC conectada por
          // USB (con depuración USB del teléfono activada) — única forma práctica de ver el DOM/CSS
          // real que carga un sitio como YouTube en vez de adivinar a partir de capturas de
          // pantalla. Chequeo directo de FLAG_DEBUGGABLE (no BuildConfig.DEBUG): el módulo tiene
          // buildConfig = false, y no vale la pena activarlo solo para esto.
          WebView.setWebContentsDebuggingEnabled(true)
        }
        WebView(context).apply {
          settings.javaScriptEnabled = true
          settings.domStorageEnabled = true
          // Sin esto, muchos sitios se renderizan como si fuera escritorio (viewport ancho fijo) y
          // no se ajustan a la pantalla del teléfono.
          settings.useWideViewPort = true
          settings.loadWithOverviewMode = true
          settings.setSupportZoom(true)
          settings.builtInZoomControls = true
          settings.displayZoomControls = false
          settings.mediaPlaybackRequiresUserGesture = false
          settings.userAgentString = BROWSER_USER_AGENT
          // Sin esto, WebView hereda el tamaño de letra del sistema (en MIUI suele venir más
          // grande que el default de Android) y lo aplica *encima* del tamaño que la página ya
          // calculó para su propio layout responsive — el texto queda más grande de lo que el
          // diseño de la página esperaba y se corta/encima dentro de contenedores de ancho fijo
          // (visto en vivo: títulos truncados a 1-2 letras en resultados de búsqueda de YouTube).
          settings.textZoom = 100
          webViewRef.value = this
          webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
              onProgressChanged(newProgress)
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
              onTitleChanged(tab.id, title)
            }
          }
          webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
              view: WebView,
              request: WebResourceRequest,
            ): WebResourceResponse? = interceptRequest(request.url.toString())

            override fun onPageFinished(view: WebView, url: String?) {
              val finalUrl = url ?: view.url.orEmpty()
              onNavStateChanged(view.canGoBack(), view.canGoForward())
              onUrlChanged(finalUrl)
              // Antes solo doUpdateVisitedHistory actualizaba esto — si una navegación normal (un
              // link cualquiera) no disparaba ese callback por algún motivo, la URL mostrada en la
              // barra de direcciones (onUrlChanged, arriba) podía quedar desincronizada de la URL
              // que el resto de la pantalla (detección de video, "enviar esto a la tele") usa
              // internamente — visto en vivo: la barra se quedó en una búsqueda de Google mientras
              // la detección ya operaba sobre la página de destino real.
              onTabUrlChanged(tab.id, finalUrl)
              onPageVisited(tab.id, finalUrl, view.title)
            }

            // Se dispara también cuando el sitio cambia su propia URL sin recargar la página
            // (history.pushState/replaceState) — el caso de YouTube al moverse de la portada a un
            // video: sin esto, la barra de direcciones y "Enviar esto a la tele" se quedaban con la
            // URL de la primera carga completa.
            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
              val finalUrl = url ?: view.url ?: return
              if (finalUrl.isBlank()) return
              onNavStateChanged(view.canGoBack(), view.canGoForward())
              onUrlChanged(finalUrl)
              onTabUrlChanged(tab.id, finalUrl)
            }
          }
          val savedState = navigationStateFor(tab.id)
          if (savedState == null || restoreState(savedState) == null) loadUrl(tab.url)
        }
      },
      onRelease = { webView ->
        saveNavigationState(tab.id, Bundle().also { webView.saveState(it) })
        // Sin clientes, una carga pendiente ya no puede avisar nada de esta pestaña.
        webView.webViewClient = WebViewClient()
        webView.webChromeClient = null
        webView.stopLoading()
        webView.destroy()
      },
    )
  }
}

private fun normalizeAddress(input: String): String {
  val trimmed = input.trim()
  val looksLikeUrl = trimmed.contains('.') && !trimmed.contains(' ')
  return when {
    trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true) -> trimmed
    looksLikeUrl -> "https://$trimmed"
    else -> "https://www.google.com/search?q=${android.net.Uri.encode(trimmed)}"
  }
}

private const val MAX_TAB_LABEL_CHARS = 16
private const val DWELL_BEFORE_DETECTION_MS = 2_500L

// Mismo user-agent de Chrome móvil que ya usa `WebViewUrlResolver` para sus peticiones de sondeo
// (probado en vivo contra sitios reales) — el user-agent por defecto de Android WebView incluye
// la marca "; wv" que varios servicios de Google detectan para servir una UI reducida (ej. el
// buscador de YouTube sin autocompletado).
private const val BROWSER_USER_AGENT =
  "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

@Preview(showBackground = true, showSystemUi = true)
@Composable
fun BrowserScreenPreview() {
  val tab = BrowserTab(id = 0L, url = "https://example.com", title = "Ejemplo")
  FireTVCastTheme { BrowserScreen(tabs = listOf(tab), activeTab = tab) }
}
