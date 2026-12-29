package com.romandev.firetvcast.data

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** Un servidor/mirror de video encontrado en una página (ej. sitios de streaming con varios). */
data class ServerOption(val label: String, val url: String)

sealed interface ResolveOutcome {
  /** [referer] es la página desde la que se encontró [mediaUrl]; no nulo si hace falta mandar el
   * video por el proxy local (ver [MediaProxyServer]) para que el CDN lo acepte. */
  data class Resolved(val mediaUrl: String, val referer: String? = null) : ResolveOutcome
  data class Servers(val servers: List<ServerOption>) : ResolveOutcome
  /** La página es un enlace de YouTube ([url], la del video): nunca se corre [UrlResolver] sobre
   * ella (no expone un archivo directo sniffeable, y aunque lo hiciera, el envío real va por
   * [com.romandev.firetvcast.data.AdbClient.launchYoutubeVideo], no por esta clase) — solo marca
   * que sí hay algo que mandar, para quien solo necesita saber eso (ej. el botón de enviar del
   * navegador) sin reimplementar la detección de host ([isYoutubeUrl]) por su cuenta. */
  data class Youtube(val url: String) : ResolveOutcome
  data class Failed(val error: Throwable) : ResolveOutcome
}

interface UrlResolver {
  /**
   * Si [pageUrl] ya es un enlace directo a un archivo de video, lo devuelve resuelto. Si es una
   * página, la carga en un WebView oculto: si pide un archivo directo, resuelto; si en vez de eso
   * tiene una lista de servidores/mirrors (típico de sitios de streaming — el reproductor real
   * está escondido hasta que el usuario elige uno), devuelve la lista para que el usuario (o quien
   * llame esta función) decida cuál probar.
   */
  suspend fun resolve(pageUrl: String): ResolveOutcome

  /** Prueba un servidor/mirror específico de la lista. */
  suspend fun resolveServer(serverUrl: String): ResolveOutcome
}

class WebViewUrlResolver(private val context: Context) : UrlResolver {

  override suspend fun resolve(pageUrl: String): ResolveOutcome {
    if (isDirectMediaUrl(pageUrl)) return ResolveOutcome.Resolved(pageUrl)
    return try {
      when (val probe = withContext(Dispatchers.Main) { probePage(pageUrl) }) {
        is PageProbeResult.DirectMedia -> buildResolved(probe.url, pageUrl)
        is PageProbeResult.Servers -> ResolveOutcome.Servers(probe.servers)
        null -> ResolveOutcome.Failed(TimeoutException("Timed out waiting for $PAGE_PROBE_TIMEOUT_MS ms"))
      }
    } catch (e: Exception) {
      ResolveOutcome.Failed(e)
    }
  }

  override suspend fun resolveServer(serverUrl: String): ResolveOutcome =
    watchForDirectMedia(serverUrl, SERVER_TIMEOUT_MS).fold(
      onSuccess = { buildResolved(it, serverUrl) },
      onFailure = { ResolveOutcome.Failed(it) },
    )

  /**
   * Por defecto se manda directo (sin proxy): solo si el propio CDN bloquea la petición sin el
   * Referer de [pageUrl] (confirmado probando de verdad, no adivinando) se usa el proxy local —
   * ver [MediaProxyServer]. Evita el salto extra (teléfono de por medio) cuando no hace falta.
   */
  private suspend fun buildResolved(mediaUrl: String, pageUrl: String): ResolveOutcome.Resolved =
    withContext(Dispatchers.IO) {
      val worksWithoutReferer = probeContentSignature(mediaUrl, referer = null, userAgent = DEFAULT_USER_AGENT)
      ResolveOutcome.Resolved(mediaUrl, referer = if (worksWithoutReferer) null else pageUrl)
    }

  private suspend fun watchForDirectMedia(url: String, timeoutMs: Long): Result<String> =
    runCatching {
      withTimeout(timeoutMs) { withContext(Dispatchers.Main) { awaitDirectMediaRequest(url) } }
    }

