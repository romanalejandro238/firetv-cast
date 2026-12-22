package com.romandev.firetvcast.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Lista con modo de selección (uno/varios/todos) reusada por [com.romandev.firetvcast.ui.history.HistoryScreen]
 * (historial de envíos) y [com.romandev.firetvcast.ui.browser.BrowserHistoryScreen] (historial de
 * navegación) para que ambas sientan igual — misma estética Material3 que el resto de la app
 * (`primaryContainer` en modo normal, `secondaryContainer` en modo de selección para distinguirlo
 * de un vistazo). A propósito usa un botón "Seleccionar" en la barra en vez de depender de
 * long-press: así el botón de acción propio de cada fila (ej. "Reenviar") no compite por el mismo
 * gesto.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> SelectableHistoryList(
  items: List<T>,
  idOf: (T) -> String,
  selectionMode: Boolean,
  selectedIds: Set<String>,
  title: String,
  onBack: () -> Unit,
  onToggleSelectionMode: () -> Unit,
  onToggleItemSelected: (String) -> Unit,
  onSelectAll: () -> Unit,
  onDeleteSelected: () -> Unit,
  modifier: Modifier = Modifier,
  emptyContent: @Composable () -> Unit,
  itemRow: @Composable (item: T, selectionMode: Boolean) -> Unit,
) {
  Scaffold(
    modifier = modifier,
    topBar = {
      if (selectionMode) {
        CenterAlignedTopAppBar(
          title = { Text("${selectedIds.size} seleccionados") },
          navigationIcon = {
            IconButton(onClick = onToggleSelectionMode) {
              Icon(Icons.Filled.Close, contentDescription = "Cancelar selección")
            }
          },
          actions = {
            IconButton(onClick = onSelectAll) {
              Icon(Icons.Filled.SelectAll, contentDescription = "Seleccionar todos")
            }
            IconButton(enabled = selectedIds.isNotEmpty(), onClick = onDeleteSelected) {
              Icon(Icons.Filled.DeleteOutline, contentDescription = "Borrar seleccionados")
            }
          },
          colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            titleContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            navigationIconContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            actionIconContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
          ),
        )
      } else {
        CenterAlignedTopAppBar(
          title = { Text(title) },
          navigationIcon = {
            IconButton(onClick = onBack) {
              Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
            }
          },
          actions = {
            if (items.isNotEmpty()) {
              IconButton(onClick = onToggleSelectionMode) {
                Icon(Icons.Filled.Checklist, contentDescription = "Seleccionar")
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
      }
    },
  ) { innerPadding ->
    if (items.isEmpty()) {
      Box(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
        Column(modifier = Modifier.padding(32.dp).fillMaxWidth()) { emptyContent() }
      }
    } else {
      LazyColumn(
        modifier = Modifier.padding(innerPadding).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        items(items, key = idOf) { item ->
          val id = idOf(item)
          val isSelected = id in selectedIds
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .let { if (selectionMode) it.clickable { onToggleItemSelected(id) } else it },
            verticalAlignment = Alignment.CenterVertically,
          ) {
            if (selectionMode) {
              Checkbox(checked = isSelected, onCheckedChange = { onToggleItemSelected(id) })
            }
            Box(modifier = Modifier.weight(1f)) { itemRow(item, selectionMode) }
          }
        }
      }
    }
  }
}
