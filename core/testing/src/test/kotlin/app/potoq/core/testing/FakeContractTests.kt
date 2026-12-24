package app.potoq.core.testing

import app.potoq.core.model.MediaFilter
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
    world.filtered(world.current, MediaFilter.ALL).take(count).map { it.item.ref }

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
