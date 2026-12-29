package com.romandev.firetvcast.ui.send

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.romandev.firetvcast.data.DefaultAdbClient
import com.romandev.firetvcast.data.DefaultMediaProxyController
import com.romandev.firetvcast.data.DefaultSendHistoryStore
import com.romandev.firetvcast.data.DefaultTvHostStore
import com.romandev.firetvcast.data.GitHubSmartTubeReleaseResolver
import com.romandev.firetvcast.data.HtmlPageTitleResolver
import com.romandev.firetvcast.data.DefaultPlaybackCheckpointStore
import com.romandev.firetvcast.data.HtmlYoutubeDurationResolver
import com.romandev.firetvcast.data.PlaybackStatus
import com.romandev.firetvcast.data.ServerOption
import com.romandev.firetvcast.data.WebViewUrlResolver
import com.romandev.firetvcast.data.WebViewYoutubeWatchProgressSyncer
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
        DefaultSendHistoryStore(context),
        DefaultMediaProxyController(context),
        GitHubSmartTubeReleaseResolver(),
        HtmlYoutubeDurationResolver(),
        HtmlPageTitleResolver(),
        DefaultPlaybackCheckpointStore(context),
        WebViewYoutubeWatchProgressSyncer(context),
      )
    }
  },
) {
  val state by viewModel.state.collectAsStateWithLifecycle()
  val remoteControlMessage by viewModel.remoteControlMessage.collectAsStateWithLifecycle()
  val playbackStatus by viewModel.playbackStatus.collectAsStateWithLifecycle()
  SendScreen(
    initialUrl = initialUrl,
    tvHost = viewModel.tvHost,
    state = state,
    canChooseAnotherServer = viewModel.canChooseAnotherServer,
    remoteControlMessage = remoteControlMessage,
    playbackStatus = playbackStatus,
    onSendClick = viewModel::send,
    onChooseServer = viewModel::chooseServer,
    onBackToServerList = viewModel::backToServerList,
    onConfirmResume = viewModel::confirmResume,
    onDeclineResume = viewModel::declineResume,
    onSeek = viewModel::seek,
    onSkipOpening = viewModel::skipOpening,
    onAdjustVolume = viewModel::adjustVolume,
    onTogglePlayPause = viewModel::togglePlayPause,
    onSeekToFraction = viewModel::seekToFraction,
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
  canChooseAnotherServer: Boolean = false,
  remoteControlMessage: String? = null,
  playbackStatus: PlaybackStatus? = null,
  onSendClick: (String) -> Unit = {},
  onChooseServer: (ServerOption) -> Unit = {},
  onBackToServerList: () -> Unit = {},
  onConfirmResume: () -> Unit = {},
  onDeclineResume: () -> Unit = {},
  onSeek: (Boolean) -> Unit = {},
  onSkipOpening: () -> Unit = {},
  onAdjustVolume: (Boolean) -> Unit = {},
  onTogglePlayPause: () -> Unit = {},
  onSeekToFraction: (Float) -> Unit = {},
  onGoToTvSelection: () -> Unit = {},
  onBack: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  var url by remember { mutableStateOf(initialUrl) }
  val isBusy = state is SendState.Resolving || state is SendState.Sending || state is SendState.TryingServer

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
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = MaterialTheme.colorScheme.primaryContainer,
          titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
          navigationIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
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
      Card(modifier = Modifier.fillMaxWidth()) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = tvHost?.let { "Tele seleccionada: $it" } ?: "No hay ninguna tele seleccionada.",
            style = MaterialTheme.typography.bodyMedium,
            color = if (tvHost != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
          )

          OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text("Enlace del video o de la página") },
            leadingIcon = { Icon(Icons.Filled.Link, contentDescription = null) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
          )

          Button(
            enabled = !isBusy,
            onClick = { onSendClick(url) },
            modifier = Modifier.fillMaxWidth(),
          ) {
            if (isBusy) {
              CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary,
              )
            } else {
              Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Text("  Enviar a la tele")
          }
        }
      }

      StateMessage(
        state = state,
        canChooseAnotherServer = canChooseAnotherServer,
        onChooseServer = onChooseServer,
        onBackToServerList = onBackToServerList,
        onConfirmResume = onConfirmResume,
        onDeclineResume = onDeclineResume,
        onGoToTvSelection = onGoToTvSelection,
      )

      if (state is SendState.Success) {
        RemoteControls(
          remoteControlMessage = remoteControlMessage,
          playbackStatus = playbackStatus,
          onSeek = onSeek,
          onSkipOpening = onSkipOpening,
          onAdjustVolume = onAdjustVolume,
          onTogglePlayPause = onTogglePlayPause,
          onSeekToFraction = onSeekToFraction,
        )
      } else if (state is SendState.YoutubeSuccess) {
        SmartTubeRemoteControls(
          remoteControlMessage = remoteControlMessage,
          playbackStatus = playbackStatus,
          onSeek = onSeek,
          onAdjustVolume = onAdjustVolume,
          onTogglePlayPause = onTogglePlayPause,
        )
      }
    }
  }
}

