package com.romandev.firetvcast.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.GetApp
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
    onSendContentClick = { onItemClick(SendRoute()) },
    onHistoryClick = { onItemClick(com.romandev.firetvcast.History) },
    onBrowserClick = { onItemClick(com.romandev.firetvcast.Browser()) },
    onInstallReceiverClick = viewModel::installReceiver,
    modifier = modifier,
  )
}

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

    Column(
      modifier = Modifier
        .padding(innerPadding)
        .padding(16.dp)
        .fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      TvCard(
        tvHost = tvHost,
        discoveryState = discoveryState,
        onSearchTvClick = onSearchTvClick,
        onTvSelected = onTvSelected,
      )

      ConnectionTestCard(
        tvHost = tvHost,
        adbTestState = adbTestState,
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
      Button(enabled = tvHost != null, onClick = onSendContentClick) {
        Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(
          text = if (tvHost == null) "  Selecciona una tele primero" else "  Enviar un enlace",
        )
      }
    }
  }
}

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
private fun TvCard(
  tvHost: String?,
  discoveryState: DiscoveryState,
  onSearchTvClick: () -> Unit,
  onTvSelected: (String) -> Unit,
) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      SectionHeader(Icons.Filled.Tv, "Tele")
      Text(
        text = tvHost?.let { "Seleccionada: $it" } ?: "Ninguna tele seleccionada todavía",
        style = MaterialTheme.typography.bodyMedium,
        color = if (tvHost != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
      )
      OutlinedButton(
        enabled = discoveryState != DiscoveryState.Searching,
        onClick = onSearchTvClick,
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
    }
  }
}

@Composable
private fun ConnectionTestCard(
  tvHost: String?,
  adbTestState: AdbTestState,
  onTestAdbClick: () -> Unit,
) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      SectionHeader(Icons.Filled.Wifi, "Conexión ADB")
      Button(
        enabled = tvHost != null && adbTestState !is AdbTestState.Testing,
        onClick = onTestAdbClick,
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
          "SmartTube, se la manda a Downloader en la tele."
      )
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text("Entendido") }
    },
  )
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
fun MainScreenPreview() {
  FireTVCastTheme { MainScreen(tvHost = null) }
}
