package com.romandev.firetvcast.ui.send

import com.romandev.firetvcast.data.AdbClient
import com.romandev.firetvcast.data.MediaProxyController
import com.romandev.firetvcast.data.PageTitleResolver
import com.romandev.firetvcast.data.PlaybackStatus
import com.romandev.firetvcast.data.ResolveOutcome
import com.romandev.firetvcast.data.SendHistoryStore
import com.romandev.firetvcast.data.SentItem
import com.romandev.firetvcast.data.ServerOption
import com.romandev.firetvcast.data.TvHostStore
import com.romandev.firetvcast.data.UrlResolver
import junit.framework.TestCase.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SendScreenViewModelTest {

  // Todo ViewModel que crea un test, para pararle a cada uno el polling de reproducción
  // ([SendScreenViewModel.startStatusPolling]) al terminar — si no, es un `while(isActive)` sin
  // delay real bajo UnconfinedTestDispatcher y el test nunca termina.
  private val createdViewModels = mutableListOf<SendScreenViewModel>()

  @Before
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  /**
   * Como [runTest], pero para con [SendScreenViewModel.onCleared] cualquier polling de
   * reproducción que un test haya arrancado, *dentro* del propio bloque de runTest (no en
   * @After, que llega demasiado tarde): bajo [UnconfinedTestDispatcher], un `while(isActive)` sin
   * cancelar se queda girando sin fin cuando runTest intenta agotar el tiempo virtual pendiente.
   */
  private fun sendScreenTest(testBody: suspend TestScope.() -> Unit) = runTest {
    try {
      testBody()
    } finally {
      createdViewModels.forEach { it.onCleared() }
    }
  }

  @Test
  fun send_withNoTvSelected_setsNoTvSelected() = sendScreenTest {
    val viewModel = buildViewModel()
    viewModel.send("https://example.com/video.mp4")
    assertEquals(SendState.NoTvSelected, viewModel.state.value)
  }

  @Test
  fun send_withInvalidUrl_setsInvalidUrl() = sendScreenTest {
    val viewModel = buildViewModel(tvHostStore = FakeTvHostStore("192.168.1.3"))
    viewModel.send("no es un enlace")
    assertEquals(SendState.InvalidUrl, viewModel.state.value)
  }

  @Test
  fun send_delegatesResolutionToUrlResolverAndSendsResolvedUrlToAdbClient() = sendScreenTest {
    val resolver = FakeUrlResolver()
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      urlResolver = resolver,
      adbClient = FakeAdbClient(Result.success(Unit)),
    )
    viewModel.send("https://example.com/video.mp4")
    assertEquals(SendState.Success("https://example.com/video.mp4"), viewModel.state.value)
    assertEquals(true, resolver.resolveWasCalled)
  }

  @Test
  fun send_pageUrl_resolvesViaResolverAndSendsResolvedUrl() = sendScreenTest {
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      urlResolver = FakeUrlResolver(outcome = ResolveOutcome.Resolved("https://cdn.example.com/real.mp4")),
      adbClient = FakeAdbClient(Result.success(Unit)),
    )
    viewModel.send("https://example.com/watch")
    assertEquals(SendState.Success("https://cdn.example.com/real.mp4"), viewModel.state.value)
  }

  @Test
  fun send_resolverFails_reportsFailure() = sendScreenTest {
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      urlResolver = FakeUrlResolver(outcome = ResolveOutcome.Failed(RuntimeException("no video found"))),
    )
    viewModel.send("https://example.com/watch")
    val state = viewModel.state.value
    check(state is SendState.Failure)
  }

  @Test
  fun send_multipleServersFound_showsFullListToChooseFromTheStart() = sendScreenTest {
    val servers = listOf(
      ServerOption("zilla-networks.com", "https://player.zilla-networks.com/m3u8/abc"),
      ServerOption("voe.sx", "https://voe.sx/e/xyz"),
      ServerOption("mp4upload.com", "https://mp4upload.com/embed-abc.html"),
    )
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      urlResolver = FakeUrlResolver(outcome = ResolveOutcome.Servers(servers)),
    )
    viewModel.send("https://animeflv.example/episodio-1")
    val state = viewModel.state.value
    check(state is SendState.ChooseServer)
    assertEquals(servers, state.servers)
    assertEquals(emptySet<String>(), state.failedServerUrls)
  }

  @Test
  fun send_singleServerFound_triesItAutomaticallyAndSendsOnSuccess() = sendScreenTest {
    val onlyServer = ServerOption("mp4upload.com", "https://mp4upload.com/embed-abc.html")
    val resolver = FakeUrlResolver(
      outcome = ResolveOutcome.Servers(listOf(onlyServer)),
      serverResolveResults = mapOf(onlyServer.url to ResolveOutcome.Resolved("https://cdn.mp4upload.com/real.mp4")),
    )
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      urlResolver = resolver,
      adbClient = FakeAdbClient(Result.success(Unit)),
    )
    viewModel.send("https://animeflv.example/episodio-1")
    assertEquals(SendState.Success("https://cdn.mp4upload.com/real.mp4"), viewModel.state.value)
  }

  @Test
  fun send_singleServerFound_reportsFailureWhenItDoesNotWork() = sendScreenTest {
    val onlyServer = ServerOption("zilla-networks.com", "https://player.zilla-networks.com/m3u8/abc")
    val resolver = FakeUrlResolver(
      outcome = ResolveOutcome.Servers(listOf(onlyServer)),
      serverResolveResults = mapOf(onlyServer.url to ResolveOutcome.Failed(RuntimeException("bloqueado"))),
    )
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      urlResolver = resolver,
    )
    viewModel.send("https://animeflv.example/episodio-1")
    val state = viewModel.state.value
    check(state is SendState.Failure)
  }

  @Test
  fun chooseServer_succeeds_sendsResolvedUrlToAdbClient() = sendScreenTest {
    val servers = listOf(
      ServerOption("zilla-networks.com", "https://player.zilla-networks.com/m3u8/abc"),
      ServerOption("voe.sx", "https://voe.sx/e/xyz"),
    )
    val resolver = FakeUrlResolver(
      outcome = ResolveOutcome.Servers(servers),
      serverResolveResults = mapOf(
        servers[1].url to ResolveOutcome.Resolved("https://cdn.voe.sx/real.m3u8"),
      ),
    )
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      urlResolver = resolver,
      adbClient = FakeAdbClient(Result.success(Unit)),
    )
    viewModel.send("https://animeflv.example/episodio-1")
    viewModel.chooseServer(servers[1])
    assertEquals(SendState.Success("https://cdn.voe.sx/real.m3u8"), viewModel.state.value)
  }

  @Test
  fun chooseServer_fails_keepsListAndMarksItAsFailed() = sendScreenTest {
    val servers = listOf(
      ServerOption("zilla-networks.com", "https://player.zilla-networks.com/m3u8/abc"),
      ServerOption("voe.sx", "https://voe.sx/e/xyz"),
    )
    val resolver = FakeUrlResolver(
      outcome = ResolveOutcome.Servers(servers),
      serverResolveResults = mapOf(
        servers[1].url to ResolveOutcome.Failed(RuntimeException("tampoco")),
      ),
    )
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      urlResolver = resolver,
    )
    viewModel.send("https://animeflv.example/episodio-1")
    viewModel.chooseServer(servers[1])
    val state = viewModel.state.value
    check(state is SendState.ChooseServer)
    assertEquals(setOf(servers[1].url), state.failedServerUrls)
  }

  @Test
  fun backToServerList_afterSuccess_marksAttemptedServerAsFailedAndReshowsList() = sendScreenTest {
    val servers = listOf(
      ServerOption("zilla-networks.com", "https://player.zilla-networks.com/m3u8/abc"),
      ServerOption("voe.sx", "https://voe.sx/e/xyz"),
    )
    val resolver = FakeUrlResolver(
      outcome = ResolveOutcome.Servers(servers),
      serverResolveResults = mapOf(
        servers[0].url to ResolveOutcome.Resolved("https://cdn.zilla.example/real.m3u8"),
      ),
    )
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      urlResolver = resolver,
      adbClient = FakeAdbClient(Result.success(Unit)),
    )
    viewModel.send("https://animeflv.example/episodio-1")
    viewModel.chooseServer(servers[0])
    assertEquals(SendState.Success("https://cdn.zilla.example/real.m3u8"), viewModel.state.value)

    viewModel.backToServerList()

    val state = viewModel.state.value
    check(state is SendState.ChooseServer)
    assertEquals(servers, state.servers)
    assertEquals(setOf(servers[0].url), state.failedServerUrls)
  }

  @Test
  fun canChooseAnotherServer_falseUntilServersAreFound() = sendScreenTest {
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      urlResolver = FakeUrlResolver(outcome = ResolveOutcome.Resolved("https://example.com/video.mp4")),
    )
    assertEquals(false, viewModel.canChooseAnotherServer)
    viewModel.send("https://example.com/watch")
    assertEquals(false, viewModel.canChooseAnotherServer)
  }

  @Test
  fun send_adbAuthPending_showsFriendlyAuthMessage() = sendScreenTest {
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      adbClient = FakeAdbClient(Result.failure(dadb.AdbAuthException("denied", null))),
    )
    viewModel.send("https://example.com/video.mp4")
    val state = viewModel.state.value
    check(state is SendState.Failure)
    assertEquals(true, state.friendlyMessage.contains("autorizar"))
  }

  private fun buildViewModel(
    urlResolver: UrlResolver = FakeUrlResolver(),
    adbClient: AdbClient = FakeAdbClient(Result.success(Unit)),
    tvHostStore: TvHostStore = FakeTvHostStore(host = null),
    historyStore: SendHistoryStore = FakeSendHistoryStore(),
    mediaProxyController: MediaProxyController = FakeMediaProxyController(),
    pageTitleResolver: PageTitleResolver = FakePageTitleResolver(),
  ) = SendScreenViewModel(
    urlResolver,
    adbClient,
    tvHostStore,
    historyStore,
    mediaProxyController,
    pageTitleResolver,
  ).also { createdViewModels += it }
}

