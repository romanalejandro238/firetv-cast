package com.romandev.firetvcast.data

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Duración real de un video de YouTube, para la barra de progreso cuando se manda a SmartTube.
 * SmartTube no expone la duración total por ADB (ver [AdbClient.getSmartTubePlaybackPosition]),
 * así que se calcula aparte, en el teléfono, antes de mandar el video a la tele.
 */
interface YoutubeDurationResolver {
  /**
   * `null` si no se pudo calcular por cualquier motivo (sin red, timeout, YouTube cambió el
   * formato de la página) — nunca lanza, para que esto no le pegue al envío del video: solo
   * significa que no habrá barra de progreso completa.
   */
  suspend fun resolveDurationMs(videoUrl: String): Long?
}

/**
 * YouTube no tiene una API pública sin llave para esto: se lee el campo `lengthSeconds` que el
 * propio HTML de la página de video trae embebido (confirmado en vivo contra un video real) — la
 * misma técnica que usan herramientas como yt-dlp. Es un detalle interno, no un contrato oficial
 * de YouTube, así que puede dejar de funcionar si cambian el formato de la página; por eso
 * [resolveDurationMs] nunca propaga la falla, solo devuelve `null`.
 */
class HtmlYoutubeDurationResolver : YoutubeDurationResolver {

  override suspend fun resolveDurationMs(videoUrl: String): Long? =
    withContext(Dispatchers.IO) {
      runCatching { fetchDurationSeconds(videoUrl) * 1000L }.getOrNull()
    }

  private fun fetchDurationSeconds(videoUrl: String): Long {
    var connection: HttpURLConnection? = null
    try {
      connection = (URL(videoUrl).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = TIMEOUT_MS
        readTimeout = TIMEOUT_MS
        setRequestProperty("User-Agent", DESKTOP_USER_AGENT)
      }
      val html = connection.inputStream.bufferedReader().use { it.readText() }
      val match = LENGTH_SECONDS_REGEX.find(html) ?: error("No se encontró lengthSeconds en la página")
      return match.groupValues[1].toLong()
    } finally {
      connection?.disconnect()
    }
  }

  private companion object {
    const val TIMEOUT_MS = 5_000
    const val DESKTOP_USER_AGENT =
      "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    val LENGTH_SECONDS_REGEX = Regex(""""lengthSeconds":"(\d+)"""")
  }
}
