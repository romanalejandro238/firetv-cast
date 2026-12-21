package com.romandev.firetvcast.ui.send

import com.romandev.firetvcast.data.AdbClient
import com.romandev.firetvcast.data.TvHostStore
import com.romandev.firetvcast.data.UrlResolver
import junit.framework.TestCase.assertEquals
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
class SendScreenViewModelTest {

  @Before
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun send_withNoTvSelected_setsNoTvSelected() = runTest {
    val viewModel = buildViewModel()
    viewModel.send("https://example.com/video.mp4")
    assertEquals(SendState.NoTvSelected, viewModel.state.value)
  }

  @Test
  fun send_withInvalidUrl_setsInvalidUrl() = runTest {
    val viewModel = buildViewModel(tvHostStore = FakeTvHostStore("192.168.1.3"))
    viewModel.send("no es un enlace")
    assertEquals(SendState.InvalidUrl, viewModel.state.value)
  }

  @Test
  fun send_delegatesResolutionToUrlResolverAndSendsResolvedUrlToAdbClient() = runTest {
    val resolver = FakeUrlResolver()
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      urlResolver = resolver,
      adbClient = FakeAdbClient(Result.success(Unit)),
    )
    viewModel.send("https://example.com/video.mp4")
    assertEquals(SendState.Success("https://example.com/video.mp4"), viewModel.state.value)
    assertEquals(true, resolver.wasCalled)
  }

  @Test
  fun send_pageUrl_resolvesViaResolverAndSendsResolvedUrl() = runTest {
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      urlResolver = FakeUrlResolver(resolved = Result.success("https://cdn.example.com/real.mp4")),
      adbClient = FakeAdbClient(Result.success(Unit)),
    )
    viewModel.send("https://example.com/watch")
    assertEquals(SendState.Success("https://cdn.example.com/real.mp4"), viewModel.state.value)
  }

  @Test
  fun send_resolverFails_reportsFailure() = runTest {
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      urlResolver = FakeUrlResolver(resolved = Result.failure(RuntimeException("no video found"))),
    )
    viewModel.send("https://example.com/watch")
    val state = viewModel.state.value
    check(state is SendState.Failure)
  }

  @Test
  fun send_adbAuthPending_showsFriendlyAuthMessage() = runTest {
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
  ) = SendScreenViewModel(urlResolver, adbClient, tvHostStore)
}

private class FakeUrlResolver(private val resolved: Result<String>? = null) : UrlResolver {
  var wasCalled = false
    private set

  override suspend fun resolveDirectMediaUrl(pageUrl: String): Result<String> {
    wasCalled = true
    return resolved ?: Result.success(pageUrl)
  }
}

private class FakeAdbClient(private val result: Result<Unit>) : AdbClient {
  override suspend fun testConnection(host: String, port: Int): Result<String> =
    Result.success("fake")

  override suspend fun launchVideo(host: String, mediaUrl: String, port: Int): Result<Unit> =
    result
}

private class FakeTvHostStore(host: String?) : TvHostStore {
  private var storedHost: String? = host
  override fun get(): String? = storedHost
  override fun set(host: String) {
    storedHost = host
  }
}
