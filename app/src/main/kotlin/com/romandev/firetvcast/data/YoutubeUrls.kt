package com.romandev.firetvcast.data

/**
 * Detecta si [url] es un enlace de YouTube, compartida entre [com.romandev.firetvcast.ui.send
 * .SendScreenViewModel] (decide si manda el enlace a SmartTube en vez de intentar [UrlResolver])
 * y [com.romandev.firetvcast.ui.browser.BrowserScreenViewModel] (decide si el botón de "Enviar
 * esto a la tele" del navegador se activa para una página de YouTube sin correr [UrlResolver] —
 * que nunca va a encontrar nada ahí, porque YouTube no expone un archivo directo sniffeable:
 * correrlo solo tarda y termina en `Failed`, dejando el botón deshabilitado pese a que sí hay
 * contenido que mandar).
 */
fun isYoutubeUrl(url: String): Boolean {
  // java.net.URI en vez de android.net.Uri: esta función corre en tests unitarios de JVM pura
  // (sin Robolectric), donde android.net.Uri no está disponible.
  val host = runCatching { java.net.URI(url).host }.getOrNull()?.lowercase()
  return host in YOUTUBE_HOSTS
}

private val YOUTUBE_HOSTS =
  setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "youtu.be")
