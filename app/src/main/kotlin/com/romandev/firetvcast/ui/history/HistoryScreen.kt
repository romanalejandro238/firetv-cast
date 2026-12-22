package com.romandev.firetvcast.ui.history

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.romandev.firetvcast.ui.common.SelectableHistoryList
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
  val selectionMode by viewModel.selectionMode.collectAsStateWithLifecycle()
  val selectedUrls by viewModel.selectedUrls.collectAsStateWithLifecycle()
  HistoryScreen(
    items = items,
    selectionMode = selectionMode,
    selectedUrls = selectedUrls,
    onBack = onBack,
    onResend = onResend,
    onToggleSelectionMode = viewModel::toggleSelectionMode,
    onToggleItemSelected = viewModel::toggleItemSelected,
    onSelectAll = viewModel::selectAll,
    onDeleteSelected = viewModel::deleteSelected,
    modifier = modifier,
  )
}

@Composable
internal fun HistoryScreen(
  items: List<SentItem>,
  selectionMode: Boolean = false,
  selectedUrls: Set<String> = emptySet(),
  onBack: () -> Unit = {},
  onResend: (String) -> Unit = {},
  onToggleSelectionMode: () -> Unit = {},
  onToggleItemSelected: (String) -> Unit = {},
  onSelectAll: () -> Unit = {},
  onDeleteSelected: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  SelectableHistoryList(
    items = items,
    idOf = SentItem::url,
    selectionMode = selectionMode,
    selectedIds = selectedUrls,
    title = "Historial",
    onBack = onBack,
    onToggleSelectionMode = onToggleSelectionMode,
    onToggleItemSelected = onToggleItemSelected,
    onSelectAll = onSelectAll,
    onDeleteSelected = onDeleteSelected,
    modifier = modifier,
    emptyContent = {
      Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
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
    },
    itemRow = { item, itemSelectionMode -> HistoryRow(item, itemSelectionMode, onResend) },
  )
}

@Composable
private fun HistoryRow(item: SentItem, selectionMode: Boolean, onResend: (String) -> Unit) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(text = item.title ?: item.url, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
        if (item.title != null) {
          Text(
            text = item.url,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
          )
        }
        Text(
          text = relativeTime(item.sentAtMillis),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      // Oculto en modo selección: la fila completa ya es el objetivo del toque (ver
      // SelectableHistoryList), este botón competiría por el mismo gesto.
      if (!selectionMode) {
        IconButton(onClick = { onResend(item.url) }) {
          Icon(Icons.Filled.Replay, contentDescription = "Reenviar")
        }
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
    HistoryScreen(items = listOf(SentItem("https://example.com/video.mp4", "Video de ejemplo", System.currentTimeMillis())))
  }
}
