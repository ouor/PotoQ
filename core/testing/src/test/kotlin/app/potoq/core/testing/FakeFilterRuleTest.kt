package app.potoq.core.testing

import app.potoq.core.common.time.Clock
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.testing.contract.FilterRuleContract
import app.potoq.core.testing.contract.FilterRuleLibrary
import app.potoq.core.testing.fake.FakeAlbum
import app.potoq.core.testing.fake.FakeMedia
import app.potoq.core.testing.fake.FakeScenarioStore
import app.potoq.core.testing.fake.FakeWorld
import java.time.ZoneOffset

/** 가짜 세계도 필터 규칙 계약을 지킨다([FilterRuleLibrary] 를 FakeWorld.State 로 담는다). 실제 쪽은 `:core:database` FilterRuleSqlTest. */
class FakeFilterRuleTest : FilterRuleContract() {
    private val world = FakeWorld(FakeScenarioStore(), Clock.SYSTEM, ZoneOffset.UTC)

    private val state = FilterRuleLibrary.let { lib ->
        FakeWorld.State(
            media = lib.photos.sortedByDescending { it.id }.map { p ->
                FakeMedia(
                    item = MediaItem(
                        ref = MediaRef(p.id, p.kind), takenAt = 1_000 + p.id, dayKey = 20261226, width = 10, height = 10, sizeBytes = 1,
                        durationMs = if (p.kind == MediaKind.VIDEO) 1_000 else null, isFavorite = false, source = p.source,
                        mime = if (p.kind == MediaKind.VIDEO) "video/mp4" else "image/jpeg",
                    ),
                    bucketId = p.bucket, bucketName = "b${p.bucket}", relativePath = "b${p.bucket}/", displayName = "p${p.id}.jpg",
                    topic = 0, category = p.category, ocr = null, sharpness = 1f, hasLocation = false, place = null, burst = null,
                    duplicateOf = null, screenshotApp = null,
                )
            },
            archived = lib.photos.filter { it.archived }.map { it.id }.toSet(),
            archivedFolders = setOf(FilterRuleLibrary.ARCHIVED_BUCKET),
            analysisExcludedFolders = setOf(FilterRuleLibrary.EXCLUDED_BUCKET),
            categoryOverride = lib.categoryIncluded.mapValues { setOf(it.value) },
            albums = lib.albums.associate { a ->
                a.id to FakeAlbum(a.id, a.type, "a${a.id}", category = a.category, members = a.members, isArchived = a.archived, query = a.query)
            },
        )
    }

    override fun ids(filter: MediaFilter): Set<Long> = world.filtered(state, filter).map { it.id }.toSet()
}
