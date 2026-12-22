package com.romandev.firetvcast.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.GetApp
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.romandev.firetvcast.R
import com.romandev.firetvcast.Send as SendRoute
import com.romandev.firetvcast.data.DefaultAdbClient
import com.romandev.firetvcast.data.DefaultAdbDeviceDiscovery
import com.romandev.firetvcast.data.DefaultTvHostStore
import com.romandev.firetvcast.data.GitHubReceiverReleaseResolver
import com.romandev.firetvcast.data.ReceiverInstallOutcome
import com.romandev.firetvcast.ui.theme.FireTVCastTheme

@Composable
fun MainScreen(
  onItemClick: (NavKey) -> Unit,
  modifier: Modifier = Modifier,
  viewModel: MainScreenViewModel = run {
    val context = LocalContext.current.applicationContext
    viewModel {
      MainScreenViewModel(
        DefaultAdbClient(context),
        DefaultAdbDeviceDiscovery(context),
        DefaultTvHostStore(context),
        GitHubReceiverReleaseResolver(),
      )
    }
  },
) {
  val tvHost by viewModel.tvHost.collectAsStateWithLifecycle()
  val discoveryState by viewModel.discoveryState.collectAsStateWithLifecycle()
  val adbTestState by viewModel.adbTestState.collectAsStateWithLifecycle()
  val receiverInstallState by viewModel.receiverInstallState.collectAsStateWithLifecycle()
  MainScreen(
    tvHost = tvHost,
    discoveryState = discoveryState,
    adbTestState = adbTestState,
    receiverInstallState = receiverInstallState,
    onSearchTvClick = viewModel::discoverTv,
    onTvSelected = viewModel::selectTvHost,
    onTestAdbClick = viewModel::testAdbConnection,
    onDisconnectClick = viewModel::disconnectTv,
    onSendContentClick = { onItemClick(SendRoute()) },
    onHistoryClick = { onItemClick(com.romandev.firetvcast.History) },
    onBrowserClick = { onItemClick(com.romandev.firetvcast.Browser()) },
    onInstallReceiverClick = viewModel::installReceiver,
    modifier = modifier,
  )
}

/** Ancho máximo del contenido, centrado: en un teléfono normal no hace nada (la pantalla es más
 * angosta que esto), pero evita que las tarjetas se estiren de borde a borde en una pantalla
 * mucho más ancha (una tablet, o una ventana redimensionada) — sin eso, filas y botones se ven
 * absurdamente largos en vez de simplemente centrados con algo de aire a los lados. */
private val MAX_CONTENT_WIDTH = 640.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MainScreen(
  tvHost: String?,
  discoveryState: DiscoveryState = DiscoveryState.Idle,
  adbTestState: AdbTestState = AdbTestState.Idle,
  receiverInstallState: ReceiverInstallState = ReceiverInstallState.Idle,
  onSearchTvClick: () -> Unit = {},
  onTvSelected: (String) -> Unit = {},
  onTestAdbClick: () -> Unit = {},
  onDisconnectClick: () -> Unit = {},
  onSendContentClick: () -> Unit = {},
  onHistoryClick: () -> Unit = {},
  onBrowserClick: () -> Unit = {},
  onInstallReceiverClick: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  var showHelp by remember { mutableStateOf(false) }

  Scaffold(
    modifier = modifier,
    topBar = {
      CenterAlignedTopAppBar(
        title = {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Tv, contentDescription = null)
            Text(stringResource(R.string.app_name))
          }
        },
        actions = {
          IconButton(onClick = onHistoryClick) {
            Icon(Icons.Filled.History, contentDescription = "Historial")
          }
          IconButton(onClick = { showHelp = true }) {
            Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = "Ayuda")
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = MaterialTheme.colorScheme.primaryContainer,
          titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
          actionIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
      )
    },
  ) { innerPadding ->

    if (showHelp) {
      HelpDialog(onDismiss = { showHelp = false })
    }

    // Column exterior: no hace scroll, solo apila el encabezado fijo (si hay tele conectada) y el
    // contenido debajo. Column de scroll: ocupa el espacio restante y hace scroll si el contenido
    // no cabe (pasó al agregar más tarjetas con el tiempo — sin esto, las de más abajo quedaban
    // fuera de pantalla sin forma de llegar a ellas). Column interior: ancho tope + centrado, ver
    // [MAX_CONTENT_WIDTH].
    Column(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
      if (tvHost != null) {
        ConnectedTvHeader(tvHost = tvHost, adbTestState = adbTestState, onDisconnectClick = onDisconnectClick)
      }

      Column(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth()
          .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Column(
          modifier = Modifier
            .widthIn(max = MAX_CONTENT_WIDTH)
            .fillMaxWidth()
            .padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          TvConnectionCard(
            tvHost = tvHost,
            discoveryState = discoveryState,
            adbTestState = adbTestState,
            onSearchTvClick = onSearchTvClick,
            onTvSelected = onTvSelected,
            onTestAdbClick = onTestAdbClick,
          )

          SendContentCard(tvHost = tvHost, onSendContentClick = onSendContentClick)

          ReceiverInstallCard(
            tvHost = tvHost,
            receiverInstallState = receiverInstallState,
            onInstallReceiverClick = onInstallReceiverClick,
          )

          BrowserEntryCard(onBrowserClick = onBrowserClick)
        }
      }
    }
  }
}

