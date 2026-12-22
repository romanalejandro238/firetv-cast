package com.romandev.firetvcast.ui.browser

import androidx.lifecycle.ViewModel
import com.romandev.firetvcast.data.BrowserHistoryStore
import com.romandev.firetvcast.data.VisitedPage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Mismo patrón que `HistoryScreenViewModel` (historial de envíos) — ver
 * [com.romandev.firetvcast.ui.common.SelectableHistoryList], reusada por ambas pantallas. */
class BrowserHistoryScreenViewModel(private val historyStore: BrowserHistoryStore) : ViewModel() {

  private val _items = MutableStateFlow(historyStore.getAll())
  val items: StateFlow<List<VisitedPage>> = _items.asStateFlow()

  private val _selectionMode = MutableStateFlow(false)
  val selectionMode: StateFlow<Boolean> = _selectionMode.asStateFlow()

  private val _selectedUrls = MutableStateFlow<Set<String>>(emptySet())
  val selectedUrls: StateFlow<Set<String>> = _selectedUrls.asStateFlow()

  fun toggleSelectionMode() {
    val enteringSelection = !_selectionMode.value
    _selectionMode.value = enteringSelection
    if (!enteringSelection) _selectedUrls.value = emptySet()
  }

  fun toggleItemSelected(url: String) {
    _selectedUrls.value = _selectedUrls.value.let { current ->
      if (url in current) current - url else current + url
    }
  }

  fun selectAll() {
    _selectedUrls.value = _items.value.map { it.url }.toSet()
  }

  fun deleteSelected() {
    historyStore.remove(_selectedUrls.value)
    _items.value = historyStore.getAll()
    _selectedUrls.value = emptySet()
    _selectionMode.value = false
  }
}
