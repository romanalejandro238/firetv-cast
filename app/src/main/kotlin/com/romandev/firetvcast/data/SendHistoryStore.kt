package com.romandev.firetvcast.data

import android.content.Context

data class SentItem(val url: String, val title: String?, val sentAtMillis: Long)

interface SendHistoryStore {
  fun getAll(): List<SentItem>
  fun add(url: String, title: String?)

  /** Borra solo los elementos cuya URL está en [urls] — borrado uno por uno o de varios a la vez,
   * sin tener que pasar por [clear]. */
  fun remove(urls: Set<String>)

  /** Atajo para "borrar todo" — sigue existiendo porque es más directo que seleccionar todos y
   * borrar, no porque sea la única forma de borrar. */
  fun clear()
}

/** Historial de enlaces enviados a la tele, el más reciente primero. Persistido en texto plano
 * delimitado (igual que [ServerOption] en [UrlResolver]) para no depender de una librería de
 * serialización solo para esto. */
class DefaultSendHistoryStore(context: Context) : SendHistoryStore {

  private val prefs = context.getSharedPreferences("firetv_cast_history", Context.MODE_PRIVATE)

  override fun getAll(): List<SentItem> =
    prefs.getString(KEY_ITEMS, null)
      ?.split(ITEM_SEPARATOR)
      ?.mapNotNull(::parseItem)
      ?: emptyList()

  override fun add(url: String, title: String?) {
    val newItem = SentItem(url, title, System.currentTimeMillis())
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

  private fun persist(items: List<SentItem>) {
    prefs.edit().putString(KEY_ITEMS, items.joinToString(ITEM_SEPARATOR, transform = ::serializeItem)).apply()
  }

  private fun serializeItem(item: SentItem): String =
    "${item.sentAtMillis}$FIELD_SEPARATOR${item.title.orEmpty()}$FIELD_SEPARATOR${item.url}"

  private fun parseItem(raw: String): SentItem? {
    val parts = raw.split(FIELD_SEPARATOR, limit = 3)
    if (parts.size != 3) return null
    val millis = parts[0].toLongOrNull() ?: return null
    return SentItem(url = parts[2], title = parts[1].ifEmpty { null }, sentAtMillis = millis)
  }

  private companion object {
    const val KEY_ITEMS = "items"
    const val ITEM_SEPARATOR = "\u0001"
    const val FIELD_SEPARATOR = "\u0002"
    const val MAX_ITEMS = 20
  }
}
