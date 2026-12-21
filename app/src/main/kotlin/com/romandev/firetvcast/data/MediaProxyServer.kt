package com.romandev.firetvcast.data

import android.content.Context
import fi.iki.elonen.NanoHTTPD
import java.io.BufferedInputStream
import java.net.HttpURLConnection
import java.net.NetworkInterface
import java.net.URL
import java.net.URLEncoder

/**
 * Muchos sitios de streaming protegen los fragmentos reales del video exigiendo un header
 * `Referer` que coincida con su propia página — sin él responden 403 (visto en vivo contra
 * player.zilla-networks.com). `adb shell am start` no tiene forma de mandarle headers extra al
 * reproductor de la tele, así que en vez de darle la URL del CDN directamente, el teléfono corre
 * este pequeño servidor local: la tele le pide el video A ÉL, y él sí le pone el Referer correcto
 * al pedírselo al CDN real, reenviando la respuesta tal cual. Si el manifiesto es HLS (m3u8),
 * además reescribe cada fragmento para que también pase por aquí.
 */
object MediaProxyServer {
  private const val PORT = 8933
  private var server: ProxyHttpServer? = null

  /** Arma la URL que hay que mandarle a la tele para que el video pase por este proxy. */
  @Synchronized
  fun buildProxyUrl(context: Context, mediaUrl: String, referer: String): String {
    if (server == null) {
      server = ProxyHttpServer(PORT).also { it.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true) }
    }
    // Sin esto, se vio en vivo que MIUI le corta la red a la app en segundo plano a los pocos
    // segundos de dejar de estar en primer plano, y la tele no logra conectarse al proxy.
    MediaProxyService.start(context.applicationContext)
    val ip = localIpAddress()
      ?: error("No se encontró la IP del teléfono en la red Wi-Fi.")
    val encodedUrl = URLEncoder.encode(mediaUrl, "UTF-8")
    val encodedReferer = URLEncoder.encode(referer, "UTF-8")
    return "http://$ip:$PORT/proxy?url=$encodedUrl&referer=$encodedReferer"
  }

  /** Para desde la pantalla de envío cuando el usuario se va — detiene el servicio en primer
   * plano, lo que a su vez llama a [stopHttpServer]. */
  fun stop(context: Context) {
    MediaProxyService.stop(context.applicationContext)
  }

  /** Apaga el servidor NanoHTTPD en sí. Solo lo llama [MediaProxyService] al destruirse. */
  @Synchronized
  internal fun stopHttpServer() {
    server?.stop()
    server = null
  }

  private fun localIpAddress(): String? =
    NetworkInterface.getNetworkInterfaces().asSequence()
      .flatMap { it.inetAddresses.asSequence() }
      .firstOrNull { address -> !address.isLoopbackAddress && address.hostAddress?.contains(':') == false }
      ?.hostAddress

  private class ProxyHttpServer(port: Int) : NanoHTTPD(port) {
    override fun serve(session: IHTTPSession): Response {
      val targetUrl = session.parameters["url"]?.firstOrNull()
        ?: return newFixedLengthResponse(
          Response.Status.BAD_REQUEST, "text/plain", "Falta el parámetro url",
        )
      val referer = session.parameters["referer"]?.firstOrNull().orEmpty()
      return try {
        fetchAndRelay(targetUrl, referer, session)
      } catch (e: Exception) {
        newFixedLengthResponse(
          Response.Status.INTERNAL_ERROR, "text/plain", "No se pudo pedir el video real: ${e.message}",
        )
      }
    }

    private fun fetchAndRelay(targetUrl: String, referer: String, session: IHTTPSession): Response {
      val connection = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = CONNECT_TIMEOUT_MS
        readTimeout = READ_TIMEOUT_MS
        if (referer.isNotEmpty()) setRequestProperty("Referer", referer)
        setRequestProperty("User-Agent", DEFAULT_USER_AGENT)
        session.headers["range"]?.let { setRequestProperty("Range", it) }
      }
      val contentType = connection.contentType ?: "application/octet-stream"
      // Un manifiesto HLS es un texto chiquito, está bien bajarlo entero para reescribirlo. Un
      // video real puede pesar cientos de MB — bajarlo entero a RAM antes de contestarle algo a
      // la tele (lo que hacía antes) la deja esperando tanto que el reproductor se rinde por
      // timeout (visto en vivo contra mp4upload). Por eso aquí solo se espían los primeros bytes
      // y el resto se retransmite tal cual llega, sin guardarlo todo primero.
      val peekable = BufferedInputStream(connection.inputStream, PEEK_BUFFER_SIZE)
      if (looksLikePlaylist(contentType, peekable)) {
        val bytes = peekable.use { it.readBytes() }
        val rewritten = rewritePlaylist(String(bytes, Charsets.UTF_8), targetUrl, referer)
        return newFixedLengthResponse(Response.Status.OK, "application/vnd.apple.mpegurl", rewritten)
      }

      val status = if (connection.responseCode == HttpURLConnection.HTTP_PARTIAL) {
        Response.Status.PARTIAL_CONTENT
      } else {
        Response.Status.OK
      }
      val contentLength = connection.contentLengthLong
      val response = if (contentLength >= 0) {
        newFixedLengthResponse(status, contentType, peekable, contentLength)
      } else {
        newChunkedResponse(status, contentType, peekable)
      }
      connection.getHeaderField("Content-Range")?.let { response.addHeader("Content-Range", it) }
      return response
    }

    private fun looksLikePlaylist(contentType: String, peekable: BufferedInputStream): Boolean {
      if (contentType.contains("mpegurl", ignoreCase = true)) return true
      val header = ByteArray(7)
      peekable.mark(PEEK_BUFFER_SIZE)
      val read = peekable.read(header)
      peekable.reset()
      return read == 7 && String(header, Charsets.US_ASCII) == "#EXTM3U"
    }

    /** Reescribe cada línea de un manifiesto HLS (fragmentos y la inicialización `EXT-X-MAP`)
     * para que apunten de vuelta a este mismo proxy, en vez de al CDN real directamente. */
    private fun rewritePlaylist(text: String, baseUrl: String, referer: String): String =
      text.lineSequence().joinToString("\n") { line ->
        when {
          line.startsWith("#EXT-X-MAP") ->
            MAP_URI_REGEX.replace(line) { match ->
              """URI="${proxyPathFor(resolveAgainst(baseUrl, match.groupValues[1]), referer)}""""
            }
          line.isBlank() || line.startsWith("#") -> line
          else -> proxyPathFor(resolveAgainst(baseUrl, line.trim()), referer)
        }
      }

    private fun resolveAgainst(baseUrl: String, maybeRelative: String): String =
      runCatching { URL(URL(baseUrl), maybeRelative).toString() }.getOrDefault(maybeRelative)

    private fun proxyPathFor(url: String, referer: String): String {
      val encodedUrl = URLEncoder.encode(url, "UTF-8")
      val encodedReferer = URLEncoder.encode(referer, "UTF-8")
      return "/proxy?url=$encodedUrl&referer=$encodedReferer"
    }

    private companion object {
      const val CONNECT_TIMEOUT_MS = 8_000
      const val READ_TIMEOUT_MS = 15_000
      const val PEEK_BUFFER_SIZE = 16
      val MAP_URI_REGEX = Regex("""URI="([^"]+)"""")
      const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }
  }
}
