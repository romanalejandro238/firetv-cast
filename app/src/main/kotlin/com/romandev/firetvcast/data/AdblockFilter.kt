package com.romandev.firetvcast.data

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface AdblockFilter {
  val enabled: StateFlow<Boolean>
  fun setEnabled(value: Boolean)
  fun isBlocked(url: String): Boolean
  fun blockedResponse(): WebResourceResponse
}

/**
 * Bloqueo de anuncios/rastreadores **por dominio**, dentro del WebView propio del navegador — no
 * es una VPN de sistema (tipo AdAway/DNS66, descartada por ser mucho más alcance del que pide
 * este proyecto) ni bloqueo por patrón de URL (tipo EasyList/EasyPrivacy, descartado por ser más
 * trabajo de parseo sin beneficio real aquí). La lista viene **bundleada en la app** (asset
 * `adblock_hosts.txt`, no se descarga en runtime), cargada una sola vez a un [HashSet] para que
 * [isBlocked] sea O(1) por host. **No afecta los anuncios in-stream de YouTube**: Google los sirve
 * desde el mismo dominio que el video real (`googlevideo.com`), diseño deliberado de Google contra
 * este tipo de bloqueo — por eso YouTube se resuelve aparte (handoff a SmartTube).
 */
class DefaultAdblockFilter(context: Context) : AdblockFilter {

  private val appContext = context.applicationContext
  private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  private val blockedDomains: Set<String> by lazy { loadBlockedDomains() }

  private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, true))
  override val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

  override fun setEnabled(value: Boolean) {
    _enabled.value = value
    prefs.edit().putBoolean(KEY_ENABLED, value).apply()
  }

  override fun isBlocked(url: String): Boolean {
    val host = runCatching { Uri.parse(url).host }.getOrNull()?.lowercase() ?: return false
    if (host in blockedDomains) return true
    // También bloquea subdominios de un dominio de la lista (ej. "ads.ejemplo.com" si la lista
    // trae "ejemplo.com"), sin tener que enumerar cada subdominio posible.
    return blockedDomains.any { blocked -> host.endsWith(".$blocked") }
  }

  override fun blockedResponse(): WebResourceResponse =
    WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))

  private fun loadBlockedDomains(): Set<String> =
    appContext.assets.open(ASSET_FILE_NAME).bufferedReader().useLines { lines ->
      lines
        .map(String::trim)
        .filterNot { it.isEmpty() || it.startsWith("#") }
        .toHashSet()
    }

  private companion object {
    const val PREFS_NAME = "firetv_cast_adblock"
    const val KEY_ENABLED = "enabled"
    const val ASSET_FILE_NAME = "adblock_hosts.txt"
  }
}
