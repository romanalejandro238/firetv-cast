package com.romandev.firetvcast.ui.send

import com.romandev.firetvcast.data.AdbClient
import com.romandev.firetvcast.data.MediaKeyCode
import com.romandev.firetvcast.data.MediaProxyController
import com.romandev.firetvcast.data.PageTitleResolver
import com.romandev.firetvcast.data.PlaybackCheckpoint
import com.romandev.firetvcast.data.PlaybackCheckpointStore
import com.romandev.firetvcast.data.PlaybackStatus
import com.romandev.firetvcast.data.ReceiverInstallOutcome
import com.romandev.firetvcast.data.ResolveOutcome
import com.romandev.firetvcast.data.SendHistoryStore
import com.romandev.firetvcast.data.SentItem
import com.romandev.firetvcast.data.ServerOption
import com.romandev.firetvcast.data.SmartTubePlaybackPosition
import com.romandev.firetvcast.data.SmartTubeReleaseResolver
import com.romandev.firetvcast.data.TvHostStore
import com.romandev.firetvcast.data.UrlResolver
import com.romandev.firetvcast.data.YoutubeDurationResolver
import com.romandev.firetvcast.data.YoutubeLaunchOutcome
import com.romandev.firetvcast.data.YoutubeWatchProgressSyncer
import junit.framework.TestCase.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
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

  @Test
  fun send_youtubeWatchUrl_doesNotUseUrlResolverAndSendsToSmartTube() = sendScreenTest {
    val resolver = FakeUrlResolver()
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      urlResolver = resolver,
    )
    viewModel.send("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
    assertEquals(
      SendState.YoutubeSuccess("https://www.youtube.com/watch?v=dQw4w9WgXcQ", durationAvailable = true),
      viewModel.state.value,
    )
    assertEquals(false, resolver.resolveWasCalled)
  }

  @Test
  fun send_youtuBeShortUrl_isDetectedAsYoutube() = sendScreenTest {
    val viewModel = buildViewModel(tvHostStore = FakeTvHostStore("192.168.1.3"))
    viewModel.send("https://youtu.be/dQw4w9WgXcQ")
    val state = viewModel.state.value
    check(state is SendState.YoutubeSuccess)
  }

  @Test
  fun send_youtubeUrl_smartTubeNotInstalled_opensDownloaderWithResolvedApkUrl() = sendScreenTest {
    val adbClient = FakeAdbClient(
      youtubeLaunchResult = Result.success(YoutubeLaunchOutcome.OPENED_DOWNLOADER),
    )
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      adbClient = adbClient,
      smartTubeReleaseResolver = FakeSmartTubeReleaseResolver("https://example.com/smarttube_stable.apk"),
    )
    viewModel.send("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
    assertEquals(
      SendState.YoutubeAppMissing("https://example.com/smarttube_stable.apk", downloaderOpened = true),
      viewModel.state.value,
    )
    assertEquals("https://example.com/smarttube_stable.apk", adbClient.lastSmartTubeApkUrl)
  }

  @Test
  fun send_youtubeUrl_neitherSmartTubeNorDownloaderInstalled_opensAppstoreForDownloader() = sendScreenTest {
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      adbClient = FakeAdbClient(
        youtubeLaunchResult = Result.success(YoutubeLaunchOutcome.OPENED_APPSTORE_FOR_DOWNLOADER),
      ),
      smartTubeReleaseResolver = FakeSmartTubeReleaseResolver("https://example.com/smarttube_stable.apk"),
    )
    viewModel.send("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
    assertEquals(
      SendState.YoutubeAppMissing("https://example.com/smarttube_stable.apk", downloaderOpened = false),
      viewModel.state.value,
    )
  }

  @Test
  fun send_lookalikeDomain_isNotTreatedAsYoutubeAndUsesUrlResolver() = sendScreenTest {
    val resolver = FakeUrlResolver()
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      urlResolver = resolver,
      adbClient = FakeAdbClient(Result.success(Unit)),
    )
    viewModel.send("https://notyoutube.com/watch")
    assertEquals(true, resolver.resolveWasCalled)
  }

  @Test
  fun send_youtubeUrl_durationResolutionFails_marksDurationUnavailableInsteadOfFailing() = sendScreenTest {
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      youtubeDurationResolver = FakeYoutubeDurationResolver(durationMs = null),
    )
    viewModel.send("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
    assertEquals(
      SendState.YoutubeSuccess("https://www.youtube.com/watch?v=dQw4w9WgXcQ", durationAvailable = false),
      viewModel.state.value,
    )
  }

  @Test
  fun send_youtubeUrl_playbackStatus_combinesPolledPositionWithResolvedDuration() = sendScreenTest {
    val adbClient = FakeAdbClient(
      smartTubePlaybackPositionResult = Result.success(
        SmartTubePlaybackPosition(positionMs = 15_000L, bufferedPositionMs = 20_000L, isPlaying = true),
      ),
    )
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      adbClient = adbClient,
      youtubeDurationResolver = FakeYoutubeDurationResolver(durationMs = 213_000L),
    )
    viewModel.send("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
    assertEquals(
      PlaybackStatus(positionMs = 15_000L, durationMs = 213_000L, isPlaying = true, bufferedPositionMs = 20_000L),
      viewModel.playbackStatus.value,
    )
  }

  @Test
  fun send_youtubeUrl_playbackStatus_extrapolatesPositionWhileRawValueStaysStale() = sendScreenTest {
    // dumpsys media_session solo actualiza position= en eventos reales (play/pausa/seek), no en
    // cada consulta nuestra - FakeAdbClient devuelve el mismo valor crudo en cada sondeo a
    // propósito, para probar que la barra avanza localmente en vez de quedarse congelada (bug
    // real reportado por Roman en vivo: la duración total se veía bien, pero la barra no se movía).
    val adbClient = FakeAdbClient(
      smartTubePlaybackPositionResult = Result.success(
        SmartTubePlaybackPosition(positionMs = 15_000L, bufferedPositionMs = 20_000L, isPlaying = true),
      ),
    )
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      adbClient = adbClient,
      youtubeDurationResolver = FakeYoutubeDurationResolver(durationMs = 213_000L),
      // La extrapolación ahora usa el reloj de pared real, no un conteo de sondeos - se ata al
      // reloj virtual del propio TestScope para que avance junto con advanceTimeBy.
      nowMs = { currentTime },
    )
    viewModel.send("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
    assertEquals(15_000L, viewModel.playbackStatus.value?.positionMs)

    advanceTimeBy(1_000L)
    runCurrent()
    assertEquals(16_000L, viewModel.playbackStatus.value?.positionMs)

    advanceTimeBy(1_000L)
    runCurrent()
    assertEquals(17_000L, viewModel.playbackStatus.value?.positionMs)
  }

  @Test
  fun init_withTvSelectedAndReceiverAlreadyPlaying_showsResumedRemoteControl() = sendScreenTest {
    // Cerrar y reabrir la app sin haber enviado nada en esta pantalla, pero con un video ya
    // reproduciendose en el receptor propio desde un envio anterior: al entrar a Enviar, debe
    // caer directo en el control remoto en vez del formulario.
    val adbClient = FakeAdbClient(
      playbackStatusResult = Result.success(
        PlaybackStatus(positionMs = 30_000L, durationMs = 120_000L, isPlaying = true, bufferedPositionMs = 40_000L),
      ),
    )
    val viewModel = buildViewModel(tvHostStore = FakeTvHostStore("192.168.1.3"), adbClient = adbClient)
    // No se actúa solo sobre la tele: primero se pregunta (ver confirmResume/declineResume más
    // abajo) — Roman pidió esto tras un bug real donde la resolución automática reenvió un video
    // ya terminado en vez de reconocer que había terminado.
    assertEquals(
      SendState.ConfirmResume(
        isYoutube = false,
        estimatedStatus = PlaybackStatus(positionMs = 30_000L, durationMs = 120_000L, isPlaying = true, bufferedPositionMs = 40_000L),
      ),
      viewModel.state.value,
    )
    assertEquals(null, viewModel.playbackStatus.value)

    viewModel.confirmResume()

    assertEquals(SendState.Success(mediaUrl = "", resumed = true), viewModel.state.value)
    assertEquals(
      PlaybackStatus(positionMs = 30_000L, durationMs = 120_000L, isPlaying = true, bufferedPositionMs = 40_000L),
      viewModel.playbackStatus.value,
    )
  }

  @Test
  fun init_withTvSelectedAndReceiverAlreadyPlaying_declineResume_staysIdleAndClearsCheckpoint() = sendScreenTest {
    val checkpointStore = FakePlaybackCheckpointStore(
      initial = PlaybackCheckpoint(positionMs = 1_000L, durationMs = 2_000L, isPlaying = true, wallClockMs = 0L),
    )
    val adbClient = FakeAdbClient(
      playbackStatusResult = Result.success(
        PlaybackStatus(positionMs = 30_000L, durationMs = 120_000L, isPlaying = true, bufferedPositionMs = 40_000L),
      ),
    )
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      adbClient = adbClient,
      playbackCheckpointStore = checkpointStore,
    )

    viewModel.declineResume()

    assertEquals(SendState.Idle, viewModel.state.value)
    assertEquals(null, viewModel.playbackStatus.value)
    assertEquals(null, checkpointStore.get())
  }

  @Test
  fun init_withTvSelectedAndSmartTubeAlreadyPlaying_showsResumedYoutubeRemoteControl() = sendScreenTest {
    val adbClient = FakeAdbClient(
      smartTubePlaybackPositionResult = Result.success(
        SmartTubePlaybackPosition(positionMs = 15_000L, bufferedPositionMs = 20_000L, isPlaying = true),
      ),
    )
    val viewModel = buildViewModel(tvHostStore = FakeTvHostStore("192.168.1.3"), adbClient = adbClient)
    assertEquals(true, (viewModel.state.value as? SendState.ConfirmResume)?.isYoutube)
    assertEquals(null, viewModel.playbackStatus.value)

    viewModel.confirmResume()

    assertEquals(
      SendState.YoutubeSuccess(videoUrl = "", durationAvailable = false, resumed = true),
      viewModel.state.value,
    )
    assertEquals(15_000L, viewModel.playbackStatus.value?.positionMs)
  }

  @Test
  fun init_withTvSelectedAndSmartTubeAlreadyPlaying_recoversDurationFromLastYoutubeUrlInHistory() = sendScreenTest {
    // SmartTube no dice que URL esta reproduciendo, pero el historial de envios (persistido en
    // disco, sobrevive a cerrar la app) si recuerda la ultima que esta misma app mando con exito
    // - se usa para recalcular la duracion real, igual que lo haria un envio nuevo.
    val historyStore = FakeSendHistoryStore().apply { add("https://www.youtube.com/watch?v=dQw4w9WgXcQ", "titulo") }
    val adbClient = FakeAdbClient(
      smartTubePlaybackPositionResult = Result.success(
        SmartTubePlaybackPosition(positionMs = 15_000L, bufferedPositionMs = 20_000L, isPlaying = true),
      ),
    )
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      adbClient = adbClient,
      historyStore = historyStore,
      youtubeDurationResolver = FakeYoutubeDurationResolver(durationMs = 213_000L),
    )
    viewModel.confirmResume()
    assertEquals(
      SendState.YoutubeSuccess(
        videoUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
        durationAvailable = true,
        resumed = true,
      ),
      viewModel.state.value,
    )
    assertEquals(213_000L, viewModel.playbackStatus.value?.durationMs)
  }

  @Test
  fun onCleared_withSmartTubeVideoLeftPartway_syncsThatPositionAsNotFinished() = sendScreenTest {
    val historyStore = FakeSendHistoryStore().apply { add("https://www.youtube.com/watch?v=dQw4w9WgXcQ", "titulo") }
    val adbClient = FakeAdbClient(
      smartTubePlaybackPositionResult = Result.success(
        SmartTubePlaybackPosition(positionMs = 60_000L, bufferedPositionMs = 70_000L, isPlaying = true),
      ),
    )
    val syncer = FakeYoutubeWatchProgressSyncer()
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      adbClient = adbClient,
      historyStore = historyStore,
      youtubeDurationResolver = FakeYoutubeDurationResolver(durationMs = 213_000L),
      youtubeWatchProgressSyncer = syncer,
    )
    viewModel.confirmResume()

    viewModel.onCleared()

    assertEquals(
      listOf(
        FakeYoutubeWatchProgressSyncer.Call(
          videoUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
          positionMs = 60_000L,
          durationMs = 213_000L,
          finished = false,
        ),
      ),
      syncer.calls,
    )
  }

  @Test
  fun smartTubePolling_detectsVideoReachedTheEnd_syncsItAsFinishedWithoutLeavingTheScreen() = sendScreenTest {
    // Caso real reportado por Roman: vio un video completo con SmartTube sin cerrar la app ni
    // salir de esta pantalla, y no se homologó -- onCleared/send nunca se llamaron, así que hacía
    // falta detectarlo desde el propio sondeo (ver [SendScreenViewModel.maybeSyncFinishedSmartTubeVideo]).
    val historyStore = FakeSendHistoryStore().apply { add("https://www.youtube.com/watch?v=dQw4w9WgXcQ", "titulo") }
    val adbClient = FakeAdbClient(
      smartTubePlaybackPositionResult = Result.success(
        SmartTubePlaybackPosition(positionMs = 211_000L, bufferedPositionMs = 213_000L, isPlaying = true),
      ),
    )
    val syncer = FakeYoutubeWatchProgressSyncer()
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      adbClient = adbClient,
      historyStore = historyStore,
      youtubeDurationResolver = FakeYoutubeDurationResolver(durationMs = 213_000L),
      youtubeWatchProgressSyncer = syncer,
    )

    viewModel.confirmResume()

    assertEquals(true, syncer.calls.single().finished)
  }

  @Test
  fun smartTubePolling_sessionDisappearsRightAfterFinishing_keepsLastKnownStatusInsteadOfGoingBlank() = sendScreenTest {
    // Bug real reportado por Roman: tras terminar un video con SmartTube, la pantalla volvía a
    // verse en 0:00/--:--, como si nunca se hubiera mandado nada. SmartTube cierra su reproductor
    // solo al terminar, así que dumpsys media_session deja de reportar cualquier sesión -- el
    // sondeo tomaba ese `null` tal cual y borraba playbackStatus con él.
    val historyStore = FakeSendHistoryStore().apply { add("https://www.youtube.com/watch?v=dQw4w9WgXcQ", "titulo") }
    val nearTheEnd = Result.success(
      SmartTubePlaybackPosition(positionMs = 211_000L, bufferedPositionMs = 213_000L, isPlaying = true),
    )
    val adbClient = FakeAdbClient(
      // Índice 0: consulta de checkAlreadyPlaying (init). Índice 1: primer tick del sondeo tras
      // confirmResume (detecta "terminado" y homologa). Índice 2: siguiente tick, ya sin sesión.
      smartTubePlaybackPositionResults = listOf(nearTheEnd, nearTheEnd, Result.success(null)),
    )
    val syncer = FakeYoutubeWatchProgressSyncer()
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      adbClient = adbClient,
      historyStore = historyStore,
      youtubeDurationResolver = FakeYoutubeDurationResolver(durationMs = 213_000L),
      youtubeWatchProgressSyncer = syncer,
    )

    viewModel.confirmResume()
    assertEquals(true, syncer.calls.single().finished)

    advanceTimeBy(1_000L)
    runCurrent()

    // No se borra a null (lo que dejaría la pantalla en 0:00/--:--) ni se homologa una segunda vez
    // (ya se había homologado como terminado desde el tick anterior).
    assertEquals(false, viewModel.playbackStatus.value == null)
    assertEquals(1, syncer.calls.size)
  }

  @Test
  fun smartTubePolling_sessionDisappearsBeforeReachingTheEnd_stillSyncsLastKnownPosition() = sendScreenTest {
    // Variante del bug de arriba: si SmartTube cierra la sesión antes de que el sondeo llegue a
    // ver una posición lo bastante cerca del final, maybeSyncFinishedSmartTubeVideo nunca dispara
    // -- sin el fix, esa homologación se perdía para siempre (la pantalla además se veía en blanco).
    val historyStore = FakeSendHistoryStore().apply { add("https://www.youtube.com/watch?v=dQw4w9WgXcQ", "titulo") }
    val partway = Result.success(
      SmartTubePlaybackPosition(positionMs = 60_000L, bufferedPositionMs = 70_000L, isPlaying = true),
    )
    val adbClient = FakeAdbClient(
      smartTubePlaybackPositionResults = listOf(partway, partway, Result.success(null)),
    )
    val syncer = FakeYoutubeWatchProgressSyncer()
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      adbClient = adbClient,
      historyStore = historyStore,
      youtubeDurationResolver = FakeYoutubeDurationResolver(durationMs = 213_000L),
      youtubeWatchProgressSyncer = syncer,
    )

    viewModel.confirmResume()
    assertEquals(true, syncer.calls.isEmpty())

    advanceTimeBy(1_000L)
    runCurrent()

    assertEquals(false, viewModel.playbackStatus.value == null)
    assertEquals(
      FakeYoutubeWatchProgressSyncer.Call(
        videoUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
        positionMs = 60_000L,
        durationMs = 213_000L,
        finished = false,
      ),
      syncer.calls.single(),
    )
  }

  @Test
  fun onCleared_withSmartTubeVideoLeftNearTheEnd_syncsItAsFinished() = sendScreenTest {
    val historyStore = FakeSendHistoryStore().apply { add("https://www.youtube.com/watch?v=dQw4w9WgXcQ", "titulo") }
    val adbClient = FakeAdbClient(
      smartTubePlaybackPositionResult = Result.success(
        SmartTubePlaybackPosition(positionMs = 211_000L, bufferedPositionMs = 213_000L, isPlaying = true),
      ),
    )
    val syncer = FakeYoutubeWatchProgressSyncer()
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      adbClient = adbClient,
      historyStore = historyStore,
      youtubeDurationResolver = FakeYoutubeDurationResolver(durationMs = 213_000L),
      youtubeWatchProgressSyncer = syncer,
    )
    viewModel.confirmResume()

    viewModel.onCleared()

    // No se duplica: ya se había homologado como terminado desde el propio sondeo (ver el test de
    // arriba), onCleared no debe pedirlo una segunda vez.
    assertEquals(1, syncer.calls.size)
    assertEquals(true, syncer.calls.single().finished)
  }

  @Test
  fun send_whileAlreadySendingAnotherSmartTubeVideo_syncsTheOutgoingOneFirst() = sendScreenTest {
    val historyStore = FakeSendHistoryStore().apply { add("https://www.youtube.com/watch?v=dQw4w9WgXcQ", "titulo") }
    val adbClient = FakeAdbClient(
      smartTubePlaybackPositionResult = Result.success(
        SmartTubePlaybackPosition(positionMs = 60_000L, bufferedPositionMs = 70_000L, isPlaying = true),
      ),
    )
    val syncer = FakeYoutubeWatchProgressSyncer()
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      adbClient = adbClient,
      historyStore = historyStore,
      youtubeDurationResolver = FakeYoutubeDurationResolver(durationMs = 213_000L),
      youtubeWatchProgressSyncer = syncer,
    )
    viewModel.confirmResume()

    viewModel.send("https://www.youtube.com/watch?v=otroVideoNuevo")

    assertEquals(
      FakeYoutubeWatchProgressSyncer.Call(
        videoUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
        positionMs = 60_000L,
        durationMs = 213_000L,
        finished = false,
      ),
      syncer.calls.single(),
    )
  }

  @Test
  fun init_withTvSelectedAndSmartTubeAlreadyPlaying_recoversPositionFromCheckpointUsingWallClock() = sendScreenTest {
    // dumpsys media_session sigue devolviendo el mismo "position=" crudo de hace 30s de reloj real
    // (SmartTube no empujo ningun evento nuevo desde entonces) - sin el checkpoint, la barra se
    // veria en esos 30s viejos en vez de reflejar que el video siguio avanzando. El checkpoint
    // propio (guardado en el ultimo sondeo antes de cerrar la app) si sabe cuanto tiempo real paso.
    val checkpoint = PlaybackCheckpoint(positionMs = 60_000L, durationMs = 213_000L, isPlaying = true, wallClockMs = 0L)
    val adbClient = FakeAdbClient(
      smartTubePlaybackPositionResult = Result.success(
        SmartTubePlaybackPosition(positionMs = 60_000L, bufferedPositionMs = 65_000L, isPlaying = true),
      ),
    )
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      adbClient = adbClient,
      playbackCheckpointStore = FakePlaybackCheckpointStore(initial = checkpoint),
      nowMs = { 30_000L },
    )
    viewModel.confirmResume()
    assertEquals(90_000L, viewModel.playbackStatus.value?.positionMs)
    assertEquals(213_000L, viewModel.playbackStatus.value?.durationMs)
  }

  @Test
  fun init_withTvSelectedAndSmartTubeAlreadyPlaying_checkpointPositionCapsAtDuration() = sendScreenTest {
    // Si el checkpoint es muy viejo (ej. la app estuvo cerrada mas tiempo que lo que le quedaba al
    // video), la extrapolacion no debe pasarse de la duracion real.
    val checkpoint = PlaybackCheckpoint(positionMs = 200_000L, durationMs = 213_000L, isPlaying = true, wallClockMs = 0L)
    val adbClient = FakeAdbClient(
      smartTubePlaybackPositionResult = Result.success(
        SmartTubePlaybackPosition(positionMs = 200_000L, bufferedPositionMs = 213_000L, isPlaying = true),
      ),
    )
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      adbClient = adbClient,
      playbackCheckpointStore = FakePlaybackCheckpointStore(initial = checkpoint),
      nowMs = { 600_000L },
    )
    viewModel.confirmResume()
    assertEquals(213_000L, viewModel.playbackStatus.value?.positionMs)
  }

  @Test
  fun init_withTvSelectedAndSmartTubeAlreadyPlaying_checkpointNotExtrapolatedWhenPaused() = sendScreenTest {
    // Si el checkpoint dice que estaba en pausa, no se debe sumar tiempo transcurrido - un video
    // en pausa no avanza solo mientras la app estuvo cerrada.
    val checkpoint = PlaybackCheckpoint(positionMs = 60_000L, durationMs = 213_000L, isPlaying = false, wallClockMs = 0L)
    val adbClient = FakeAdbClient(
      smartTubePlaybackPositionResult = Result.success(
        SmartTubePlaybackPosition(positionMs = 60_000L, bufferedPositionMs = 65_000L, isPlaying = false),
      ),
    )
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      adbClient = adbClient,
      playbackCheckpointStore = FakePlaybackCheckpointStore(initial = checkpoint),
      nowMs = { 300_000L },
    )
    viewModel.confirmResume()
    assertEquals(60_000L, viewModel.playbackStatus.value?.positionMs)
  }

  @Test
  fun init_withTvSelectedButNothingPlaying_staysIdle() = sendScreenTest {
    val viewModel = buildViewModel(tvHostStore = FakeTvHostStore("192.168.1.3"))
    assertEquals(SendState.Idle, viewModel.state.value)
  }

  @Test
  fun init_withNoTvSelected_doesNotCheckAndStaysIdle() = sendScreenTest {
    val adbClient = FakeAdbClient(
      playbackStatusResult = Result.success(
        PlaybackStatus(positionMs = 1_000L, durationMs = 2_000L, isPlaying = true, bufferedPositionMs = 1_000L),
      ),
    )
    val viewModel = buildViewModel(tvHostStore = FakeTvHostStore(null), adbClient = adbClient)
    assertEquals(SendState.Idle, viewModel.state.value)
  }

  @Test
  fun send_youtubeUrl_noActiveSmartTubeSession_playbackStatusStaysNull() = sendScreenTest {
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      adbClient = FakeAdbClient(smartTubePlaybackPositionResult = Result.success(null)),
    )
    viewModel.send("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
    assertEquals(null, viewModel.playbackStatus.value)
  }

  @Test
  fun seekToFraction_afterYoutubeSuccess_doesNothing() = sendScreenTest {
    val adbClient = FakeAdbClient()
    val viewModel = buildViewModel(tvHostStore = FakeTvHostStore("192.168.1.3"), adbClient = adbClient)
    viewModel.send("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
    viewModel.seekToFraction(0.5f)
    assertEquals(false, adbClient.seekToCalled)
  }

  @Test
  fun togglePlayPause_afterYoutubeSuccess_sendsStandardMediaKey() = sendScreenTest {
    val adbClient = FakeAdbClient()
    val viewModel = buildViewModel(tvHostStore = FakeTvHostStore("192.168.1.3"), adbClient = adbClient)
    viewModel.send("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
    viewModel.togglePlayPause()
    assertEquals(MediaKeyCode.PLAY_PAUSE, adbClient.lastMediaKeyCode)
  }

  @Test
  fun seek_afterYoutubeSuccess_sendsFastForwardOrRewindMediaKey() = sendScreenTest {
    val adbClient = FakeAdbClient()
    val viewModel = buildViewModel(tvHostStore = FakeTvHostStore("192.168.1.3"), adbClient = adbClient)
    viewModel.send("https://www.youtube.com/watch?v=dQw4w9WgXcQ")

    viewModel.seek(forward = true)
    assertEquals(MediaKeyCode.FAST_FORWARD, adbClient.lastMediaKeyCode)

    viewModel.seek(forward = false)
    assertEquals(MediaKeyCode.REWIND, adbClient.lastMediaKeyCode)
  }

  @Test
  fun togglePlayPause_afterRegularSuccess_usesOwnReceiverBroadcastNotMediaKey() = sendScreenTest {
    val adbClient = FakeAdbClient()
    val viewModel = buildViewModel(
      tvHostStore = FakeTvHostStore("192.168.1.3"),
      urlResolver = FakeUrlResolver(outcome = ResolveOutcome.Resolved("https://example.com/video.mp4")),
      adbClient = adbClient,
    )
    viewModel.send("https://example.com/watch")
    viewModel.togglePlayPause()
    assertEquals(null, adbClient.lastMediaKeyCode)
  }

  private fun buildViewModel(
    urlResolver: UrlResolver = FakeUrlResolver(),
    adbClient: AdbClient = FakeAdbClient(Result.success(Unit)),
    tvHostStore: TvHostStore = FakeTvHostStore(host = null),
    historyStore: SendHistoryStore = FakeSendHistoryStore(),
    mediaProxyController: MediaProxyController = FakeMediaProxyController(),
    smartTubeReleaseResolver: SmartTubeReleaseResolver = FakeSmartTubeReleaseResolver(),
    youtubeDurationResolver: YoutubeDurationResolver = FakeYoutubeDurationResolver(),
    pageTitleResolver: PageTitleResolver = FakePageTitleResolver(),
    playbackCheckpointStore: PlaybackCheckpointStore = FakePlaybackCheckpointStore(),
    youtubeWatchProgressSyncer: YoutubeWatchProgressSyncer = FakeYoutubeWatchProgressSyncer(),
    nowMs: () -> Long = { 0L },
  ) = SendScreenViewModel(
    urlResolver,
    adbClient,
    tvHostStore,
    historyStore,
    mediaProxyController,
    smartTubeReleaseResolver,
    youtubeDurationResolver,
    pageTitleResolver,
    playbackCheckpointStore,
    youtubeWatchProgressSyncer,
    nowMs,
  ).also { createdViewModels += it }
}

private class FakeYoutubeWatchProgressSyncer : YoutubeWatchProgressSyncer {
  data class Call(val videoUrl: String, val positionMs: Long, val durationMs: Long, val finished: Boolean)

  val calls = mutableListOf<Call>()

  override fun sync(videoUrl: String, positionMs: Long, durationMs: Long, finished: Boolean) {
    calls += Call(videoUrl, positionMs, durationMs, finished)
  }
}

private class FakePlaybackCheckpointStore(initial: PlaybackCheckpoint? = null) : PlaybackCheckpointStore {
  private var checkpoint: PlaybackCheckpoint? = initial
  override fun get(): PlaybackCheckpoint? = checkpoint
  override fun set(checkpoint: PlaybackCheckpoint) {
    this.checkpoint = checkpoint
  }
  override fun clear() {
    checkpoint = null
  }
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

private class FakeAdbClient(
  private val result: Result<Unit> = Result.success(Unit),
  private val youtubeLaunchResult: Result<YoutubeLaunchOutcome> = Result.success(YoutubeLaunchOutcome.SENT_TO_SMARTTUBE),
  private val smartTubePlaybackPositionResult: Result<SmartTubePlaybackPosition?> = Result.success(null),
  // Para simular que SmartTube deja de reportar sesión a la mitad del sondeo (ej. el video
  // terminó y el reproductor se cerró solo) — ver
  // [smartTubePolling_sessionDisappearsAfterPlaying_freezesLastKnownStatusAndSyncsOnLeaving]. Si
  // se da, cada llamada a [getSmartTubePlaybackPosition] consume el siguiente resultado de la
  // lista; al agotarse, se repite el último.
  private val smartTubePlaybackPositionResults: List<Result<SmartTubePlaybackPosition?>>? = null,
  private val playbackStatusResult: Result<PlaybackStatus?> = Result.success(null),
) : AdbClient {
  private var smartTubePlaybackPositionCallCount = 0
  var lastSmartTubeApkUrl: String? = null
    private set
  var lastMediaKeyCode: MediaKeyCode? = null
    private set

  override suspend fun testConnection(host: String, port: Int): Result<String> =
    Result.success("fake")

  override suspend fun launchVideo(host: String, mediaUrl: String, port: Int): Result<Unit> =
    result

  override suspend fun launchYoutubeVideo(
    host: String,
    videoUrl: String,
    smartTubeApkUrl: String,
    port: Int,
  ): Result<YoutubeLaunchOutcome> {
    lastSmartTubeApkUrl = smartTubeApkUrl
    return youtubeLaunchResult
  }

  override suspend fun seekRelative(host: String, amountMs: Long, port: Int): Result<Unit> =
    result

  override suspend fun adjustVolume(host: String, up: Boolean, port: Int): Result<Unit> =
    result

  override suspend fun togglePlayPause(host: String, port: Int): Result<Unit> =
    result

  var seekToCalled = false
    private set

  override suspend fun seekTo(host: String, positionMs: Long, port: Int): Result<Unit> {
    seekToCalled = true
    return result
  }

  override suspend fun getPlaybackStatus(host: String, port: Int): Result<PlaybackStatus?> =
    playbackStatusResult

  override suspend fun sendMediaKeyEvent(host: String, keycode: MediaKeyCode, port: Int): Result<Unit> {
    lastMediaKeyCode = keycode
    return result
  }

  override suspend fun getSmartTubePlaybackPosition(host: String, port: Int): Result<SmartTubePlaybackPosition?> {
    val results = smartTubePlaybackPositionResults ?: return smartTubePlaybackPositionResult
    val index = smartTubePlaybackPositionCallCount.coerceAtMost(results.size - 1)
    smartTubePlaybackPositionCallCount++
    return results[index]
  }

  override suspend fun installReceiver(host: String, receiverApkUrl: String, port: Int): Result<ReceiverInstallOutcome> =
    Result.success(ReceiverInstallOutcome.ALREADY_INSTALLED)
}

private class FakeTvHostStore(host: String?) : TvHostStore {
  private var storedHost: String? = host
  override fun get(): String? = storedHost
  override fun set(host: String) {
    storedHost = host
  }
  override fun clear() {
    storedHost = null
  }
}

private class FakeSmartTubeReleaseResolver(
  private val apkUrl: String = "https://example.com/smarttube_stable.apk",
) : SmartTubeReleaseResolver {
  override suspend fun resolveStableApkUrl(): String = apkUrl
}

private class FakeYoutubeDurationResolver(
  private val durationMs: Long? = 213_000L,
) : YoutubeDurationResolver {
  override suspend fun resolveDurationMs(videoUrl: String): Long? = durationMs
}
