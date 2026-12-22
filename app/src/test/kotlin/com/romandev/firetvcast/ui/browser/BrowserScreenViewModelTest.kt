package com.romandev.firetvcast.ui.browser

import com.romandev.firetvcast.data.AdblockFilter
import com.romandev.firetvcast.data.BrowserHistoryStore
import com.romandev.firetvcast.data.BrowserTabsStore
import com.romandev.firetvcast.data.PersistedTab
import com.romandev.firetvcast.data.ResolveOutcome
import com.romandev.firetvcast.data.UrlResolver
import com.romandev.firetvcast.data.VisitedPage
import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertNull
import junit.framework.TestCase.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BrowserScreenViewModelTest {

  @Before
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun initialState_withNoPersistedTabs_startsWithOneBlankTab() {
    val viewModel = buildViewModel()
    assertEquals(1, viewModel.tabs.value.size)
    assertEquals(viewModel.tabs.value.first().id, viewModel.activeTabId.value)
  }

  @Test
  fun initialState_restoresPersistedTabs() {
    val tabsStore = FakeBrowserTabsStore(PersistedTab(5L, "https://a.example", "A"))
    val viewModel = buildViewModel(tabsStore = tabsStore)
    assertEquals(listOf("https://a.example"), viewModel.tabs.value.map { it.url })
  }

  @Test
  fun openInNewTab_addsTabAndMakesItActive() {
    val viewModel = buildViewModel()
    val firstTabId = viewModel.activeTabId.value

    viewModel.openInNewTab("https://example.com/video")

    assertEquals(2, viewModel.tabs.value.size)
    assertTrue(viewModel.activeTabId.value != firstTabId)
    assertEquals("https://example.com/video", viewModel.activeTab?.url)
  }

  @Test
  fun closeTab_whenItWasTheOnlyOne_replacesItWithANewBlankTab() = runTest {
    val viewModel = buildViewModel()
    val onlyTabId = viewModel.activeTabId.value!!

    viewModel.closeTab(onlyTabId)

    assertEquals(1, viewModel.tabs.value.size)
    assertTrue(viewModel.tabs.value.first().id != onlyTabId)
  }

  @Test
  fun closeTab_whenItWasNotActive_keepsTheActiveOneUnchanged() {
    val viewModel = buildViewModel()
    val activeId = viewModel.activeTabId.value!!
    viewModel.openInNewTab("https://second.example")
    val secondId = viewModel.activeTabId.value!!
    viewModel.switchTab(activeId)

    viewModel.closeTab(secondId)

    assertEquals(activeId, viewModel.activeTabId.value)
    assertEquals(1, viewModel.tabs.value.size)
  }

  @Test
  fun onPageVisited_recordsToHistory_whenTabIsNotIncognito() = runTest {
    val historyStore = FakeBrowserHistoryStore()
    val viewModel = buildViewModel(historyStore = historyStore)
    val tabId = viewModel.activeTabId.value!!

    viewModel.onPageVisited(tabId, "https://example.com", "Ejemplo")

    assertEquals(listOf("https://example.com"), historyStore.getAll().map { it.url })
  }

  @Test
  fun onPageVisited_doesNotRecordToHistory_whenTabIsIncognito() = runTest {
    val historyStore = FakeBrowserHistoryStore()
    val viewModel = buildViewModel(historyStore = historyStore)
    viewModel.openInNewTab("https://incognito.example", isIncognito = true)
    val tabId = viewModel.activeTabId.value!!

    viewModel.onPageVisited(tabId, "https://incognito.example/page", "Página")

    assertTrue(historyStore.getAll().isEmpty())
  }

  @Test
  fun persistTabs_neverIncludesIncognitoTabs() {
    val tabsStore = FakeBrowserTabsStore()
    val viewModel = buildViewModel(tabsStore = tabsStore)
    viewModel.openInNewTab("https://incognito.example", isIncognito = true)

    assertTrue(tabsStore.getAll().none { it.url == "https://incognito.example" })
  }

  @Test
  fun interceptRequest_returnsNull_whenAdblockDisabled() {
    val adblockFilter = FakeAdblockFilter(enabledByDefault = false, blockedHosts = setOf("ads.example.com"))
    val viewModel = buildViewModel(adblockFilter = adblockFilter)

    assertNull(viewModel.interceptRequest("https://ads.example.com/banner.js"))
  }

  @Test
  fun interceptRequest_blocksKnownAdDomain_whenAdblockEnabled() {
    val adblockFilter = FakeAdblockFilter(enabledByDefault = true, blockedHosts = setOf("ads.example.com"))
    val viewModel = buildViewModel(adblockFilter = adblockFilter)

    assertTrue(viewModel.interceptRequest("https://ads.example.com/banner.js") != null)
    assertNull(viewModel.interceptRequest("https://content.example.com/video.mp4"))
  }

  @Test
  fun onDwellElapsed_whenResolverFindsContent_reportsFound() = runTest {
    val viewModel = buildViewModel(urlResolver = FakeUrlResolver(ResolveOutcome.Resolved("https://cdn.example/video.mp4")))

    viewModel.onDwellElapsed("https://example.com/video-page")

    assertTrue(viewModel.sendDetection.value is SendDetectionState.Found)
  }

  @Test
  fun onDwellElapsed_whenResolverFindsNothing_reportsNotFound() = runTest {
    val viewModel = buildViewModel(urlResolver = FakeUrlResolver(ResolveOutcome.Failed(RuntimeException("sin contenido"))))

    viewModel.onDwellElapsed("https://example.com/not-a-video")

    assertEquals(SendDetectionState.NotFound, viewModel.sendDetection.value)
  }

  @Test
  fun onDwellElapsed_withYoutubeUrl_reportsFoundWithoutCallingResolver() = runTest {
    // UrlResolver no expone un archivo directo sniffeable para YouTube: si onDwellElapsed lo
    // llamara para esta URL, terminaría en Failed/NotFound pese a que sí hay contenido que mandar
    // - bug real encontrado por Roman en vivo. FakeUrlResolver cuenta sus llamadas para probar que
    // el atajo de isYoutubeUrl de verdad evita invocarlo, no solo que el resultado final coincida.
    val resolver = FakeUrlResolver(ResolveOutcome.Failed(RuntimeException("no debería llamarse")))
    val viewModel = buildViewModel(urlResolver = resolver)

    viewModel.onDwellElapsed("https://www.youtube.com/watch?v=dQw4w9WgXcQ")

    val state = viewModel.sendDetection.value
    check(state is SendDetectionState.Found)
    assertEquals(ResolveOutcome.Youtube("https://www.youtube.com/watch?v=dQw4w9WgXcQ"), state.outcome)
    assertEquals(0, resolver.resolveCallCount)
  }

  @Test
  fun onUrlChanged_resetsDetectionBackToIdle() = runTest {
    val viewModel = buildViewModel(urlResolver = FakeUrlResolver(ResolveOutcome.Resolved("https://cdn.example/video.mp4")))
    val tabId = viewModel.activeTabId.value!!
    viewModel.onDwellElapsed("https://example.com/video-page")
    assertTrue(viewModel.sendDetection.value is SendDetectionState.Found)

    viewModel.onUrlChanged(tabId, "https://example.com/other-page")

    assertEquals(SendDetectionState.Idle, viewModel.sendDetection.value)
  }

  private fun buildViewModel(
    historyStore: BrowserHistoryStore = FakeBrowserHistoryStore(),
    tabsStore: BrowserTabsStore = FakeBrowserTabsStore(),
    adblockFilter: AdblockFilter = FakeAdblockFilter(),
    urlResolver: UrlResolver = FakeUrlResolver(ResolveOutcome.Failed(RuntimeException("sin configurar"))),
  ) = BrowserScreenViewModel(historyStore, tabsStore, adblockFilter, urlResolver)
}

