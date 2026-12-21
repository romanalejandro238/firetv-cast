package com.romandev.firetvcast.ui.send

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.romandev.firetvcast.data.DefaultAdbClient
import com.romandev.firetvcast.data.DefaultTvHostStore
import com.romandev.firetvcast.data.WebViewUrlResolver
import com.romandev.firetvcast.ui.theme.FireTVCastTheme

@Composable
fun SendScreen(
  initialUrl: String,
  onBack: () -> Unit,
  onGoToTvSelection: () -> Unit,
  modifier: Modifier = Modifier,
  viewModel: SendScreenViewModel = run {
    val context = LocalContext.current.applicationContext
    viewModel {
      SendScreenViewModel(
        WebViewUrlResolver(context),
        DefaultAdbClient(context),
        DefaultTvHostStore(context),
      )
    }
  },
) {
  val state by viewModel.state.collectAsStateWithLifecycle()
  SendScreen(
    initialUrl = initialUrl,
    tvHost = viewModel.tvHost,
    state = state,
    onSendClick = viewModel::send,
    onGoToTvSelection = onGoToTvSelection,
    onBack = onBack,
    modifier = modifier,
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SendScreen(
  initialUrl: String,
  tvHost: String?,
  state: SendState = SendState.Idle,
  onSendClick: (String) -> Unit = {},
  onGoToTvSelection: () -> Unit = {},
  onBack: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  var url by remember { mutableStateOf(initialUrl) }

  // Si llega un enlace compartido (initialUrl no vacío) y ya hay tele elegida, manda de una vez
  // sin que el usuario tenga que tocar "Enviar" — es el camino rápido de "Compartir" desde otra app.
  LaunchedEffect(initialUrl) {
    if (initialUrl.isNotBlank() && tvHost != null) onSendClick(initialUrl)
  }

  Scaffold(
    modifier = modifier,
    topBar = {
      CenterAlignedTopAppBar(
        title = { Text("Enviar a la tele") },
        navigationIcon = {
          TextButton(onClick = onBack) { Text("Volver") }
        },
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = MaterialTheme.colorScheme.primaryContainer,
          titleContentColor = MaterialTheme.colorScheme.primary,
        ),
      )
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .padding(innerPadding)
        .padding(16.dp)
        .fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Text(
        text = tvHost?.let { "Tele seleccionada: $it" } ?: "No hay ninguna tele seleccionada.",
        style = MaterialTheme.typography.bodyMedium,
      )

      OutlinedTextField(
        value = url,
        onValueChange = { url = it },
        label = { Text("Enlace del video o de la página") },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
      )

      Button(
        enabled = state !is SendState.Resolving && state !is SendState.Sending,
        onClick = { onSendClick(url) },
      ) {
        Text("Enviar a la tele")
      }

      StateMessage(state = state, onGoToTvSelection = onGoToTvSelection)
    }
  }
}

@Composable
private fun StateMessage(state: SendState, onGoToTvSelection: () -> Unit) {
  when (state) {
    SendState.Idle -> Unit
    SendState.Resolving ->
      Text(
        text = "Resolviendo el enlace del video... Si es una página web, puede tardar unos " +
          "segundos mientras se busca el archivo real.",
        style = MaterialTheme.typography.bodyMedium,
      )
    is SendState.Sending ->
      Text(
        text = "Enviando a la tele...",
        style = MaterialTheme.typography.bodyMedium,
      )
    is SendState.Success ->
      Text(
        text = "✓ Video enviado. Revisa la tele — debería abrirse en su reproductor.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.primary,
      )
    SendState.NoTvSelected ->
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = "Primero tienes que elegir una tele.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.error,
        )
        TextButton(onClick = onGoToTvSelection) { Text("Ir a elegir tele") }
      }
    SendState.InvalidUrl ->
      Text(
        text = "Escribe un enlace válido (debe empezar con http:// o https://).",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
      )
    is SendState.Failure ->
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = state.friendlyMessage,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.error,
        )
        Text(
          text = state.detail,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
  }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
fun SendScreenPreview() {
  FireTVCastTheme { SendScreen(initialUrl = "", tvHost = "192.168.1.3") }
}
