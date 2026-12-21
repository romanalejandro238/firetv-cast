package com.romandev.firetvcast.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.romandev.firetvcast.R
import com.romandev.firetvcast.Send
import com.romandev.firetvcast.data.DefaultAdbClient
import com.romandev.firetvcast.data.DefaultAdbDeviceDiscovery
import com.romandev.firetvcast.data.DefaultTvHostStore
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
      )
    }
  },
) {
  val tvHost by viewModel.tvHost.collectAsStateWithLifecycle()
  val discoveryState by viewModel.discoveryState.collectAsStateWithLifecycle()
  val adbTestState by viewModel.adbTestState.collectAsStateWithLifecycle()
  MainScreen(
    tvHost = tvHost,
    discoveryState = discoveryState,
    adbTestState = adbTestState,
    onSearchTvClick = viewModel::discoverTv,
    onTvSelected = viewModel::selectTvHost,
    onTestAdbClick = viewModel::testAdbConnection,
    onSendContentClick = { onItemClick(Send()) },
    modifier = modifier,
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MainScreen(
  tvHost: String?,
  discoveryState: DiscoveryState = DiscoveryState.Idle,
  adbTestState: AdbTestState = AdbTestState.Idle,
  onSearchTvClick: () -> Unit = {},
  onTvSelected: (String) -> Unit = {},
  onTestAdbClick: () -> Unit = {},
  onSendContentClick: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  var showHelp by remember { mutableStateOf(false) }

  Scaffold(
    modifier = modifier,
    topBar = {
      CenterAlignedTopAppBar(
        title = { Text(stringResource(R.string.app_name)) },
        actions = {
          TextButton(onClick = { showHelp = true }) { Text("Ayuda") }
        },
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = MaterialTheme.colorScheme.primaryContainer,
          titleContentColor = MaterialTheme.colorScheme.primary
        )
      )
    }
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
    }
  }
}

@Composable
private fun SendContentCard(tvHost: String?, onSendContentClick: () -> Unit) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Text(text = "Enviar contenido", style = MaterialTheme.typography.titleMedium)
      Text(
        text = "Manda un video o un enlace a la tele.",
        style = MaterialTheme.typography.bodyMedium,
      )
      Button(enabled = tvHost != null, onClick = onSendContentClick) {
        Text(if (tvHost == null) "Selecciona una tele primero" else "Enviar un enlace")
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
      Text(text = "Tele", style = MaterialTheme.typography.titleMedium)
      Text(
        text = tvHost?.let { "Seleccionada: $it" } ?: "Ninguna tele seleccionada todavía",
        style = MaterialTheme.typography.bodyMedium,
      )
      OutlinedButton(
        enabled = discoveryState != DiscoveryState.Searching,
        onClick = onSearchTvClick,
      ) {
        Text(if (discoveryState == DiscoveryState.Searching) "Buscando en la red..." else "Buscar tele en la red")
      }
      when (discoveryState) {
        DiscoveryState.Idle, DiscoveryState.Searching -> Unit
        DiscoveryState.Empty ->
          Text(
            text = "No se encontró ninguna tele con depuración ADB activada en esta red. " +
              "Revisa que esté activada y que el teléfono esté en la misma Wi-Fi.",
            style = MaterialTheme.typography.bodySmall,
          )
        is DiscoveryState.Found ->
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            discoveryState.hosts.forEach { host ->
              TextButton(onClick = { onTvSelected(host) }) { Text("Usar $host") }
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
      Text(text = "Conexión ADB", style = MaterialTheme.typography.titleMedium)
      Button(
        enabled = tvHost != null && adbTestState !is AdbTestState.Testing,
        onClick = onTestAdbClick,
      ) {
        Text(if (tvHost == null) "Selecciona una tele primero" else "Probar conexión con $tvHost")
      }
      when (adbTestState) {
        AdbTestState.Idle -> Unit
        AdbTestState.Testing ->
          Text(
            text = "Conectando... Si es la primera vez, revisa la pantalla de tu tele: va a " +
              "pedir autorizar esta conexión. Acéptala y marca \"Permitir siempre\".",
            style = MaterialTheme.typography.bodyMedium,
          )
        is AdbTestState.Success -> {
          Text(
            text = "✓ Tele conectada correctamente",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
          )
          Text(
            text = adbTestState.detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        is AdbTestState.Failure -> {
          Text(
            text = adbTestState.friendlyMessage,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
          )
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
    title = { Text("Cómo usar esta app") },
    text = {
      Text(
        "1. En la tele: Ajustes > Mi Fire TV > Acerca de > pulsa varias veces el nombre del " +
          "dispositivo para activar Opciones de desarrollador.\n\n" +
          "2. Ajustes > Mi Fire TV > Opciones de desarrollador > activa Depuración ADB.\n\n" +
          "3. Conecta el teléfono a la misma red Wi-Fi que la tele.\n\n" +
          "4. En esta app, toca \"Buscar tele en la red\" y elige tu tele de la lista.\n\n" +
          "5. La primera vez, la tele pedirá autorizar la conexión en su pantalla — acepta y " +
          "marca \"Permitir siempre\"."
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
