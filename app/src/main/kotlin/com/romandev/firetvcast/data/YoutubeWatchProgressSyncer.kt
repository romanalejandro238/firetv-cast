package com.romandev.firetvcast.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Homologa, en la cuenta real de YouTube, el progreso de un video que se vio con SmartTube.
 * SmartTube no tiene esa cuenta iniciada (Roman no la metió ahí), así que un video visto completo
 * en la tele le queda en su cuenta real de YouTube como no visto — idea de Roman: si terminó, que
 * quede marcado como visto completo; si se detuvo a medias, que quede en esa misma marca de
 * tiempo, igual que si lo hubiera visto desde el navegador o el celular con esa cuenta.
 *
 * Carga la página real de `youtube.com/watch` en un WebView oculto y reproduce de verdad (con el
 * sonido silenciado) unos segundos en el punto correspondiente. No alcanza con solo mover
 * `currentTime`: YouTube actualiza el historial/"Continuar viendo" con los pings de progreso que
 * manda su propio reproductor mientras reproduce de verdad, no por un salto sin más. Para
 * "completo" se arranca cerca del final y se deja llegar al evento `ended` del `<video>`, la señal
 * más fuerte que usa YouTube para marcar un video como visto — ver [sync].
 *
 * Depende de que la sesión de Google de Roman ya esté iniciada en el WebView de la app (la misma
 * que usa el navegador integrado — comparten cookies vía `CookieManager`, no hace falta nada
 * especial acá para eso).
 *
 * NOTA DE HONESTIDAD: no se pudo confirmar en vivo contra la cuenta real (haría falta observar el
 * historial de YouTube cambiar después de correr esto) — el marcado/selectores del reproductor de
 * YouTube no son un contrato público y pueden cambiar sin aviso. Por diseño nunca lanza ni bloquea
 * nada más de la app: [sync] no es `suspend` a propósito (dispara y sigue, en su propio alcance de
 * corrutina, no en el de la pantalla que lo pide — para cuando [sync] se llama, esa pantalla ya se
 * está cerrando) y cualquier falla se traga en silencio.
 *
 * Complicación real confirmada en vivo (2026-12-29): Roman no tiene YouTube Premium, así que casi
 * cualquier video real carga con un anuncio (hasta ~30s) antes del contenido real — sin manejarlo,
 * el anuncio se comía toda la ventana de reproducción y nunca se llegaba a reproducir nada real
 * (`PLAY_MUTED_JS` ahora espera a que se suelte el anuncio, o lo salta si aparece un botón de
 * saltar, antes de avisarle a Kotlin que arranque a contar `playForMs` — ver [PlaybackSyncBridge]).
 */
interface YoutubeWatchProgressSyncer {
  /**
   * [positionMs]/[durationMs]: lo último que se sabía de la reproducción en SmartTube.
   * [finished]: true si se considera que el video ya había terminado (posición pegada al final).
   */
  fun sync(videoUrl: String, positionMs: Long, durationMs: Long, finished: Boolean)
}

class WebViewYoutubeWatchProgressSyncer(context: Context) : YoutubeWatchProgressSyncer {

  // Contexto de la aplicación, no de la pantalla que dispara [sync]: esta sincronización sigue
  // corriendo después de que esa pantalla (y su Activity) ya se cerró.
  private val appContext = context.applicationContext
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

  override fun sync(videoUrl: String, positionMs: Long, durationMs: Long, finished: Boolean) {
    if (durationMs <= 0) return
    val videoId = extractYoutubeVideoId(videoUrl) ?: return
    scope.launch {
      runCatching { withTimeoutOrNull(TOTAL_TIMEOUT_MS) { runSync(videoId, positionMs, durationMs, finished) } }
    }
  }

