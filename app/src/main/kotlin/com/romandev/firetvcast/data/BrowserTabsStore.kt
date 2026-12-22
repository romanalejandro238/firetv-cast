package com.romandev.firetvcast.data

import android.content.Context

data class PersistedTab(val id: Long, val url: String, val title: String?)

interface BrowserTabsStore {
  fun getAll(): List<PersistedTab>
  fun saveAll(tabs: List<PersistedTab>)
}

/**
 * Metadata de las pestañas **no incógnitas** (id, url, título) para que la lista de pestañas
 * sobreviva a reiniciar la app — a propósito no guarda el `Bundle` de navegación de cada pestaña
 * (ver `BrowserScreenViewModel`): ese vive solo en memoria y no sobrevive a la muerte del proceso
 * de todas formas, así que al reabrir la app una pestaña vieja recarga desde su URL en vez de
 * recuperar el render exacto — mismo comportamiento que describe Roman de Chrome ("no es
 * recuperar su estado tal cual, te la carga de nuevo"). Las pestañas incógnitas nunca se pasan a
 * [saveAll] — se pierden al cerrar la app, a propósito.
 */
class DefaultBrowserTabsStore(context: Context) : BrowserTabsStore {

  private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  override fun getAll(): List<PersistedTab> =
    prefs.getString(KEY_TABS, null)
      ?.split(ITEM_SEPARATOR)
      ?.mapNotNull(::parseTab)
      ?: emptyList()

  override fun saveAll(tabs: List<PersistedTab>) {
    prefs.edit().putString(KEY_TABS, tabs.joinToString(ITEM_SEPARATOR, transform = ::serializeTab)).apply()
  }

  private fun serializeTab(tab: PersistedTab): String =
    "${tab.id}$FIELD_SEPARATOR${tab.title.orEmpty()}$FIELD_SEPARATOR${tab.url}"

  private fun parseTab(raw: String): PersistedTab? {
    val parts = raw.split(FIELD_SEPARATOR, limit = 3)
    if (parts.size != 3) return null
    val id = parts[0].toLongOrNull() ?: return null
    return PersistedTab(id = id, title = parts[1].ifEmpty { null }, url = parts[2])
  }

  private companion object {
    const val PREFS_NAME = "firetv_cast_browser_tabs"
    const val KEY_TABS = "tabs"
    const val ITEM_SEPARATOR = "\u0001"
    const val FIELD_SEPARATOR = "\u0002"
  }
}
