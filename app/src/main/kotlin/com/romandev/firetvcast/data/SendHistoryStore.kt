package com.romandev.firetvcast.data

import android.content.Context

data class SentItem(val url: String, val sentAtMillis: Long)

interface SendHistoryStore {
  fun getAll(): List<SentItem>
  fun add(url: String)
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

  override fun add(url: String) {
    val newItem = SentItem(url, System.currentTimeMillis())
    val updated = (listOf(newItem) + getAll())
      .distinctBy { it.url }
      .take(MAX_ITEMS)
    prefs.edit()
      .putString(KEY_ITEMS, updated.joinToString(ITEM_SEPARATOR) { "${it.sentAtMillis}$FIELD_SEPARATOR${it.url}" })
      .apply()
  }

  override fun clear() {
    prefs.edit().remove(KEY_ITEMS).apply()
  }

  private fun parseItem(raw: String): SentItem? {
    val parts = raw.split(FIELD_SEPARATOR, limit = 2)
    if (parts.size != 2) return null
    val millis = parts[0].toLongOrNull() ?: return null
    return SentItem(url = parts[1], sentAtMillis = millis)
  }

  private companion object {
    const val KEY_ITEMS = "items"
    const val ITEM_SEPARATOR = "\u0001"
    const val FIELD_SEPARATOR = "\u0002"
    const val MAX_ITEMS = 20
  }
}
