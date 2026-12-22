package com.romandev.firetvcast.data

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Consigue la URL de descarga del APK estable de SmartTube, el cliente de YouTube de terceros
 * que se manda a la tele (ver [AdbClient.launchYoutubeVideo]). */
interface SmartTubeReleaseResolver {
  suspend fun resolveStableApkUrl(): String
}

/**
 * Consulta la API de GitHub en vez de guardar una URL fija: el proyecto mantiene un release con
 * tag `latest` que siempre apunta al build más reciente, así que esto nunca queda desactualizado
 * sin que haga falta tocar el código. Si la consulta falla por cualquier motivo (sin red, rate
 * limit de la API sin autenticar, cambio de formato del release), cae al enlace estático
 * conocido — nunca debe bloquear el envío del video por esto.
 */
class GitHubSmartTubeReleaseResolver : SmartTubeReleaseResolver {

  override suspend fun resolveStableApkUrl(): String =
    withContext(Dispatchers.IO) {
      runCatching { fetchStableApkUrlFromGitHub() }.getOrDefault(FALLBACK_STATIC_APK_URL)
    }

  private fun fetchStableApkUrlFromGitHub(): String {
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
        if (asset.getString("name").contains("stable", ignoreCase = true)) {
          return asset.getString("browser_download_url")
        }
      }
      error("No se encontró un asset \"stable\" en el release")
    } finally {
      connection?.disconnect()
    }
  }

  companion object {
    private const val RELEASE_API_URL =
      "https://api.github.com/repos/yuliskov/SmartTube/releases/tags/latest"
    private const val TIMEOUT_MS = 5_000
    const val FALLBACK_STATIC_APK_URL =
      "https://github.com/yuliskov/SmartTubeNext/releases/download/latest/smarttube_stable.apk"
  }
}
