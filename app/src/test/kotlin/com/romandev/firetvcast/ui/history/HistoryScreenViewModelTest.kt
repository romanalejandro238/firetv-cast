package com.romandev.firetvcast.ui.history

import com.romandev.firetvcast.data.SendHistoryStore
import com.romandev.firetvcast.data.SentItem
import junit.framework.TestCase.assertEquals
import org.junit.Test

class HistoryScreenViewModelTest {

  @Test
  fun initialState_loadsItemsFromStore_notInSelectionMode() {
    val store = FakeSendHistoryStore(SentItem("https://a.example", "A", 1L))
    val viewModel = HistoryScreenViewModel(store)
    assertEquals(listOf(SentItem("https://a.example", "A", 1L)), viewModel.items.value)
    assertEquals(false, viewModel.selectionMode.value)
    assertEquals(emptySet<String>(), viewModel.selectedUrls.value)
  }

  @Test
  fun toggleSelectionMode_offAgain_clearsSelection() {
    val viewModel = HistoryScreenViewModel(FakeSendHistoryStore(SentItem("https://a.example", null, 1L)))
    viewModel.toggleSelectionMode()
    viewModel.toggleItemSelected("https://a.example")
    assertEquals(setOf("https://a.example"), viewModel.selectedUrls.value)

    viewModel.toggleSelectionMode()

    assertEquals(false, viewModel.selectionMode.value)
    assertEquals(emptySet<String>(), viewModel.selectedUrls.value)
  }

  @Test
  fun deleteSelected_removesOnlyChosenItems_keepsTheRest() {
    val store = FakeSendHistoryStore(
      SentItem("https://a.example", "A", 3L),
      SentItem("https://b.example", "B", 2L),
      SentItem("https://c.example", "C", 1L),
    )
    val viewModel = HistoryScreenViewModel(store)
    viewModel.toggleSelectionMode()
    viewModel.toggleItemSelected("https://a.example")
    viewModel.toggleItemSelected("https://c.example")

    viewModel.deleteSelected()

    assertEquals(listOf("https://b.example"), viewModel.items.value.map { it.url })
    assertEquals(false, viewModel.selectionMode.value)
    assertEquals(emptySet<String>(), viewModel.selectedUrls.value)
  }

  @Test
  fun selectAll_thenDeleteSelected_clearsEverything() {
    val store = FakeSendHistoryStore(
      SentItem("https://a.example", "A", 2L),
      SentItem("https://b.example", "B", 1L),
    )
    val viewModel = HistoryScreenViewModel(store)
    viewModel.toggleSelectionMode()

    viewModel.selectAll()
    assertEquals(setOf("https://a.example", "https://b.example"), viewModel.selectedUrls.value)

    viewModel.deleteSelected()
    assertEquals(emptyList<SentItem>(), viewModel.items.value)
  }
}

private class FakeSendHistoryStore(vararg initialItems: SentItem) : SendHistoryStore {
  private val items = initialItems.toMutableList()
  override fun getAll(): List<SentItem> = items.toList()
  override fun add(url: String, title: String?) {
    items.add(0, SentItem(url, title, 0L))
  }
  override fun remove(urls: Set<String>) {
    items.removeAll { it.url in urls }
  }
  override fun clear() = items.clear()
}