/**
 * Transporte básico (play/pausa, avance/retroceso de ~10s, volumen) para cuando el video se
 * mandó a SmartTube: a diferencia de [RemoteControls], sin barra de progreso ni "saltar opening"
 * exacto — SmartTube no expone la duración del video ni un salto de tamaño arbitrario por tecla
 * de medios (ver [com.romandev.firetvcast.data.AdbClient.sendMediaKeyEvent]).
 */
@Composable
private fun SmartTubeRemoteControls(
  remoteControlMessage: String?,
  playbackStatus: PlaybackStatus?,
  onSeek: (Boolean) -> Unit,
  onAdjustVolume: (Boolean) -> Unit,
  onTogglePlayPause: () -> Unit,
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
  ) {
    Column(
      modifier = Modifier.padding(20.dp),
      verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
      Text(
        text = "Control remoto",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
      )

      // seekEnabled = false: SmartTube no expone un salto a una posición exacta por ADB, así que
      // arrastrar/tocar la barra no haría nada — se muestra el progreso, pero no es interactiva.
      ProgressBar(playbackStatus = playbackStatus, onSeekToFraction = {}, seekEnabled = false)

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TransportButton(
          icon = Icons.Filled.FastRewind,
          label = "Retroceder",
          size = 48.dp,
          onClick = { onSeek(false) },
        )
        FilledIconButton(
          onClick = onTogglePlayPause,
          modifier = Modifier.size(72.dp),
          colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
          ),
        ) {
          Icon(
            Icons.Filled.PlayCircle,
            contentDescription = "Pausar o reanudar",
            modifier = Modifier.size(40.dp),
          )
        }
        TransportButton(
          icon = Icons.Filled.FastForward,
          label = "Adelantar",
          size = 48.dp,
          onClick = { onSeek(true) },
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TransportButton(Icons.AutoMirrored.Filled.VolumeDown, "Bajar volumen", 40.dp, onClick = { onAdjustVolume(false) })
        Text(
          text = "Volumen",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSecondaryContainer,
          modifier = Modifier.padding(horizontal = 16.dp),
        )
        TransportButton(Icons.AutoMirrored.Filled.VolumeUp, "Subir volumen", 40.dp, onClick = { onAdjustVolume(true) })
      }

      if (remoteControlMessage != null) {
        Text(
          text = remoteControlMessage,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.error,
        )
      }
    }
  }
}

