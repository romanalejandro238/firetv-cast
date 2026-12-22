package com.romandev.firetvcast.data

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Consigue la URL de descarga del APK más reciente de la app receptora propia (el otro repo,
 * romanalejandro238/firetv-cast-receiver), para instalarla en la tele por si todavía no está
 * publicada en la Amazon Appstore — ver [AdbClient.installReceiver]. */
interface ReceiverReleaseResolver {
  suspend fun resolveApkUrl(): String
}

/**
 * Consulta la API de GitHub en vez de guardar una URL fija, mismo patrón que
 * [GitHubSmartTubeReleaseResolver]: el repo del receptor mantiene un release con tag `latest` que
 * se reemplaza con cada build nueva, así que esto no queda desactualizado sin tocar el código. Si
 * la consulta falla (sin red, rate limit, el release no existe todavía), cae al enlace estático
 * conocido — nunca debe bloquear el intento de instalar por esto.
 */
class GitHubReceiverReleaseResolver : ReceiverReleaseResolver {

  override suspend fun resolveApkUrl(): String =
    withContext(Dispatchers.IO) {
      runCatching { fetchApkUrlFromGitHub() }.getOrDefault(FALLBACK_STATIC_APK_URL)
    }

  private fun fetchApkUrlFromGitHub(): String {
    var connection: HttpURLConnection? = null
    try {
      connection = (URL(RELEASE_API_URL).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = TIMEOUT_MS
        readTimeout = TIMEOUT_MS
        setRequestProperty("Accept", "application/vnd.github+json")
      }
      val body = connection.inputStream.bufferedReader().use { it.readText() }
      val assets = JSONObject(body).getJSONArray("assets")
      for (i in 0 until assets.length()) {
        val asset = assets.getJSONObject(i)
        if (asset.getString("name").endsWith(".apk", ignoreCase = true)) {
          return asset.getString("browser_download_url")
        }
      }
      error("No se encontró un asset .apk en el release")
    } finally {
      connection?.disconnect()
    }
  }

  companion object {
    private const val RELEASE_API_URL =
      "https://api.github.com/repos/romanalejandro238/firetv-cast-receiver/releases/tags/latest"
    private const val TIMEOUT_MS = 5_000
    const val FALLBACK_STATIC_APK_URL =
      "https://github.com/romanalejandro238/firetv-cast-receiver/releases/download/latest/Fire.TV.Cast.Receiver-debug.apk"
  }
}
