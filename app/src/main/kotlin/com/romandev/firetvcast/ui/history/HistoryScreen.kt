package com.romandev.firetvcast.ui.history

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Card
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.romandev.firetvcast.data.DefaultSendHistoryStore
import com.romandev.firetvcast.data.SentItem
import com.romandev.firetvcast.ui.theme.FireTVCastTheme

@Composable
fun HistoryScreen(
  onBack: () -> Unit,
  onResend: (String) -> Unit,
  modifier: Modifier = Modifier,
  viewModel: HistoryScreenViewModel = run {
    val context = LocalContext.current.applicationContext
    viewModel { HistoryScreenViewModel(DefaultSendHistoryStore(context)) }
  },
) {
  val items by viewModel.items.collectAsStateWithLifecycle()
  HistoryScreen(
    items = items,
    onBack = onBack,
    onResend = onResend,
    onClear = viewModel::clear,
    modifier = modifier,
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HistoryScreen(
  items: List<SentItem>,
  onBack: () -> Unit = {},
  onResend: (String) -> Unit = {},
  onClear: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  Scaffold(
    modifier = modifier,
    topBar = {
      CenterAlignedTopAppBar(
        title = { Text("Historial") },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
          }
        },
        actions = {
          if (items.isNotEmpty()) {
            IconButton(onClick = onClear) {
              Icon(Icons.Filled.DeleteOutline, contentDescription = "Borrar historial")
            }
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = MaterialTheme.colorScheme.primaryContainer,
          titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
          navigationIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
          actionIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
      )
    },
  ) { innerPadding ->
    if (items.isEmpty()) {
      Column(
        modifier = Modifier.padding(innerPadding).padding(32.dp).fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Icon(
          Icons.Filled.History,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(bottom = 8.dp),
        )
        Text(
          text = "Todavía no has enviado nada a la tele.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    } else {
      LazyColumn(
        modifier = Modifier.padding(innerPadding).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        items(items) { item -> HistoryRow(item, onResend) }
      }
    }
  }
}

@Composable
private fun HistoryRow(item: SentItem, onResend: (String) -> Unit) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(text = item.url, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
        Text(
          text = relativeTime(item.sentAtMillis),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      IconButton(onClick = { onResend(item.url) }) {
        Icon(Icons.Filled.Replay, contentDescription = "Reenviar")
      }
    }
  }
}

private fun relativeTime(millis: Long): String =
  DateUtils.getRelativeTimeSpanString(millis, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

@Preview(showBackground = true, showSystemUi = true)
@Composable
fun HistoryScreenPreview() {
  FireTVCastTheme {
    HistoryScreen(items = listOf(SentItem("https://example.com/video.mp4", System.currentTimeMillis())))
  }
}