@Composable
private fun RemoteControls(
  remoteControlMessage: String?,
  playbackStatus: PlaybackStatus?,
  onSeek: (Boolean) -> Unit,
  onSkipOpening: () -> Unit,
  onAdjustVolume: (Boolean) -> Unit,
  onTogglePlayPause: () -> Unit,
  onSeekToFraction: (Float) -> Unit,
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
  ) {
    Column(
      modifier = Modifier.padding(20.dp),
      verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
      Text(
        text = "Control remoto",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
      )

      ProgressBar(playbackStatus = playbackStatus, onSeekToFraction = onSeekToFraction)

      // Transporte: retroceder / play-pausa / adelantar, simétrico, un control de reproducción
      // de verdad — no tres botones sueltos.
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TransportButton(
          icon = Icons.Filled.FastRewind,
          label = "Retroceder 10 segundos",
          size = 48.dp,
          onClick = { onSeek(false) },
        )
        FilledIconButton(
          onClick = onTogglePlayPause,
          modifier = Modifier.size(72.dp),
          colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
          ),
        ) {
          Icon(
            Icons.Filled.PlayCircle,
            contentDescription = "Pausar o reanudar",
            modifier = Modifier.size(40.dp),
          )
        }
        TransportButton(
          icon = Icons.Filled.FastForward,
          label = "Adelantar 10 segundos",
          size = 48.dp,
          onClick = { onSeek(true) },
        )
      }

      // Saltar opening: una acción aparte, más grande el salto (1:10), menos frecuente.
      OutlinedButton(onClick = onSkipOpening, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Filled.SkipNext, contentDescription = null, modifier = Modifier.size(18.dp))
        Text("  Saltar opening (1:10)")
      }

      // Volumen: agrupado, con el nivel entre los dos botones.
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TransportButton(Icons.AutoMirrored.Filled.VolumeDown, "Bajar volumen", 40.dp, onClick = { onAdjustVolume(false) })
        Text(
          text = "Volumen",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSecondaryContainer,
          modifier = Modifier.padding(horizontal = 16.dp),
        )
        TransportButton(Icons.AutoMirrored.Filled.VolumeUp, "Subir volumen", 40.dp, onClick = { onAdjustVolume(true) })
      }

      if (remoteControlMessage != null) {
        Text(
          text = remoteControlMessage,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.error,
        )
      }
    }
  }
}

@Composable
private fun ProgressBar(
  playbackStatus: PlaybackStatus?,
  onSeekToFraction: (Float) -> Unit,
  // false para SmartTube: no expone un salto a una posición exacta por ADB, así que la barra se
  // ve (posición/buffer en vivo) pero no responde a toques/arrastre.
  seekEnabled: Boolean = true,
) {
  // Mientras se arrastra, se muestra la posición arrastrada en vez de la que llega del polling
  // (cada ~1s) — si no, el valor "saltaría" de vuelta a mitad del gesto.
  var dragFraction by remember { mutableStateOf<Float?>(null) }
  val durationMs = playbackStatus?.durationMs?.takeIf { it > 0 }
  val enabled = durationMs != null
  val gestureEnabled = enabled && seekEnabled
  val liveFraction = if (durationMs != null) {
    (playbackStatus!!.positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
  } else {
    0f
  }
  val bufferedFraction = if (durationMs != null) {
    (playbackStatus!!.bufferedPositionMs.toFloat() / durationMs).coerceIn(0f, 1f)
  } else {
    0f
  }
  val shownFraction = dragFraction ?: liveFraction
  val positionLabel = formatMillis(
    if (dragFraction != null && durationMs != null) (durationMs * dragFraction!!).toLong() else playbackStatus?.positionMs ?: 0L,
  )

  // Barra propia (no el Slider de Material3 por defecto, de muy poco contraste): un carril base,
  // uno de buffer encima (lo ya descargado) y el de progreso, más grueso para verse bien en una
  // tele/teléfono a distancia, con un segundo "track" para el buffer.
  val trackColor = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.20f)
  val bufferedColor = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.55f)
  val playedColor = MaterialTheme.colorScheme.primary

  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Canvas(
      modifier = Modifier
        .fillMaxWidth()
        .height(32.dp)
        .pointerInput(gestureEnabled) {
          if (!gestureEnabled) return@pointerInput
          detectTapGestures { offset ->
            onSeekToFraction((offset.x / size.width).coerceIn(0f, 1f))
          }
        }
        .pointerInput(gestureEnabled) {
          if (!gestureEnabled) return@pointerInput
          detectHorizontalDragGestures(
            onDragEnd = {
              dragFraction?.let(onSeekToFraction)
              dragFraction = null
            },
            onDragCancel = { dragFraction = null },
          ) { change, _ ->
            change.consume()
            dragFraction = (change.position.x / size.width).coerceIn(0f, 1f)
          }
        },
    ) {
      val barHeight = 10.dp.toPx()
      val top = center.y - barHeight / 2
      val radius = CornerRadius(barHeight / 2)
      drawRoundRect(color = trackColor, topLeft = Offset(0f, top), size = Size(size.width, barHeight), cornerRadius = radius)
      if (bufferedFraction > 0f) {
        drawRoundRect(
          color = bufferedColor,
          topLeft = Offset(0f, top),
          size = Size(size.width * bufferedFraction, barHeight),
          cornerRadius = radius,
        )
      }
      drawRoundRect(
        color = playedColor,
        topLeft = Offset(0f, top),
        size = Size(size.width * shownFraction, barHeight),
        cornerRadius = radius,
      )
      if (enabled) {
        drawCircle(color = playedColor, radius = 11.dp.toPx(), center = Offset(size.width * shownFraction, center.y))
      }
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
      Text(positionLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
      Text(
        durationMs?.let(::formatMillis) ?: "--:--",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
      )
    }
  }
}