private class FakePageTitleResolver(private val title: String? = null) : PageTitleResolver {
  override suspend fun resolve(url: String): String? = title
}

private class FakeMediaProxyController : MediaProxyController {
  override fun buildProxyUrl(mediaUrl: String, referer: String): String = "http://127.0.0.1:8933/proxy"
  override fun stop() = Unit
}

private class FakeSendHistoryStore : SendHistoryStore {
  private val items = mutableListOf<SentItem>()
  override fun getAll(): List<SentItem> = items.toList()
  override fun add(url: String, title: String?) {
    items.add(0, SentItem(url, title, 0L))
  }
  override fun remove(urls: Set<String>) {
    items.removeAll { it.url in urls }
  }
  override fun clear() = items.clear()
}

private class FakeUrlResolver(
  private val outcome: ResolveOutcome? = null,
  private val serverResolveResults: Map<String, ResolveOutcome> = emptyMap(),
) : UrlResolver {
  var resolveWasCalled = false
    private set

  override suspend fun resolve(pageUrl: String): ResolveOutcome {
    resolveWasCalled = true
    return outcome ?: ResolveOutcome.Resolved(pageUrl)
  }

  override suspend fun resolveServer(serverUrl: String): ResolveOutcome =
    serverResolveResults[serverUrl] ?: ResolveOutcome.Resolved(serverUrl)
}

private class FakeAdbClient(private val result: Result<Unit>) : AdbClient {
  override suspend fun testConnection(host: String, port: Int): Result<String> =
    Result.success("fake")

  override suspend fun launchVideo(host: String, mediaUrl: String, port: Int): Result<Unit> =
    result

  override suspend fun seekRelative(host: String, amountMs: Long, port: Int): Result<Unit> =
    result

  override suspend fun adjustVolume(host: String, up: Boolean, port: Int): Result<Unit> =
    result

  override suspend fun togglePlayPause(host: String, port: Int): Result<Unit> =
    result

  override suspend fun seekTo(host: String, positionMs: Long, port: Int): Result<Unit> =
    result

  override suspend fun getPlaybackStatus(host: String, port: Int): Result<PlaybackStatus?> =
    Result.success(null)
}

private class FakeTvHostStore(host: String?) : TvHostStore {
  private var storedHost: String? = host
  override fun get(): String? = storedHost
  override fun set(host: String) {
    storedHost = host
  }
}