private class FakeUrlResolver(private val outcome: ResolveOutcome) : UrlResolver {
  var resolveCallCount = 0
    private set
  override suspend fun resolve(pageUrl: String): ResolveOutcome {
    resolveCallCount++
    return outcome
  }
  override suspend fun resolveServer(serverUrl: String): ResolveOutcome = outcome
}

private class FakeBrowserHistoryStore : BrowserHistoryStore {
  private val items = mutableListOf<VisitedPage>()
  override fun getAll(): List<VisitedPage> = items.toList()
  override fun add(url: String, title: String?) {
    items.add(0, VisitedPage(url, title, 0L))
  }
  override fun remove(urls: Set<String>) {
    items.removeAll { it.url in urls }
  }
  override fun clear() = items.clear()
}

private class FakeBrowserTabsStore(vararg initialTabs: PersistedTab) : BrowserTabsStore {
  private var tabs = initialTabs.toList()
  override fun getAll(): List<PersistedTab> = tabs
  override fun saveAll(tabs: List<PersistedTab>) {
    this.tabs = tabs
  }
}

private class FakeAdblockFilter(
  enabledByDefault: Boolean = true,
  private val blockedHosts: Set<String> = emptySet(),
) : AdblockFilter {
  private val _enabled = kotlinx.coroutines.flow.MutableStateFlow(enabledByDefault)
  override val enabled: kotlinx.coroutines.flow.StateFlow<Boolean> = _enabled

  override fun setEnabled(value: Boolean) {
    _enabled.value = value
  }

  // Extracción de host manual (no `android.net.Uri`, que en un test JVM puro sin Robolectric no
  // hace falta arriesgar): quita el esquema, se queda con lo que hay antes de la primera "/".
  override fun isBlocked(url: String): Boolean =
    url.substringAfter("://").substringBefore("/") in blockedHosts

  override fun blockedResponse(): android.webkit.WebResourceResponse =
    android.webkit.WebResourceResponse("text/plain", "UTF-8", java.io.ByteArrayInputStream(ByteArray(0)))
}
