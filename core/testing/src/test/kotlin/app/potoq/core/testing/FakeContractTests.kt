package app.potoq.core.testing

import kotlinx.coroutines.flow.first
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaSurface
import app.potoq.core.model.MediaRef
import app.potoq.core.testing.contract.AlbumRepositoryContract
import app.potoq.core.testing.contract.BasketRepositoryContract
import app.potoq.core.testing.contract.LibraryRepositoryContract
import app.potoq.core.testing.contract.MediaActionsContract
import app.potoq.core.testing.contract.SearchRepositoryContract
import app.potoq.core.testing.contract.SettingsRepositoryContract
import app.potoq.core.testing.fake.FakeDomain
import app.potoq.core.testing.fake.FakeScenario
import app.potoq.core.testing.fake.LibrarySize

/** Fake 도 계약을 지킨다 — UI 가 Fake 로 만든 화면이 실제 구현에서도 같은 모양으로 동작한다는 근거. */
private fun fakes(confirm: Boolean = false) =
    FakeDomain(FakeScenario(library = LibrarySize.SMALL, requireSystemConfirmation = confirm))

private suspend fun FakeDomain.refs(count: Int): List<MediaRef> =
    world.filtered(world.current, MediaFilter(MediaSurface.PHOTOS_TAB)).take(count).map { it.item.ref }

class FakeLibraryContractTest : LibraryRepositoryContract() {
    private val f = fakes()
    override fun subject() = f.library
    override suspend fun knownRefs(count: Int) = f.refs(count)
}

class FakeMediaActionsContractTest : MediaActionsContract() {
    private val f = fakes()
    override fun actions() = f.actions
    override fun library() = f.library
    override suspend fun knownRefs(count: Int) = f.refs(count)
}

class FakeMediaActionsWithConfirmationContractTest : MediaActionsContract() {
    private val f = fakes(confirm = true)
    override fun actions() = f.actions
    override fun library() = f.library
    override suspend fun knownRefs(count: Int) = f.refs(count)
}

class FakeBasketContractTest : BasketRepositoryContract() {
    private val f = fakes()
    override fun subject() = f.basket
    override suspend fun knownRefs(count: Int) = f.refs(count)
}

class FakeAlbumContractTest : AlbumRepositoryContract() {
    private val f = fakes()
    override fun subject() = f.albums
    override suspend fun knownRefs(count: Int) = f.refs(count)
}

class FakeSearchContractTest : SearchRepositoryContract() {
    private val f = fakes()
    override fun subject() = f.search
}

class FakeSettingsContractTest : SettingsRepositoryContract() {
    override fun subject() = fakes().settings
}

/** 앨범 탭 Fake 가 큰 라이브러리에서도 곧바로 뜬다(예전엔 앨범 구성원을 사진마다 다시 계산해 수 초). */
class FakeAlbumOverviewSpeedTest {
    @org.junit.Test
    fun overviewIsQuickOnLargeLibrary() = kotlinx.coroutines.runBlocking {
        // 한 번 데워 둔다(클래스 로딩·JIT): 병렬 빌드가 많을 때 첫 실행만 한도를 넘는 일이 있었다(팀장 판정, 한도 1,500 ms 유지).
        // 데우기는 다른 인스턴스로: 같은 인스턴스면 캐시가 재는 값을 가린다.
        FakeDomain(FakeScenario(library = LibrarySize.entries.last())).albums.albums().first()
        val f = FakeDomain(FakeScenario(library = LibrarySize.entries.last()))
        val start = System.nanoTime()
        val overview = f.albums.albums().first()
        val ms = (System.nanoTime() - start) / 1_000_000
        println("fake album overview: ${ms}ms folders=${overview.folders.size} categories=${overview.categories.size} (${LibrarySize.entries.last()})")
        org.junit.Assert.assertTrue("overview took ${ms}ms", ms < 1_500)
    }
}