private fun formatMillis(ms: Long): String {
  val totalSeconds = (ms / 1000).coerceAtLeast(0)
  val hours = totalSeconds / 3600
  val minutes = (totalSeconds % 3600) / 60
  val seconds = totalSeconds % 60
  return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
}

@Composable
private fun TransportButton(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  label: String,
  size: androidx.compose.ui.unit.Dp,
  onClick: () -> Unit,
) {
  FilledTonalIconButton(onClick = onClick, modifier = Modifier.size(size)) {
    Icon(icon, contentDescription = label, modifier = Modifier.size(size * 0.55f))
  }
}

@Composable
private fun StateMessage(
  state: SendState,
  canChooseAnotherServer: Boolean,
  onChooseServer: (ServerOption) -> Unit,
  onBackToServerList: () -> Unit,
  onConfirmResume: () -> Unit,
  onDeclineResume: () -> Unit,
  onGoToTvSelection: () -> Unit,
  clipboardManager: ClipboardManager = LocalClipboardManager.current,
) {
  when (state) {
    SendState.Idle -> Unit
    SendState.CheckingResumableSession -> InfoRow("Comprobando si ya hay algo reproduciéndose en la tele...")
    is SendState.ConfirmResume ->
      Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Error, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
              text = if (state.isYoutube) {
                "Parece que ya tienes un video de YouTube en reproducción en SmartTube."
              } else {
                "Parece que ya tienes un video en reproducción en la tele."
              },
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.primary,
            )
          }
          val estimated = state.estimatedStatus
          if (estimated != null && estimated.durationMs > 0) {
            Text(
              text = "Iba en ${formatMillis(estimated.positionMs)} de ${formatMillis(estimated.durationMs)}.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Text(
            text = "¿Sigues viendo eso, o vas a enviar algo nuevo?",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onConfirmResume) { Text("Retomar control remoto") }
            TextButton(onClick = onDeclineResume) { Text("Enviar algo nuevo") }
          }
        }
      }
    SendState.CheckingYoutubeApp -> InfoRow("Buscando SmartTube en la tele...")
    is SendState.YoutubeSuccess ->
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
              text = if (state.resumed) {
                "Ya tienes un video de YouTube en reproducción en SmartTube."
              } else {
                "Video de YouTube enviado a SmartTube. Revisa la tele."
              },
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.primary,
            )
          }
          if (!state.durationAvailable) {
            Text(
              text = "No se pudo calcular la duración del video, así que no habrá barra de " +
                "progreso completa — el control remoto de abajo sigue funcionando igual.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    is SendState.YoutubeAppMissing ->
      Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Text(
              text = if (state.downloaderOpened) {
                "SmartTube no está instalada. Se abrió Downloader en la tele y ya está bajando " +
                  "el APK más reciente — en la tele debería pedirte confirmar la instalación en " +
                  "unos segundos. Si no pasa nada, pega esta liga a mano en Downloader:"
              } else {
                "Ni SmartTube ni Downloader están instaladas. Se abrió la ficha de Downloader " +
                  "en la Amazon Appstore — instálala ahí y vuelve a enviar este video."
              },
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.error,
            )
          }
          if (state.downloaderOpened) {
            Text(
              text = state.apkUrl,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { clipboardManager.setText(AnnotatedString(state.apkUrl)) }) {
              Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
              Text("  Copiar enlace")
            }
          }
        }
      }
    SendState.Resolving ->
      InfoRow(
        "Resolviendo el enlace del video... Si es una página web, puede tardar unos segundos " +
          "mientras se busca el archivo real.",
      )
    is SendState.TryingServer -> InfoRow("Probando con ${state.server.label}...")
    is SendState.ChooseServer ->
      Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          val todosFallaron = state.failedServerUrls.size >= state.servers.size
          Text(
            text = when {
              todosFallaron ->
                "Ninguno de los ${state.servers.size} servidores de esta página funcionó. Puede " +
                  "que el sitio proteja el video de otra forma. Prueba con otro enlace, o abre la " +
                  "página en un navegador normal y busca si hay un enlace directo al archivo."
              state.failedServerUrls.isEmpty() ->
                "Esta página tiene varios servidores de video. Elige uno para intentar:"
              else -> "Ese servidor no funcionó. Elige otro para intentar:"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (todosFallaron) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
          )
          if (!todosFallaron) {
            state.servers.forEach { server ->
              val yaFallo = server.url in state.failedServerUrls
              TextButton(enabled = !yaFallo, onClick = { onChooseServer(server) }) {
                Text(if (yaFallo) "${server.label} (ya falló)" else server.label)
              }
            }
          }
        }
      }
    is SendState.Sending -> InfoRow("Enviando a la tele...")
    is SendState.Success ->
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
              text = if (state.resumed) {
                "Ya tienes un video en reproducción en la tele."
              } else {
                "Video enviado. Revisa la tele — debería abrirse en su reproductor."
              },
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.primary,
            )
          }
          if (canChooseAnotherServer) {
            Text(
              text = "¿No se vio ni se escuchó nada en la tele?",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = onBackToServerList) { Text("Elegir otro servidor") }
          }
        }
      }
    SendState.NoTvSelected ->
      Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Text(
              text = "Primero tienes que elegir una tele.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.error,
            )
          }
          TextButton(onClick = onGoToTvSelection) { Text("Ir a elegir tele") }
        }
      }
    SendState.InvalidUrl ->
      InfoRow(
        "Escribe un enlace válido (debe empezar con http:// o https://).",
        isError = true,
      )
    is SendState.Failure ->
      Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Text(
              text = state.friendlyMessage,
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.error,
            )
          }
          Text(
            text = state.detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (canChooseAnotherServer) {
            TextButton(onClick = onBackToServerList) { Text("Elegir otro servidor") }
          }
        }
      }
  }
}

@Composable
private fun InfoRow(text: String, isError: Boolean = false) {
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    if (!isError) {
      CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
    } else {
      Icon(Icons.Filled.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error)
    }
    Text(
      text = text,
      style = MaterialTheme.typography.bodyMedium,
      color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
    )
  }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
fun SendScreenPreview() {
  FireTVCastTheme { SendScreen(initialUrl = "", tvHost = "192.168.1.3") }
}
