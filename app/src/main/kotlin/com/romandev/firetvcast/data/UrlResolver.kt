package com.romandev.firetvcast.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

interface UrlResolver {
  /**
   * Si [pageUrl] ya es un enlace directo a un archivo de video, lo devuelve tal cual. Si es una
   * página web, la carga en un WebView oculto y espera a que la página pida alguno de esos
   * archivos para extraer el enlace real del video (igual a cómo Web Video Caster resuelve el
   * link real antes de mandarlo a la tele).
   */
  suspend fun resolveDirectMediaUrl(pageUrl: String): Result<String>
}

class WebViewUrlResolver(private val context: Context) : UrlResolver {

  override suspend fun resolveDirectMediaUrl(pageUrl: String): Result<String> {
    if (isDirectMediaUrl(pageUrl)) return Result.success(pageUrl)
    return runCatching {
      withTimeout(RESOLVE_TIMEOUT_MS) {
        withContext(Dispatchers.Main) { resolveViaWebView(pageUrl) }
      }
    }
  }

  private suspend fun resolveViaWebView(pageUrl: String): String =
    suspendCancellableCoroutine { continuation ->
      val mainHandler = Handler(Looper.getMainLooper())
      val webView = WebView(context)
      webView.settings.javaScriptEnabled = true
      webView.settings.domStorageEnabled = true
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
            if (isDirectMediaUrl(requestUrl)) finish(requestUrl)
            return null
          }
        }

      continuation.invokeOnCancellation { finish(null) }
      mainHandler.post { webView.loadUrl(pageUrl) }
    }

  private fun isDirectMediaUrl(url: String): Boolean =
    DIRECT_MEDIA_EXTENSIONS.any { extension -> url.substringBefore('?').endsWith(extension, ignoreCase = true) }

  private companion object {
    const val RESOLVE_TIMEOUT_MS = 10_000L
    val DIRECT_MEDIA_EXTENSIONS = listOf(".mp4", ".m3u8", ".mkv", ".webm")
  }
}
