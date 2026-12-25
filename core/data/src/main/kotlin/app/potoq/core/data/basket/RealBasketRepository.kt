package app.potoq.core.data.basket

import app.potoq.core.common.di.ApplicationScope
import app.potoq.core.common.time.Clock
import app.potoq.core.data.library.toItem
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.media.MediaDao
import app.potoq.core.database.user.BasketDao
import app.potoq.core.database.user.BasketItemEntity
import app.potoq.core.database.user.SentRecordDao
import app.potoq.core.database.user.SentRecordEntity
import app.potoq.core.database.write
import app.potoq.core.domain.AlbumRepository
import app.potoq.core.domain.BasketRepository
import app.potoq.core.media.share.PdfBuilder
import app.potoq.core.media.share.PreparedCache
import app.potoq.core.media.share.ShareFiles
import app.potoq.core.model.ActionResult
import app.potoq.core.model.FailReason
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.model.PdfFile
import app.potoq.core.model.PdfProgress
import app.potoq.core.model.PlatformRequest
import app.potoq.core.model.SentEvent
import app.potoq.core.model.ShareSession
import app.potoq.core.model.ShareTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 바구니(SC-10)와 공유(B-03~B-06). 순서는 `basket_item.position`. 지워진(휴지통·삭제) 사진은 목록에서 빠진다(행은 남아 되살리면 돌아옴).
 * 보냄 기록: 공유 선택기 콜백(ShareChosenReceiver)이 고른 앱을 알려 주면 자동으로 남긴다. UI 가 [recordSent] 를 불러도 같은 세션은 한 번만 기록.
 */