  private suspend fun runSync(videoId: String, positionMs: Long, durationMs: Long, finished: Boolean) {
    // Arranca unos segundos antes del punto real (no justo en él): YouTube necesita que el
    // reproductor mande al menos un ping de progreso reproduciendo de verdad, un seek solo no
    // alcanza.
    val startAtMs = if (finished) {
      (durationMs - FINISH_LEAD_MS).coerceAtLeast(0L)
    } else {
      (positionMs - RESUME_LEAD_MS).coerceAtLeast(0L)
    }
    val targetUrl = "https://www.youtube.com/watch?v=$videoId&t=${startAtMs / 1000L}s"
    val playForMs = if (finished) {
      (durationMs - startAtMs + PLAY_PAST_END_MS).coerceIn(MIN_PLAY_MS, MAX_PLAY_MS)
    } else {
      RESUME_PLAY_MS
    }
    withContext(Dispatchers.Main) { loadAndPlay(targetUrl, playForMs) }
  }

  private suspend fun loadAndPlay(targetUrl: String, playForMs: Long) {
    suspendCancellableCoroutine<Unit> { continuation ->
      val mainHandler = Handler(Looper.getMainLooper())
      val webView = WebView(appContext)
      webView.settings.javaScriptEnabled = true
      webView.settings.domStorageEnabled = true
      // Sin esto, el WebView bloquea cualquier <video>.play() que no venga de un gesto real del
      // usuario -- que es justo lo que [PLAY_MUTED_JS] dispara desde JS, sin que Roman haya tocado
      // nada. El bloqueo no tira ningún error (la promesa de play() solo se rechaza en silencio,
      // y el .catch() de [PLAY_MUTED_JS] se la traga) -- probable causa real de que esto nunca
      // homologara nada contra la cuenta real de YouTube (confirmado en vivo por Roman: la app ya
      // no se queda en blanco, pero el progreso tampoco se refleja en YouTube).
      webView.settings.mediaPlaybackRequiresUserGesture = false
      // Mismo user-agent de Chrome móvil que ya usa el navegador integrado y WebViewUrlResolver: el
      // user-agent por defecto de Android WebView trae la marca "; wv" que varios servicios de
      // Google detectan para servir una UI reducida -- ya confirmado como problema real para otros
      // WebView de este mismo proyecto (ver BrowserScreen.BROWSER_USER_AGENT).
      webView.settings.userAgentString = CHROME_MOBILE_USER_AGENT
      // Permite inspeccionar este WebView oculto en vivo desde chrome://inspect (mismo mecanismo
      // que ya usa BrowserScreen) -- Roman no tiene YouTube Premium, así que casi cualquier video
      // real carga con un anuncio antes, y adivinar a ciegas los selectores de su reproductor sin
      // poder ver el DOM real en vivo ya costó una vuelta completa de prueba en falso (confirmado
      // en vivo: el primer intento con user-agent móvil cayó en un anuncio de 30s en m.youtube.com
      // y nunca llegó a reproducir nada real dentro de la ventana disponible).
      val isDebuggable = (appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
      if (isDebuggable) WebView.setWebContentsDebuggingEnabled(true)
      val finished = AtomicBoolean(false)

      fun done() {
        if (!finished.compareAndSet(false, true)) return
        mainHandler.post {
          webView.stopLoading()
          webView.removeJavascriptInterface(JS_BRIDGE_NAME)
          webView.destroy()
        }
        if (continuation.isActive) continuation.resume(Unit)
      }

      // [PLAY_MUTED_JS] espera a que el anuncio (si lo hay) suelte la reproducción real antes de
      // avisar por acá -- si el tiempo de reproducción real (playForMs) arrancara desde
      // onPageFinished como antes, un anuncio de 15-30s se comía toda la ventana sin que la
      // reproducción real llegara siquiera a empezar (confirmado en vivo por Roman: sin esto, no se
      // reflejaba nada en su cuenta real).
      webView.addJavascriptInterface(
        PlaybackSyncBridge { mainHandler.post { if (!finished.get()) mainHandler.postDelayed(::done, playForMs) } },
        JS_BRIDGE_NAME,
      )

      webView.webViewClient = object : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String?) {
          // Silenciado a propósito: esto corre en segundo plano sin que Roman lo esté viendo, no
          // tiene por qué sonar.
          view.evaluateJavascript(PLAY_MUTED_JS, null)
        }
      }

      continuation.invokeOnCancellation { done() }
      mainHandler.post { webView.loadUrl(targetUrl) }
    }
  }

  /** Puente para que [PLAY_MUTED_JS] le avise a Kotlin cuándo arrancó la reproducción real (tras
   * esperar/saltar un anuncio, si lo había) -- sin esto, [loadAndPlay] no tiene forma de saber
   * cuándo empezar a contar `playForMs`. */
  private class PlaybackSyncBridge(private val onRealPlaybackStarted: () -> Unit) {
    @JavascriptInterface
    fun onRealPlaybackStarted() = onRealPlaybackStarted.invoke()
  }

  private companion object {
    // Espera de anuncio (hasta ~35s, ver PLAY_MUTED_JS) + reproducción real (hasta MAX_PLAY_MS) +
    // margen de carga.
    const val TOTAL_TIMEOUT_MS = 90_000L
    const val FINISH_LEAD_MS = 8_000L
    const val RESUME_LEAD_MS = 5_000L
    const val PLAY_PAST_END_MS = 4_000L
    const val RESUME_PLAY_MS = 12_000L
    const val MIN_PLAY_MS = 6_000L
    const val MAX_PLAY_MS = 30_000L
    const val JS_BRIDGE_NAME = "FiretvCastSync"
    const val CHROME_MOBILE_USER_AGENT =
      "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    // Roman no tiene YouTube Premium: casi cualquier video real carga con un anuncio antes (hasta
    // ~30s, confirmado en vivo) -- antes de reproducir el video real hay que esperar a que se
    // suelte (o saltarlo si aparece un botón de saltar). "ad-showing"/"ad-interrupting" en el
    // contenedor del reproductor es la señal que usa YouTube tanto en el sitio de escritorio como
    // en el móvil (mismo componente de reproductor en ambos). Los selectores no son contrato
    // público y pueden cambiar sin aviso -- ver la nota de honestidad de la clase.
    //
    // Reintenta por un rato: onPageFinished dispara cuando el HTML inicial terminó de cargar, pero
    // YouTube arma su reproductor (y el <video> real) con JS después de eso -- un solo intento
    // inmediato puede encontrar el DOM todavía sin él.
    const val PLAY_MUTED_JS = """
      (function() {
        var tries = 0;
        var timer = setInterval(function() {
          tries++;
          var skipBtn = document.querySelector(
            '.ytp-ad-skip-button, .ytp-skip-ad-button, .ytp-ad-skip-button-modern, .ytp-ad-skip-button-slot button'
          );
          if (skipBtn) { skipBtn.click(); }
          var player = document.querySelector('#movie_player, .html5-video-player');
          var adShowing = player && (
            player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting')
          );
          var v = document.querySelector('video');
          var giveUp = tries >= 140;
          if (v && (!adShowing || giveUp)) {
            clearInterval(timer);
            v.muted = true;
            var p = v.play();
            if (p && p.catch) { p.catch(function() {}); }
            if (window.FiretvCastSync) { window.FiretvCastSync.onRealPlaybackStarted(); }
          } else if (giveUp) {
            clearInterval(timer);
            if (window.FiretvCastSync) { window.FiretvCastSync.onRealPlaybackStarted(); }
          }
        }, 250);
      })()
    """
  }
}

/** `null` si [url] no es un enlace de YouTube reconocible (ver [isYoutubeUrl]) o no trae un id de
 * video extraíble — cubre tanto `youtube.com/watch?v=<id>` como `youtu.be/<id>`. */
fun extractYoutubeVideoId(url: String): String? {
  if (!isYoutubeUrl(url)) return null
  val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
  val host = uri.host?.lowercase() ?: return null
  return if (host == "youtu.be") {
    uri.path?.removePrefix("/")?.takeIf { it.isNotBlank() }
  } else {
    uri.query.orEmpty().split('&').firstNotNullOfOrNull { param ->
      val (key, value) = param.split('=', limit = 2).let { it.getOrElse(0) { "" } to it.getOrElse(1) { "" } }
      value.takeIf { key == "v" && it.isNotBlank() }
    }
  }
}