/**
 * Encabezado fijo (no se va con el scroll) que solo aparece una vez que hay una tele
 * seleccionada — con su propio fondo para resaltarlo del resto del contenido, distinto de la
 * barra superior (que siempre muestra el nombre de la app, conectada o no). El estilo y el
 * texto reflejan [adbTestState]: tener una tele *seleccionada* ([tvHost] no nulo) no significa
 * que la conexión ADB con ella haya funcionado — antes decía "Conectado" siempre que hubiera una
 * tele guardada, incluso justo después de que "Probar conexión" reportara una falla real.
 */
@Composable
private fun ConnectedTvHeader(tvHost: String, adbTestState: AdbTestState, onDisconnectClick: () -> Unit) {
  val (containerColor, dotColor, dotIcon, label) = when (adbTestState) {
    is AdbTestState.Success ->
      Quadruple(
        MaterialTheme.colorScheme.secondaryContainer,
        MaterialTheme.colorScheme.primary,
        Icons.Filled.CheckCircle,
        "Conectado",
      )
    is AdbTestState.Failure ->
      Quadruple(
        MaterialTheme.colorScheme.errorContainer,
        MaterialTheme.colorScheme.error,
        Icons.Filled.Error,
        "No se pudo conectar",
      )
    AdbTestState.Testing ->
      Quadruple(
        MaterialTheme.colorScheme.surfaceVariant,
        MaterialTheme.colorScheme.onSurfaceVariant,
        Icons.Filled.Tv,
        "Conectando...",
      )
    AdbTestState.Idle ->
      Quadruple(
        MaterialTheme.colorScheme.surfaceVariant,
        MaterialTheme.colorScheme.onSurfaceVariant,
        Icons.Filled.Tv,
        "Seleccionada, sin probar conexión",
      )
  }
  val onContainerColor = when (adbTestState) {
    is AdbTestState.Failure -> MaterialTheme.colorScheme.onErrorContainer
    is AdbTestState.Success -> MaterialTheme.colorScheme.onSecondaryContainer
    else -> MaterialTheme.colorScheme.onSurfaceVariant
  }

  Surface(modifier = Modifier.fillMaxWidth(), color = containerColor, tonalElevation = 1.dp) {
    Row(
      modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Surface(shape = CircleShape, color = dotColor) {
        Icon(
          Icons.Filled.Tv,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.surface,
          modifier = Modifier.padding(6.dp).size(16.dp),
        )
      }
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = label,
          style = MaterialTheme.typography.labelSmall,
          color = onContainerColor.copy(alpha = 0.85f),
        )
        Text(
          text = tvHost,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          color = onContainerColor,
          maxLines = 1,
        )
      }
      if (adbTestState == AdbTestState.Testing) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = dotColor)
      } else {
        Icon(dotIcon, contentDescription = label, tint = dotColor, modifier = Modifier.size(18.dp))
      }
      IconButton(onClick = onDisconnectClick, modifier = Modifier.size(28.dp)) {
        Icon(
          Icons.AutoMirrored.Filled.Logout,
          contentDescription = "Desconectar tele",
          tint = onContainerColor,
          modifier = Modifier.size(18.dp),
        )
      }
    }
  }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
private fun SectionHeader(icon: ImageVector, title: String) {
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Surface(
      shape = MaterialTheme.shapes.small,
      color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
      Icon(
        icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.padding(6.dp).size(20.dp),
      )
    }
    Text(text = title, style = MaterialTheme.typography.titleMedium)
  }
}

@Composable
private fun SendContentCard(tvHost: String?, onSendContentClick: () -> Unit) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        Text(
          text = "Enviar contenido",
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
      }
      Text(
        text = "Manda un video o un enlace a la tele.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
      )
      Button(enabled = tvHost != null, onClick = onSendContentClick, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(
          text = if (tvHost == null) "  Selecciona una tele primero" else "  Enviar un enlace",
        )
      }
    }
  }
}

