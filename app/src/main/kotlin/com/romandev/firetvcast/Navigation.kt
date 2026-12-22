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

  // Protegido contra doble disparo (doble tap en la flecha de regresar, o la flecha y el gesto
  // del sistema casi al mismo tiempo): sin el chequeo de tamaño, dos llamadas seguidas antes de
  // que la pantalla salga de composición sacan dos pantallas en vez de una, pudiendo vaciar el
  // backstack entero y tumbar la navegación.
  val popBackStack: () -> Unit = { if (backStack.size > 1) backStack.removeLastOrNull() }

  NavDisplay(
    backStack = backStack,
    onBack = { popBackStack() },
    entryProvider =
      entryProvider {
        entry<Main> {
          MainScreen(onItemClick = { navKey -> backStack.add(navKey) })
        }
        entry<Send> { send ->
          SendScreen(
            initialUrl = send.url,
            onBack = popBackStack,
            onGoToTvSelection = popBackStack,
          )
        }
        entry<History> {
          HistoryScreen(
            onBack = popBackStack,
            onResend = { url -> backStack.add(Send(url)) },
          )
        }
      },
  )
}
