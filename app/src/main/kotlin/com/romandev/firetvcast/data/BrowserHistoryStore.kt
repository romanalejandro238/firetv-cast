package com.romandev.firetvcast.data

import android.content.Context

data class VisitedPage(val url: String, val title: String?, val visitedAtMillis: Long)

interface BrowserHistoryStore {
  fun getAll(): List<VisitedPage>
  fun add(url: String, title: String?)
  fun remove(urls: Set<String>)
  fun clear()
}

/**
 * Historial de páginas visitadas en el navegador integrado, el más reciente primero. Mismo patrón
 * de texto plano delimitado en [android.content.SharedPreferences] que [SendHistoryStore] — son
 * conceptos distintos (páginas vistas en el navegador vs. videos enviados a la tele), así que no
 * comparten tabla aunque se parezcan en forma.
 */
class DefaultBrowserHistoryStore(context: Context) : BrowserHistoryStore {

  private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  override fun getAll(): List<VisitedPage> =
    prefs.getString(KEY_ITEMS, null)
      ?.split(ITEM_SEPARATOR)
      ?.mapNotNull(::parseItem)
      ?: emptyList()

  override fun add(url: String, title: String?) {
    val newItem = VisitedPage(url, title, System.currentTimeMillis())
    val updated = (listOf(newItem) + getAll())
      .distinctBy { it.url }
      .take(MAX_ITEMS)
    persist(updated)
  }

  override fun remove(urls: Set<String>) {
    persist(getAll().filterNot { it.url in urls })
  }

  override fun clear() {
    prefs.edit().remove(KEY_ITEMS).apply()
  }

  private fun persist(items: List<VisitedPage>) {
    prefs.edit().putString(KEY_ITEMS, items.joinToString(ITEM_SEPARATOR, transform = ::serializeItem)).apply()
  }

  private fun serializeItem(item: VisitedPage): String =
    "${item.visitedAtMillis}$FIELD_SEPARATOR${item.title.orEmpty()}$FIELD_SEPARATOR${item.url}"

  private fun parseItem(raw: String): VisitedPage? {
    val parts = raw.split(FIELD_SEPARATOR, limit = 3)
    if (parts.size != 3) return null
    val millis = parts[0].toLongOrNull() ?: return null
    return VisitedPage(url = parts[2], title = parts[1].ifEmpty { null }, visitedAtMillis = millis)
  }

  private companion object {
    const val PREFS_NAME = "firetv_cast_browser_history"
    const val KEY_ITEMS = "items"
    const val ITEM_SEPARATOR = "\u0001"
    const val FIELD_SEPARATOR = "\u0002"
    const val MAX_ITEMS = 200
  }
}
