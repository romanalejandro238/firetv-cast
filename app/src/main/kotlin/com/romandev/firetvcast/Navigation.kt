package com.romandev.firetvcast

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.romandev.firetvcast.ui.history.HistoryScreen
import com.romandev.firetvcast.ui.main.MainScreen
import com.romandev.firetvcast.ui.send.SendScreen

/**
 * [sharedUrlEvent] representa un enlace recibido por "Compartir" (ver [MainActivity]). Lleva un
 * id único por evento (no solo la URL) para que compartir el mismo enlace dos veces seguidas, o
 * compartir mientras la app ya está abierta (entregado vía `onNewIntent`, sin recrear la
 * Activity), siga empujando una pantalla de envío nueva cada vez.
 */
data class SharedUrlEvent(val url: String, val id: Long)

@Composable
fun MainNavigation(sharedUrlEvent: SharedUrlEvent? = null) {
  val backStack = rememberNavBackStack(Main)

  LaunchedEffect(sharedUrlEvent) {
    if (sharedUrlEvent != null) backStack.add(Send(sharedUrlEvent.url))
  }

  NavDisplay(
    backStack = backStack,
    onBack = { backStack.removeLastOrNull() },
    entryProvider =
      entryProvider {
        entry<Main> {
          MainScreen(onItemClick = { navKey -> backStack.add(navKey) })
        }
        entry<Send> { send ->
          SendScreen(
            initialUrl = send.url,
            onBack = { backStack.removeLastOrNull() },
            onGoToTvSelection = { backStack.removeLastOrNull() },
          )
        }
        entry<History> {
          HistoryScreen(
            onBack = { backStack.removeLastOrNull() },
            onResend = { url -> backStack.add(Send(url)) },
          )
        }
      },
  )
}