  /** Carga [pageUrl] y, en paralelo, espera a que: (a) pida un archivo directo, o (b) termine de
   * cargar y se le pueda extraer una lista de servidores del DOM. Lo que pase primero gana. */
  private suspend fun probePage(pageUrl: String): PageProbeResult? =
    withTimeoutOrNull(PAGE_PROBE_TIMEOUT_MS) {
      suspendCancellableCoroutine { continuation ->
        val mainHandler = Handler(Looper.getMainLooper())
        val webView = WebView(context)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        val userAgent = webView.settings.userAgentString
        val finished = AtomicBoolean(false)

        fun finish(result: PageProbeResult?) {
          if (!finished.compareAndSet(false, true)) return
          mainHandler.post {
            webView.stopLoading()
            webView.destroy()
          }
          if (continuation.isActive) continuation.resume(result)
        }

        webView.webViewClient =
          object : WebViewClient() {
            override fun shouldInterceptRequest(
              view: WebView,
              request: WebResourceRequest,
            ): WebResourceResponse? {
              val requestUrl = request.url.toString()
              if (looksLikeMedia(request, pageUrl, userAgent)) finish(PageProbeResult.DirectMedia(requestUrl))
              return null
            }

            override fun onPageFinished(view: WebView, url: String?) {
              view.evaluateJavascript(EXTRACT_SERVERS_JS) { rawResult ->
                if (finished.get()) return@evaluateJavascript
                val servers = parseServerOptions(rawResult)
                if (servers.isNotEmpty()) {
                  finish(PageProbeResult.Servers(servers))
                } else {
                  // Ni un archivo directo (todavía) ni una lista de servidores en el DOM: varios
                  // sitios reales (ej. jkanime, "Byse"/anti-bot, "UPNShare"/Turbovio) esconden el
                  // reproductor detrás de una miniatura con un botón de play superpuesto, y no
                  // disparan ninguna petición de video real hasta que alguien le hace clic de
                  // verdad — ver [[Fire TV Cast/Arquitectura/Proveedores de video detectados en
                  // AnimeFLV]] en el vault. Se simula ese clic (centro de la página y de cualquier
                  // iframe anidado del mismo origen) para darle una oportunidad a la petición
                  // directa de aparecer antes de que se acabe el tiempo del probe.
                  mainHandler.postDelayed({
                    if (!finished.get()) view.evaluateJavascript(SYNTHETIC_CLICK_JS, null)
                  }, SYNTHETIC_CLICK_DELAY_MS)
                }
              }
            }
          }

        continuation.invokeOnCancellation { finish(null) }
        mainHandler.post { webView.loadUrl(pageUrl) }
      }
    }

  private suspend fun awaitDirectMediaRequest(url: String): String =
    suspendCancellableCoroutine { continuation ->
      val mainHandler = Handler(Looper.getMainLooper())
      val webView = WebView(context)
      webView.settings.javaScriptEnabled = true
      webView.settings.domStorageEnabled = true
      val userAgent = webView.settings.userAgentString
      val finished = AtomicBoolean(false)

      fun finish(resolvedUrl: String?) {
        if (!finished.compareAndSet(false, true)) return
        mainHandler.post {
          webView.stopLoading()
          webView.destroy()
        }
        if (resolvedUrl != null && continuation.isActive) continuation.resume(resolvedUrl)
      }

      webView.webViewClient =
        object : WebViewClient() {
          override fun shouldInterceptRequest(
            view: WebView,
            request: WebResourceRequest,
          ): WebResourceResponse? {
            val requestUrl = request.url.toString()
            if (looksLikeMedia(request, url, userAgent)) finish(requestUrl)
            return null
          }

          override fun onPageFinished(view: WebView, finishedUrl: String?) {
            // Mismo caso que en [probePage]: algunos servidores no piden el video real hasta que
            // alguien le hace clic de verdad a una miniatura/botón de play superpuesto. Se simula
            // ese clic para darle una oportunidad a la petición directa de aparecer.
            mainHandler.postDelayed({
              if (!finished.get()) view.evaluateJavascript(SYNTHETIC_CLICK_JS, null)
            }, SYNTHETIC_CLICK_DELAY_MS)
          }
        }

      continuation.invokeOnCancellation { finish(null) }
      mainHandler.post { webView.loadUrl(url) }
    }

  /**
   * Decide si una petición es, en el fondo, un archivo de video/audio real, usando dos señales:
   * 1. La extensión de la URL (rápido, cubre el caso simple).
   * 2. Si la extensión no es claramente un archivo estático (css/js/imagen/fuente) y no es la
   *    navegación principal de la página, se leen los primeros bytes de la respuesta real y se
   *    comparan contra las firmas conocidas de HLS/MP4/WebM — esto detecta video aunque el sitio
   *    le ponga una extensión falsa a propósito (ej. segmentos nombrados ".html" para despistar
   *    herramientas como esta; visto en vivo contra animeflv.or.at/player.zilla-networks.com).
   */
  private fun looksLikeMedia(request: WebResourceRequest, pageUrl: String, userAgent: String): Boolean {
    val requestUrl = request.url.toString()
    if (isDirectMediaUrl(requestUrl)) return true
    if (request.isForMainFrame) return false
    if (!request.method.equals("GET", ignoreCase = true)) return false
    if (isSafeToSkip(requestUrl)) return false
    return probeContentSignature(requestUrl, referer = pageUrl, userAgent = userAgent)
  }