/**
 * Antes eran dos tarjetas separadas ("Tele" y "Conexión ADB"); se juntaron porque son un solo
 * flujo en la práctica (buscar → elegir → probar) y la pantalla ya se estaba llenando — ver
 * [MainScreen]. El estado de "qué tele está seleccionada" ya no se repite aquí: vive en
 * [ConnectedTvHeader], así que esta tarjeta solo tiene las acciones.
 */
@Composable
private fun ReceiverInstallCard(
  tvHost: String?,
  receiverInstallState: ReceiverInstallState,
  onInstallReceiverClick: () -> Unit,
) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      SectionHeader(Icons.Filled.GetApp, "Receptor en la tele")
      Text(
        text = "Instala o actualiza nuestra app receptora en la tele por Downloader, por si " +
          "todavía no está publicada en la Amazon Appstore.",
        style = MaterialTheme.typography.bodyMedium,
      )
      Button(
        enabled = tvHost != null && receiverInstallState !is ReceiverInstallState.Installing,
        onClick = onInstallReceiverClick,
      ) {
        if (receiverInstallState is ReceiverInstallState.Installing) {
          CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          Text("  Buscando la versión más reciente...")
        } else {
          Icon(Icons.Filled.GetApp, contentDescription = null, modifier = Modifier.size(18.dp))
          Text(if (tvHost == null) "  Selecciona una tele primero" else "  Instalar/actualizar receptor")
        }
      }
      when (receiverInstallState) {
        ReceiverInstallState.Idle, ReceiverInstallState.Installing -> Unit
        is ReceiverInstallState.Done -> {
          val message = when (receiverInstallState.outcome) {
            ReceiverInstallOutcome.ALREADY_INSTALLED -> "Ya está instalado en la tele."
            ReceiverInstallOutcome.OPENED_DOWNLOADER ->
              "Se abrió Downloader en la tele con el APK cargado — sigue sus pasos ahí para " +
                "terminar de instalarlo."
            ReceiverInstallOutcome.OPENED_APPSTORE_FOR_DOWNLOADER ->
              "Downloader no está instalada en la tele — se abrió su ficha en la Amazon " +
                "Appstore. Instálala y vuelve a tocar el botón."
          }
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
          }
        }
        is ReceiverInstallState.Failure -> {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Text(
              text = receiverInstallState.friendlyMessage,
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.error,
            )
          }
          Text(
            text = receiverInstallState.detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

@Composable
private fun BrowserEntryCard(onBrowserClick: () -> Unit) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      SectionHeader(Icons.Filled.Language, "Navegador")
      Text(
        text = "Navega la web con pestañas, historial, incógnito y adblock — y manda cualquier " +
          "video que encuentres directo a la tele.",
        style = MaterialTheme.typography.bodyMedium,
      )
      OutlinedButton(onClick = onBrowserClick) {
        Icon(Icons.Filled.Language, contentDescription = null, modifier = Modifier.size(18.dp))
        Text("  Abrir navegador")
      }
    }
  }
}

