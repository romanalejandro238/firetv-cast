package com.romandev.firetvcast.data

import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

interface PageTitleResolver {
  /**
   * Intenta encontrar un título legible para [url]: el de la página si es HTML, o un fallback
   * (nombre de archivo o dominio) si [url] ya es un archivo directo, el fetch falla o da timeout
   * — nunca deja el título vacío silenciosamente.
   */
  suspend fun resolve(url: String): String?
}

/**
 * Mismo patrón ligero que ya usa el proyecto para la duración de YouTube: pide solo los primeros
 * bytes de la página por HTTP y extrae `<title>` con una regex simple — alcanza para un texto
 * legible en el historial, no hace falta un parser HTML completo.
 */
class HtmlPageTitleResolver : PageTitleResolver {

  override suspend fun resolve(url: String): String? {
    val fetched = withTimeoutOrNull(FETCH_TIMEOUT_MS) { withContext(Dispatchers.IO) { fetchTitle(url) } }
    return fetched ?: fallbackTitle(url)
  }

  private fun fetchTitle(url: String): String? {
    var connection: HttpURLConnection? = null
    return try {
      connection = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = FETCH_TIMEOUT_MS.toInt()
        readTimeout = FETCH_TIMEOUT_MS.toInt()
        setRequestProperty("User-Agent", DEFAULT_USER_AGENT)
      }
      val html = connection.inputStream.bufferedReader().use { it.readTextUpTo(MAX_HTML_CHARS) }
      TITLE_REGEX.find(html)
        ?.groupValues
        ?.get(1)
        ?.let(::decodeHtmlEntities)
        ?.trim()
        ?.takeIf(String::isNotEmpty)
    } catch (_: Exception) {
      null
    } finally {
      connection?.disconnect()
    }
  }

  private fun fallbackTitle(url: String): String? {
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    val fileName = uri.path?.trim('/')?.substringAfterLast('/')?.takeIf(String::isNotEmpty)
    return fileName ?: uri.host
  }

  private fun decodeHtmlEntities(text: String): String =
    text
      .replace("&amp;", "&")
      .replace("&lt;", "<")
      .replace("&gt;", ">")
      .replace("&quot;", "\"")
      .replace("&#39;", "'")

  private fun BufferedReader.readTextUpTo(maxChars: Int): String {
    val buffer = CharArray(maxChars)
    val read = read(buffer, 0, maxChars)
    return if (read <= 0) "" else String(buffer, 0, read)
  }

  private companion object {
    const val FETCH_TIMEOUT_MS = 4_000L
    const val MAX_HTML_CHARS = 8_000
    val TITLE_REGEX = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    // El WebView no está disponible para esta pasada — un user-agent de navegador móvil normal,
    // igual al que ya se manda en el resto del proyecto (ver UrlResolver.kt).
    const val DEFAULT_USER_AGENT =
      "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
  }
}
