package com.romandev.firetvcast.ui.browser

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Public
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
import com.romandev.firetvcast.data.DefaultBrowserHistoryStore
import com.romandev.firetvcast.data.VisitedPage
import com.romandev.firetvcast.ui.common.SelectableHistoryList
import com.romandev.firetvcast.ui.theme.FireTVCastTheme

@Composable
fun BrowserHistoryScreen(
  onBack: () -> Unit,
  onOpenPage: (String) -> Unit,
  modifier: Modifier = Modifier,
  viewModel: BrowserHistoryScreenViewModel = run {
    val context = LocalContext.current.applicationContext
    viewModel { BrowserHistoryScreenViewModel(DefaultBrowserHistoryStore(context)) }
  },
) {
  val items by viewModel.items.collectAsStateWithLifecycle()
  val selectionMode by viewModel.selectionMode.collectAsStateWithLifecycle()
  val selectedUrls by viewModel.selectedUrls.collectAsStateWithLifecycle()
  BrowserHistoryScreen(
    items = items,
    selectionMode = selectionMode,
    selectedUrls = selectedUrls,
    onBack = onBack,
    onOpenPage = onOpenPage,
    onToggleSelectionMode = viewModel::toggleSelectionMode,
    onToggleItemSelected = viewModel::toggleItemSelected,
    onSelectAll = viewModel::selectAll,
    onDeleteSelected = viewModel::deleteSelected,
    modifier = modifier,
  )
}

@Composable
internal fun BrowserHistoryScreen(
  items: List<VisitedPage>,
  selectionMode: Boolean = false,
  selectedUrls: Set<String> = emptySet(),
  onBack: () -> Unit = {},
  onOpenPage: (String) -> Unit = {},
  onToggleSelectionMode: () -> Unit = {},
  onToggleItemSelected: (String) -> Unit = {},
  onSelectAll: () -> Unit = {},
  onDeleteSelected: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  SelectableHistoryList(
    items = items,
    idOf = VisitedPage::url,
    selectionMode = selectionMode,
    selectedIds = selectedUrls,
    title = "Historial de navegación",
    onBack = onBack,
    onToggleSelectionMode = onToggleSelectionMode,
    onToggleItemSelected = onToggleItemSelected,
    onSelectAll = onSelectAll,
    onDeleteSelected = onDeleteSelected,
    modifier = modifier,
    emptyContent = {
      Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Icon(
          Icons.Filled.Public,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(bottom = 8.dp),
        )
        Text(
          text = "Todavía no has visitado nada en el navegador.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    },
    itemRow = { item, itemSelectionMode -> VisitedPageRow(item, itemSelectionMode, onOpenPage) },
  )
}

@Composable
private fun VisitedPageRow(item: VisitedPage, selectionMode: Boolean, onOpenPage: (String) -> Unit) {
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
          text = relativeTime(item.visitedAtMillis),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      if (!selectionMode) {
        IconButton(onClick = { onOpenPage(item.url) }) {
          Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Reabrir en el navegador")
        }
      }
    }
  }
}

private fun relativeTime(millis: Long): String =
  DateUtils.getRelativeTimeSpanString(millis, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

@Preview(showBackground = true, showSystemUi = true)
@Composable
fun BrowserHistoryScreenPreview() {
  FireTVCastTheme {
    BrowserHistoryScreen(items = listOf(VisitedPage("https://example.com", "Ejemplo", System.currentTimeMillis())))
  }
}