@Composable
private fun TvConnectionCard(
  tvHost: String?,
  discoveryState: DiscoveryState,
  adbTestState: AdbTestState,
  onSearchTvClick: () -> Unit,
  onTvSelected: (String) -> Unit,
  onTestAdbClick: () -> Unit,
) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      SectionHeader(Icons.Filled.Tv, "Tele y conexión ADB")

      OutlinedButton(
        enabled = discoveryState != DiscoveryState.Searching,
        onClick = onSearchTvClick,
        modifier = Modifier.fillMaxWidth(),
      ) {
        if (discoveryState == DiscoveryState.Searching) {
          CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          Text("  Buscando en la red...")
        } else {
          Icon(Icons.Filled.Router, contentDescription = null, modifier = Modifier.size(18.dp))
          Text("  Buscar tele en la red")
        }
      }
      when (discoveryState) {
        DiscoveryState.Idle, DiscoveryState.Searching -> Unit
        DiscoveryState.Empty ->
          Text(
            text = "No se encontró ninguna tele con depuración ADB activada en esta red. " +
              "Revisa que esté activada y que el teléfono esté en la misma Wi-Fi.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
          )
        is DiscoveryState.Found ->
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            discoveryState.hosts.forEach { host ->
              val isSelected = host == tvHost
              TextButton(onClick = { onTvSelected(host) }) {
                if (isSelected) {
                  Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                  Text("  $host")
                } else {
                  Text("Usar $host")
                }
              }
            }
          }
      }

      HorizontalDivider()

      Button(
        enabled = tvHost != null && adbTestState !is AdbTestState.Testing,
        onClick = onTestAdbClick,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(if (tvHost == null) "Selecciona una tele primero" else "Probar conexión con $tvHost")
      }
      when (adbTestState) {
        AdbTestState.Idle -> Unit
        AdbTestState.Testing ->
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Text(
              text = "Conectando... Si es la primera vez, revisa la pantalla de tu tele: va a " +
                "pedir autorizar esta conexión. Acéptala y marca \"Permitir siempre\".",
              style = MaterialTheme.typography.bodyMedium,
            )
          }
        is AdbTestState.Success -> {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
              text = "Tele conectada correctamente",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.primary,
            )
          }
          Text(
            text = adbTestState.detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        is AdbTestState.Failure -> {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Text(
              text = adbTestState.friendlyMessage,
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.error,
            )
          }
          Text(
            text = adbTestState.detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

@Composable
private fun HelpDialog(onDismiss: () -> Unit) {
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = { Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = null) },
    title = { Text("Cómo usar esta app") },
    text = {
      Text(
        "1. En la tele: Ajustes > Mi Fire TV > Acerca de > pulsa varias veces el nombre del " +
          "dispositivo para activar Opciones de desarrollador.\n\n" +
          "2. Ajustes > Mi Fire TV > Opciones de desarrollador > activa Depuración ADB.\n\n" +
          "3. Conecta el teléfono a la misma red Wi-Fi que la tele.\n\n" +
          "4. En esta app, toca \"Buscar tele en la red\" y elige tu tele de la lista.\n\n" +
          "5. La primera vez, la tele pedirá autorizar la conexión en su pantalla — acepta y " +
          "marca \"Permitir siempre\".\n\n" +
          "6. Si mandas un enlace de YouTube, la app busca SmartTube en tu tele y le manda el " +
          "video directo. Si no está instalada, consulta sola la liga de descarga más reciente " +
          "del proyecto y se la manda a Downloader en la tele, que la baja e instala sola (o " +
          "abre la ficha de Downloader en la Amazon Appstore si tampoco esa está instalada).\n\n" +
          "7. Con SmartTube también tienes control remoto (play/pausa, avanzar/retroceder, " +
          "volumen) y barra de progreso, calculada aparte porque SmartTube no expone la " +
          "duración del video — si no se puede calcular, la app te avisa y sigues viendo el " +
          "tiempo transcurrido sin barra completa. No se puede arrastrar para saltar a un punto " +
          "exacto: con SmartTube solo hay avance/retroceso de tamaño fijo.\n\n" +
          "8. Si nuestra propia app receptora no está instalada en la tele (y todavía no está en " +
          "la Amazon Appstore), toca \"Instalar/actualizar receptor\": mismo mecanismo que con " +
          "SmartTube, se la manda a Downloader en la tele.\n\n" +
          "9. ¿Ya habías emparejado esta tele antes y ahora \"Probar conexión\" falla sin que la " +
          "tele pida autorizar nada? Puede pasar si se borraron los datos de esta app (o se " +
          "reinstaló): el teléfono pierde la llave que la tele tenía autorizada y genera una " +
          "nueva, y a veces la tele no vuelve a pedir permiso para la llave nueva. Prueba apagar " +
          "y volver a encender \"Depuración ADB\" en Opciones de desarrollador de la tele, y " +
          "vuelve a intentar \"Probar conexión\"."
      )
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text("Entendido") }
    },
  )
}

@Preview(name = "Teléfono angosto", showBackground = true, widthDp = 360, heightDp = 780)
@Composable
fun MainScreenPreviewNarrowPhone() {
  FireTVCastTheme { MainScreen(tvHost = null) }
}

@Preview(name = "Teléfono con tele y conexión fallida", showBackground = true, widthDp = 360, heightDp = 780)
@Composable
fun MainScreenPreviewPhoneWithError() {
  FireTVCastTheme {
    MainScreen(
      tvHost = "192.168.1.3",
      adbTestState = AdbTestState.Failure("No se pudo conectar con la tele.", "AdbConnectException"),
    )
  }
}

@Preview(name = "Tablet / pantalla ancha", showBackground = true, widthDp = 840, heightDp = 900)
@Composable
fun MainScreenPreviewWideScreen() {
  FireTVCastTheme {
    MainScreen(
      tvHost = "192.168.1.3",
      discoveryState = DiscoveryState.Found(listOf("192.168.1.3", "192.168.1.9")),
    )
  }
}