  private fun isSafeToSkip(url: String): Boolean {
    val path = runCatching { Uri.parse(url).path }.getOrNull() ?: return false
    return STATIC_ASSET_EXTENSIONS.any { path.endsWith(it, ignoreCase = true) }
  }

  /** Pide solo los primeros bytes de [url] (Range) y los compara contra firmas conocidas de
   * HLS (#EXTM3U), MP4 (caja "ftyp") y WebM/Matroska (cabecera EBML). Se manda Referer y
   * User-Agent iguales a los de la página para parecer la misma petición que haría el WebView. */
  private fun probeContentSignature(url: String, referer: String?, userAgent: String): Boolean {
    var connection: HttpURLConnection? = null
    return try {
      connection = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = SIGNATURE_PROBE_TIMEOUT_MS
        readTimeout = SIGNATURE_PROBE_TIMEOUT_MS
        setRequestProperty("Range", "bytes=0-${SIGNATURE_PROBE_BYTES - 1}")
        if (referer != null) setRequestProperty("Referer", referer)
        setRequestProperty("User-Agent", userAgent)
      }
      val bytes = connection.inputStream.use { it.readNBytesCompat(SIGNATURE_PROBE_BYTES) }
      matchesMediaSignature(bytes)
    } catch (_: Exception) {
      false
    } finally {
      connection?.disconnect()
    }
  }

  private fun matchesMediaSignature(bytes: ByteArray): Boolean {
    if (bytes.size >= 7 && String(bytes, 0, 7, Charsets.US_ASCII) == "#EXTM3U") return true
    if (bytes.size >= 8 && String(bytes, 4, 4, Charsets.US_ASCII) == "ftyp") return true
    if (bytes.size >= 4 &&
      bytes[0] == 0x1A.toByte() && bytes[1] == 0x45.toByte() &&
      bytes[2] == 0xDF.toByte() && bytes[3] == 0xA3.toByte()
    ) {
      return true
    }
    return false
  }

  private fun java.io.InputStream.readNBytesCompat(n: Int): ByteArray {
    val buffer = ByteArray(n)
    var total = 0
    while (total < n) {
      val read = read(buffer, total, n - total)
      if (read <= 0) break
      total += read
    }
    return if (total == n) buffer else buffer.copyOf(total)
  }

  private fun isDirectMediaUrl(url: String): Boolean =
    DIRECT_MEDIA_EXTENSIONS.any { extension -> url.substringBefore('?').endsWith(extension, ignoreCase = true) }

  /**
   * Muchos sitios de streaming (tema "Dooplay" de WordPress y similares) esconden la lista de
   * servidores/mirrors en atributos `data-src` codificados en Base64, y solo cargan el reproductor
   * real (un iframe oculto) cuando el usuario hace clic en uno. Esto extrae esa lista directo del
   * DOM sin necesitar el clic.
   */
  private fun parseServerOptions(rawEvaluateJsResult: String?): List<ServerOption> {
    if (rawEvaluateJsResult.isNullOrEmpty()) return emptyList()
    val unquoted = rawEvaluateJsResult.removeSurrounding("\"")
    if (unquoted.isEmpty() || unquoted == "null") return emptyList()
    return unquoted.split(SERVER_LIST_SEPARATOR).mapNotNull(::decodeServerOption)
  }

  private fun decodeServerOption(rawValue: String): ServerOption? {
    // RAW_PREFIX: usado por EXTRACT_SERVERS_JS para un iframe ya resuelto a un dominio externo de
    // verdad (ej. un proveedor de jkanime anidado dos niveles: jkanime.net -> /jkplayer/<id>
    // (mismo origen) -> iframe real de un tercero) — no viene codificado en Base64 porque no es un
    // atributo data-src, es el propio `src` del iframe ya resuelto por el navegador.
    val decodedUrl = if (rawValue.startsWith(RAW_PREFIX)) {
      rawValue.removePrefix(RAW_PREFIX)
    } else {
      val decodedBytes = runCatching { Base64.decode(rawValue, Base64.DEFAULT) }.getOrNull() ?: return null
      String(decodedBytes, Charsets.UTF_8)
    }
    if (!decodedUrl.startsWith("http://", ignoreCase = true) && !decodedUrl.startsWith("https://", ignoreCase = true)) {
      return null
    }
    val host = runCatching { Uri.parse(decodedUrl).host }.getOrNull()
    return ServerOption(label = host ?: decodedUrl, url = decodedUrl)
  }

  private sealed interface PageProbeResult {
    data class DirectMedia(val url: String) : PageProbeResult
    data class Servers(val servers: List<ServerOption>) : PageProbeResult
  }

  private companion object {
    const val PAGE_PROBE_TIMEOUT_MS = 10_000L
    const val SERVER_TIMEOUT_MS = 10_000L
    const val SIGNATURE_PROBE_TIMEOUT_MS = 4_000
    const val SIGNATURE_PROBE_BYTES = 16
    const val SERVER_LIST_SEPARATOR = "|"
    const val RAW_PREFIX = "RAW:"
    // A la mitad del tiempo de probe/servidor: deja margen para que la petición real todavía
    // llegue por sí sola antes del clic simulado (sitios que sí cargan sin interacción), y
    // suficiente margen después del clic para que la que sí lo necesita alcance a llegar.
    const val SYNTHETIC_CLICK_DELAY_MS = 4_000L
    // El WebView ya no está disponible para esta segunda pasada (ver [buildResolved]) — un
    // user-agent de navegador móvil normal, igual al que ya se manda en el resto del proyecto.
    const val DEFAULT_USER_AGENT =
      "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    val DIRECT_MEDIA_EXTENSIONS = listOf(".mp4", ".m3u8", ".mkv", ".webm")
    val STATIC_ASSET_EXTENSIONS = listOf(
      ".css", ".js", ".woff", ".woff2", ".ttf", ".otf", ".eot",
      ".png", ".jpg", ".jpeg", ".gif", ".svg", ".ico", ".webp", ".json", ".map",
    )

    // Nota: el separador de abajo (|) nunca aparece en Base64 ni en una URL en claro (RAW_PREFIX),
    // así que no hace falta escapar nada ni parsear JSON para recuperar la lista.
    //
    // Dos patrones reales, validados en vivo contra varios mirrors de AnimeFLV y jkanime (ver
    // [[Fire TV Cast/Arquitectura/Proveedores de video detectados en AnimeFLV]] en el vault):
    // 1. "Dooplay" (tema de WordPress que usa AnimeFLV): los servidores viven en atributos
    //    data-src codificados en Base64 en el documento principal — ya cubierto arriba.
    // 2. jkanime (y variantes): cada servidor es un iframe propio, a veces anidado dos niveles
    //    (jkanime.net -> /jkplayer/<id>, del mismo origen -> iframe real de un tercero) — se
    //    recorre recursivamente cualquier iframe del mismo origen buscando data-src, y si se llega
    //    a un iframe de un dominio externo de verdad (contentDocument inaccesible = cross-origin),
    //    se devuelve su propio `src` en claro con el prefijo RAW_PREFIX. Un iframe cuyo <video>
    //    interno usa un blob: (Media Source Extensions, sin URL de red real que compartir — visto
    //    en el servidor propio "Tengu" de jkanime) no aporta nada y se ignora.
    const val EXTRACT_SERVERS_JS = """
      (function() {
        var out = [];
        function collect(doc, depth) {
          if (!doc || depth > 4) return;
          doc.querySelectorAll('[data-src]').forEach(function(el) {
            var v = el.getAttribute('data-src');
            if (v) out.push(v);
          });
          doc.querySelectorAll('iframe').forEach(function(f) {
            if (!f.src) return;
            try {
              var innerDoc = f.contentDocument;
              if (innerDoc) {
                collect(innerDoc, depth + 1);
              } else {
                out.push('$RAW_PREFIX' + f.src);
              }
            } catch (e) {
              out.push('$RAW_PREFIX' + f.src);
            }
          });
        }
        collect(document, 0);
        return out.join('|');
      })()
    """

    // Simula un toque en el centro de la página y de cualquier iframe anidado del mismo origen —
    // varios sitios reales (poster con botón de play superpuesto) no piden el video real hasta que
    // alguien le hace clic de verdad; ver el comentario donde se usa esta constante.
    const val SYNTHETIC_CLICK_JS = """
      (function() {
        function clickCenter(doc) {
          try {
            var el = doc.elementFromPoint(
              doc.documentElement.clientWidth / 2,
              doc.documentElement.clientHeight / 2,
            );
            if (el) el.click();
          } catch (e) {}
        }
        clickCenter(document);
        document.querySelectorAll('iframe').forEach(function(f) {
          try { if (f.contentDocument) clickCenter(f.contentDocument); } catch (e) {}
        });
      })()
    """
  }
}
