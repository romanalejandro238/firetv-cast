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

  fun clear() {
    historyStore.clear()
    _items.value = emptyList()
  }
}
