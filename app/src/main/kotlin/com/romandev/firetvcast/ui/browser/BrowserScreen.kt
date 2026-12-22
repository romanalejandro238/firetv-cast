package com.romandev.firetvcast.ui.browser

import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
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
import com.romandev.firetvcast.ui.theme.FireTVCastTheme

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
      )
    }
  },
) {
  val tabs by viewModel.tabs.collectAsStateWithLifecycle()
  val activeTabId by viewModel.activeTabId.collectAsStateWithLifecycle()
  val adblockEnabled by viewModel.adblockEnabled.collectAsStateWithLifecycle()

  LaunchedEffect(openUrl) {
    if (!openUrl.isNullOrBlank()) viewModel.openInNewTab(openUrl)
  }

  val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: return

  BrowserScreen(
    tabs = tabs,
    activeTab = activeTab,
    adblockEnabled = adblockEnabled,
    onBack = onBack,
    onSendToTv = { onSendToTv(activeTab.url) },
    onOpenHistory = onOpenHistory,
    onNewTab = viewModel::newTab,
    onNewIncognitoTab = { viewModel.newTab(isIncognito = true) },
    onSwitchTab = viewModel::switchTab,
    onCloseTab = viewModel::closeTab,
    onToggleAdblock = viewModel::toggleAdblock,
    onPageVisited = viewModel::onPageVisited,
    onTitleChanged = viewModel::onTitleChanged,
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
  onBack: () -> Unit = {},
  onSendToTv: () -> Unit = {},
  onOpenHistory: () -> Unit = {},
  onNewTab: () -> Unit = {},
  onNewIncognitoTab: () -> Unit = {},
  onSwitchTab: (Long) -> Unit = {},
  onCloseTab: (Long) -> Unit = {},
  onToggleAdblock: () -> Unit = {},
  onPageVisited: (Long, String, String?) -> Unit = { _, _, _ -> },
  onTitleChanged: (Long, String?) -> Unit = { _, _ -> },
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
          Box {
            IconButton(onClick = { showMenu = true }) {
              Icon(Icons.Filled.MoreVert, contentDescription = "Más opciones")
            }
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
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
        IconButton(enabled = canGoBack, onClick = { webViewRef.value?.goBack() }) {
          Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Atrás")
        }
        IconButton(enabled = canGoForward, onClick = { webViewRef.value?.goForward() }) {
          Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Adelante")
        }
        IconButton(onClick = { webViewRef.value?.reload() }) {
          Icon(Icons.Filled.Refresh, contentDescription = "Recargar")
        }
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
        IconButton(onClick = onSendToTv, enabled = activeTab.url.isNotBlank()) {
          Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Enviar esto a la tele")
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
  onTitleChanged: (Long, String?) -> Unit,
  onProgressChanged: (Int) -> Unit,
  onNavStateChanged: (Boolean, Boolean) -> Unit,
  onUrlChanged: (String) -> Unit,
  saveNavigationState: (Long, Bundle) -> Unit,
  navigationStateFor: (Long) -> Bundle?,
  webViewRef: androidx.compose.runtime.MutableState<WebView?>,
  modifier: Modifier = Modifier,
) {
  // El id de la pestaña que el WebView reciclado tiene cargada ahora mismo — lo lee/escribe
  // `update` (no la composición normal) para decidir si hay que cambiar de pestaña.
  val loadedTabId = remember { mutableStateOf<Long?>(null) }

  AndroidView(
    modifier = modifier,
    factory = { context ->
      WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        webViewRef.value = this
        webChromeClient = object : WebChromeClient() {
          override fun onProgressChanged(view: WebView, newProgress: Int) {
            onProgressChanged(newProgress)
          }

          override fun onReceivedTitle(view: WebView, title: String?) {
            loadedTabId.value?.let { onTitleChanged(it, title) }
          }
        }
        webViewClient = object : WebViewClient() {
          override fun shouldInterceptRequest(
            view: WebView,
            request: WebResourceRequest,
          ): WebResourceResponse? = interceptRequest(request.url.toString())

          override fun onPageFinished(view: WebView, url: String?) {
            val id = loadedTabId.value ?: return
            val finalUrl = url ?: view.url.orEmpty()
            onNavStateChanged(view.canGoBack(), view.canGoForward())
            onUrlChanged(finalUrl)
            onPageVisited(id, finalUrl, view.title)
          }
        }
      }
    },
    update = { webView ->
      if (loadedTabId.value != tab.id) {
        loadedTabId.value?.let { previousId ->
          val bundle = Bundle()
          webView.saveState(bundle)
          saveNavigationState(previousId, bundle)
        }
        loadedTabId.value = tab.id
        val savedState = navigationStateFor(tab.id)
        if (savedState != null) {
          webView.restoreState(savedState)
        } else {
          webView.loadUrl(tab.url)
        }
      }
    },
  )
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

@Preview(showBackground = true, showSystemUi = true)
@Composable
fun BrowserScreenPreview() {
  val tab = BrowserTab(id = 0L, url = "https://example.com", title = "Ejemplo")
  FireTVCastTheme { BrowserScreen(tabs = listOf(tab), activeTab = tab) }
}