@Singleton
class RealBasketRepository @Inject constructor(
    private val db: PotoqDatabase,
    private val basket: BasketDao,
    private val media: MediaDao,
    private val sent: SentRecordDao,
    private val albums: dagger.Lazy<AlbumRepository>,
    private val shareFiles: ShareFiles,
    private val pdf: PdfBuilder,
    private val preparedCache: PreparedCache,
    private val clock: Clock,
    @ApplicationScope private val scope: CoroutineScope,
) : BasketRepository {

    private val sessionIds = AtomicLong(clock.nowMs())
    private val sessions = ConcurrentHashMap<Long, ShareSession>()
    private val recorded = ConcurrentHashMap.newKeySet<Long>()
    private val listening = AtomicBoolean(false)

    private fun listenChosen() {
        if (!listening.compareAndSet(false, true)) return
        scope.launch {
            ShareFiles.chosen.collect { c ->
                val session = sessions.remove(c.sessionId) ?: return@collect
                val target = ShareTarget(c.packageName, c.label)
                recordSent(session, target)
                sentFlow.tryEmit(SentEvent(session.id, target, session.refs.size))
            }
        }
    }

    private val sentFlow = MutableSharedFlow<SentEvent>(extraBufferCapacity = 16)

    override fun sentEvents(): Flow<SentEvent> = sentFlow.asSharedFlow()

    override fun basket(): Flow<List<MediaItem>> =
        db.invalidationTracker.createFlow("basket_item", "media", "sent_record", emitInitialState = true).map {
            val rows = basket.all()
            val byId = rows.map { it.mediaId }.chunked(900).flatMap { media.byIds(it) }.filter { it.volumePresent && !it.isTrashed }.associateBy { it.id }
            val sentIds = rows.map { it.mediaId }.filter { sentCount(it) > 0 }.toHashSet()
            rows.mapNotNull { r -> byId[r.mediaId]?.toItem(isSent = r.mediaId in sentIds) }
        }.distinctUntilChanged().flowOn(Dispatchers.IO)

    private suspend fun sentCount(id: Long) =
        media.countOf(app.potoq.core.database.media.rawQuery("SELECT COUNT(*) FROM sent_record WHERE media_id = ?", listOf(id)))

    override suspend fun add(refs: Collection<MediaRef>) = withContext(Dispatchers.IO) {
        db.write {
            val current = basket.all()
            val have = current.map { it.mediaId }.toHashSet()
            val fresh = refs.map { it.id }.distinct().filterNot { it in have }
            val sigs = fresh.chunked(900).flatMap { media.byIds(it) }.associate { it.id to it.mediaSig }
            val now = clock.nowMs()
            val start = (current.maxOfOrNull { it.position } ?: -1) + 1
            basket.insertAll(fresh.filter { it in sigs }.mapIndexed { i, id -> BasketItemEntity(id, sigs[id], start + i, now) })
        }
    }

    override suspend fun remove(refs: Collection<MediaRef>) = withContext(Dispatchers.IO) {
        val gone = refs.map { it.id }.toHashSet()
        db.write { basket.replace(basket.all().filterNot { it.mediaId in gone }) }
    }

    /** [from]/[to] 는 화면 목록(지워진 사진 제외) 기준 위치. */
    override suspend fun move(from: Int, to: Int) = withContext(Dispatchers.IO) {
        db.write {
            val visibleIds = visibleIds()
            require(from in visibleIds.indices && to in visibleIds.indices) { "move $from→$to out of ${visibleIds.size}" }
            val all = basket.all().toMutableList()
            val moving = all.first { it.mediaId == visibleIds[from] }
            all.remove(moving)
            val anchorId = visibleIds.filter { it != moving.mediaId }.getOrNull(to)
            val at = anchorId?.let { id -> all.indexOfFirst { it.mediaId == id } } ?: all.size
            all.add(at, moving)
            basket.replace(all)
        }
    }

    private suspend fun visibleIds(): List<Long> {
        val rows = basket.all()
        val ok = rows.map { it.mediaId }.chunked(900).flatMap { media.byIds(it) }.filter { it.volumePresent && !it.isTrashed }.map { it.id }.toHashSet()
        return rows.map { it.mediaId }.filter { it in ok }
    }

    override suspend fun clear() = withContext(Dispatchers.IO) { basket.clear() }

    override suspend fun saveAsAlbum(name: String): Long {
        val refs = withContext(Dispatchers.IO) { visibleRefs() }
        return albums.get().create(name, refs)
    }

    private suspend fun visibleRefs(): List<MediaRef> {
        val ids = visibleIds()
        val byId = ids.chunked(900).flatMap { media.byIds(it) }.associateBy { it.id }
        return ids.mapNotNull { byId[it]?.toItem(false)?.ref }
    }

    override suspend fun prepareShare(refs: List<MediaRef>, stripLocation: Boolean, target: ShareTarget?): ShareSession = withContext(Dispatchers.IO) {
        listenChosen()
        val id = sessionIds.incrementAndGet()
        val prepared = shareFiles.prepare(id, refs, stripLocation, target?.packageName)
        prepared.sessionDir?.let { preparedCache.prune(keep = it) } ?: preparedCache.prune()
        ShareSession(id, refs, stripLocation, PlatformRequest(prepared.intent)).also { if (target == null) sessions[id] = it }
    }

    override suspend fun recordSent(session: ShareSession, target: ShareTarget) = withContext(Dispatchers.IO) {
        if (!recorded.add(session.id)) return@withContext
        val now = clock.nowMs()
        val sigs = session.refs.map { it.id }.chunked(900).flatMap { media.byIds(it) }.associate { it.id to it.mediaSig }
        sent.insert(session.refs.filter { it.id in sigs }.map { SentRecordEntity(mediaId = it.id, mediaSig = sigs[it.id], targetPackage = target.packageName, targetLabel = target.label, sentAt = now) })
        // 사본은 바로 지우지 않는다(받는 앱이 아직 읽는 중일 수 있다). 24 시간·250 MB 규칙으로 PreparedCache 가 정리한다(S2-28).
    }

    override fun recentTargets(): Flow<List<ShareTarget>> =
        sent.observeRecentTargets(3).map { list -> list.map { ShareTarget(it.targetPackage, it.targetLabel) } }
            .distinctUntilChanged().flowOn(Dispatchers.IO)

    override suspend fun buildPdf(name: String, onProgress: (PdfProgress) -> Unit): PdfFile = withContext(Dispatchers.IO) {
        val refs = visibleRefs()
        check(refs.isNotEmpty()) { "basket is empty" }
        val id = "p${clock.nowMs()}"
        onProgress(PdfProgress(0, refs.size))
        val file = pdf.build(id, refs) { done -> onProgress(PdfProgress(done, refs.size)) }
        preparedCache.prune(keep = file)
        PdfFile(id, name.ifBlank { "basket" }.let { if (it.endsWith(".pdf")) it else "$it.pdf" }, refs.size, file.length())
    }

    override suspend fun savePdfToDownloads(pdf: PdfFile): ActionResult = withContext(Dispatchers.IO) {
        val file = this@RealBasketRepository.pdf.fileOf(pdf.id)
        if (!file.exists()) return@withContext ActionResult.Failed(FailReason.NOT_FOUND)
        if (this@RealBasketRepository.pdf.saveToDownloads(file, pdf.displayName)) ActionResult.Done else ActionResult.Failed(FailReason.IO_ERROR)
    }

    override suspend fun sharePdf(pdf: PdfFile): ShareSession = withContext(Dispatchers.IO) {
        val id = sessionIds.incrementAndGet()
        val intent = shareFiles.prepareFile(id, this@RealBasketRepository.pdf.fileOf(pdf.id), "application/pdf")
        ShareSession(id, emptyList(), false, PlatformRequest(intent))
    }

}
