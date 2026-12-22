package com.romandev.firetvcast.ui.history

import androidx.lifecycle.ViewModel
import com.romandev.firetvcast.data.SendHistoryStore
import com.romandev.firetvcast.data.SentItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class HistoryScreenViewModel(private val historyStore: SendHistoryStore) : ViewModel() {

  private val _items = MutableStateFlow(historyStore.getAll())
  val items: StateFlow<List<SentItem>> = _items.asStateFlow()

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

  /** Borra solo lo seleccionado — uno, varios, o todos si se usó "Seleccionar todos" primero.
   * Reemplaza el viejo único botón de "borrar todo" de la barra. */
  fun deleteSelected() {
    historyStore.remove(_selectedUrls.value)
    _items.value = historyStore.getAll()
    _selectedUrls.value = emptySet()
    _selectionMode.value = false
  }
}
