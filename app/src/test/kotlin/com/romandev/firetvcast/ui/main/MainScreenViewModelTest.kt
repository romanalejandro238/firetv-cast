package com.romandev.firetvcast.ui.main

import com.romandev.firetvcast.data.AdbClient
import com.romandev.firetvcast.data.AdbDeviceDiscovery
import com.romandev.firetvcast.data.TvHostStore
import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertNull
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
class MainScreenViewModelTest {

  @Before
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun tvHost_initiallyNull_whenNothingStored() = runTest {
    val viewModel = buildViewModel()
    assertNull(viewModel.tvHost.value)
  }

  @Test
  fun tvHost_restoredFromStore() = runTest {
    val store = FakeTvHostStore().apply { set("192.168.1.3") }
    val viewModel = buildViewModel(tvHostStore = store)
    assertEquals("192.168.1.3", viewModel.tvHost.value)
  }

  @Test
  fun discoverTv_noneFound_setsEmptyState() = runTest {
    val viewModel = buildViewModel(discovery = FakeAdbDeviceDiscovery(emptyList()))
    viewModel.discoverTv()
    assertEquals(DiscoveryState.Empty, viewModel.discoveryState.value)
  }

  @Test
  fun discoverTv_found_setsFoundState() = runTest {
    val viewModel = buildViewModel(discovery = FakeAdbDeviceDiscovery(listOf("192.168.1.3")))
    viewModel.discoverTv()
    assertEquals(DiscoveryState.Found(listOf("192.168.1.3")), viewModel.discoveryState.value)
  }

  @Test
  fun selectTvHost_updatesTvHostAndPersistsIt() = runTest {
    val store = FakeTvHostStore()
    val viewModel = buildViewModel(tvHostStore = store)
    viewModel.selectTvHost("192.168.1.3")
    assertEquals("192.168.1.3", viewModel.tvHost.value)
    assertEquals("192.168.1.3", store.get())
  }

  @Test
  fun testAdbConnection_withNoTvSelected_staysIdle() = runTest {
    val viewModel = buildViewModel()
    viewModel.testAdbConnection()
    assertEquals(AdbTestState.Idle, viewModel.adbTestState.value)
  }

  @Test
  fun testAdbConnection_withTvSelected_reportsSuccess() = runTest {
    val viewModel = buildViewModel(adbClient = FakeAdbClient(Result.success("exitCode=0 output=ok")))
    viewModel.selectTvHost("192.168.1.3")
    viewModel.testAdbConnection()
    assertEquals(AdbTestState.Success("exitCode=0 output=ok"), viewModel.adbTestState.value)
  }

  @Test
  fun testAdbConnection_authPending_showsFriendlyAuthMessage() = runTest {
    val viewModel =
      buildViewModel(adbClient = FakeAdbClient(Result.failure(dadb.AdbAuthException("denied", null))))
    viewModel.selectTvHost("192.168.1.3")
    viewModel.testAdbConnection()
    val state = viewModel.adbTestState.value
    check(state is AdbTestState.Failure)
    assertEquals(true, state.friendlyMessage.contains("autorizar"))
  }

  private fun buildViewModel(
    adbClient: AdbClient = FakeAdbClient(Result.success("fake")),
    discovery: AdbDeviceDiscovery = FakeAdbDeviceDiscovery(emptyList()),
    tvHostStore: TvHostStore = FakeTvHostStore(),
  ) = MainScreenViewModel(adbClient, discovery, tvHostStore)
}

private class FakeAdbClient(private val result: Result<String>) : AdbClient {
  override suspend fun testConnection(host: String, port: Int): Result<String> = result
  override suspend fun launchVideo(host: String, mediaUrl: String, port: Int): Result<Unit> =
    Result.success(Unit)
  override suspend fun launchYoutubeVideo(
    host: String,
    videoUrl: String,
    smartTubeApkUrl: String,
    port: Int,
  ): Result<com.romandev.firetvcast.data.YoutubeLaunchOutcome> =
    Result.success(com.romandev.firetvcast.data.YoutubeLaunchOutcome.SENT_TO_SMARTTUBE)
  override suspend fun seekRelative(host: String, amountMs: Long, port: Int): Result<Unit> =
    Result.success(Unit)
  override suspend fun adjustVolume(host: String, up: Boolean, port: Int): Result<Unit> =
    Result.success(Unit)
  override suspend fun togglePlayPause(host: String, port: Int): Result<Unit> =
    Result.success(Unit)
  override suspend fun seekTo(host: String, positionMs: Long, port: Int): Result<Unit> =
    Result.success(Unit)
  override suspend fun getPlaybackStatus(host: String, port: Int): Result<com.romandev.firetvcast.data.PlaybackStatus?> =
    Result.success(null)
  override suspend fun sendMediaKeyEvent(
    host: String,
    keycode: com.romandev.firetvcast.data.MediaKeyCode,
    port: Int,
  ): Result<Unit> = Result.success(Unit)
  override suspend fun getSmartTubePlaybackPosition(
    host: String,
    port: Int,
  ): Result<com.romandev.firetvcast.data.SmartTubePlaybackPosition?> = Result.success(null)
}

private class FakeAdbDeviceDiscovery(private val hosts: List<String>) : AdbDeviceDiscovery {
  override suspend fun discover(port: Int, connectTimeoutMs: Int): List<String> = hosts
}

private class FakeTvHostStore : TvHostStore {
  private var host: String? = null
  override fun get(): String? = host
  override fun set(host: String) {
    this.host = host
  }
}
