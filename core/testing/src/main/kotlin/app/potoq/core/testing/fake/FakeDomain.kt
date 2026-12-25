package app.potoq.core.testing.fake

import app.potoq.core.common.time.Clock
import java.time.ZoneId

/**
 * Hilt 없이(단위 테스트) 모든 Fake 를 한 세계로 묶어 만든다.
 *
 * ```
 * val fakes = FakeDomain(FakeScenario(library = LibrarySize.SMALL))
 * val vm = PhotosViewModel(fakes.library, fakes.analysis)
 * fakes.scenarios.update { it.copy(model = ModelScenario.DOWNLOADING) }
 * ```
 */
class FakeDomain(
    scenario: FakeScenario = FakeScenario(),
    clock: Clock = Clock.SYSTEM,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    val scenarios = FakeScenarioStore().apply { set(scenario) }
    val world = FakeWorld(scenarios, clock, zone)

    val library = FakeLibraryRepository(world)
    val actions = FakeMediaActions(world)
    val trash = FakeTrashRepository(world)
    val permissions = FakePermissionState(world)
    val settings = FakeSettingsRepository(world)
    val search = FakeSearchRepository(world, settings)
    val viewer = FakeViewerRepository(world, search)
    val similar = FakeSimilarRepository(world)
    val albums = FakeAlbumRepository(world)
    val places = FakePlaceRepository(world)
    val basket = FakeBasketRepository(world, albums)
    val cleanup = FakeCleanupRepository(world, actions)
    val analysis = FakeAnalysisRepository(world)
    val model = FakeModelRepository(world)
    val features = FakeFeatureAvailability(world)
    val networkLog = FakeNetworkLogRepository(world)
    val storage = FakeStorageRepository(world)
}
