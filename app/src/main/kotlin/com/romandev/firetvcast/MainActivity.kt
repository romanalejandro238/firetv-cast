package com.romandev.firetvcast

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.romandev.firetvcast.ui.theme.FireTVCastTheme

class MainActivity : ComponentActivity() {

  // `Intent.ACTION_SEND` puede llegar en onCreate (app cerrada/en background) o en onNewIntent
  // (app ya en primer plano, la misma instancia se reutiliza) — ambos casos actualizan este
  // estado para que la navegación reaccione igual sin importar por dónde llegó.
  private var sharedUrlEvent by mutableStateOf<SharedUrlEvent?>(null)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    enableEdgeToEdge()
    updateSharedUrlEvent(intent)
    setContent {
      FireTVCastTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          MainNavigation(sharedUrlEvent = sharedUrlEvent)
        }
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    updateSharedUrlEvent(intent)
  }

  private fun updateSharedUrlEvent(intent: Intent) {
    val sharedUrl = extractSharedUrl(intent) ?: return
    sharedUrlEvent = SharedUrlEvent(sharedUrl, id = System.nanoTime())
  }
}

/** Si la Activity se abrió desde "Compartir" (ACTION_SEND), extrae el primer enlace http(s). */
private fun extractSharedUrl(intent: Intent): String? {
  if (intent.action != Intent.ACTION_SEND) return null
  val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return null
  return SHARED_URL_REGEX.find(sharedText)?.value
}

private val SHARED_URL_REGEX = Regex("""https?://\S+""")
