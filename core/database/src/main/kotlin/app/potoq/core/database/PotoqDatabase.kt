package app.potoq.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import app.potoq.core.database.analysis.AnalysisDao
import app.potoq.core.database.analysis.AnalysisEntity
import app.potoq.core.database.index.IndexDao
import app.potoq.core.database.index.IndexQueryDao
import app.potoq.core.database.index.MediaFeaturesEntity
import app.potoq.core.database.index.OcrTextEntity
import app.potoq.core.database.index.PickProgressDao
import app.potoq.core.database.index.PlaceClusterEntity
import app.potoq.core.database.index.PlaceDao
import app.potoq.core.database.index.SearchFtsEntity
import app.potoq.core.database.index.SearchHistoryDao
import app.potoq.core.database.index.SimilarGroupEntity
import app.potoq.core.database.index.SimilarMemberEntity
import app.potoq.core.database.index.VectorSlotEntity
import app.potoq.core.database.media.MediaDao
import app.potoq.core.database.media.MediaEntity
import app.potoq.core.database.media.SyncStateEntity
import app.potoq.core.database.user.AlbumDao
import app.potoq.core.database.user.AlbumEntity
import app.potoq.core.database.user.AlbumExclusionEntity
import app.potoq.core.database.user.AlbumItemEntity
import app.potoq.core.database.user.BasketDao
import app.potoq.core.database.user.BasketItemEntity
import app.potoq.core.database.user.CategoryOverrideEntity
import app.potoq.core.database.user.FolderAttrEntity
import app.potoq.core.database.user.MediaFlagDao
import app.potoq.core.database.user.MediaFlagEntity
import app.potoq.core.database.user.PickProgressEntity
import app.potoq.core.database.user.RelinkDao
import app.potoq.core.database.user.SearchHistoryEntity
import app.potoq.core.database.user.SentRecordDao
import app.potoq.core.database.user.SentRecordEntity

/**
 * potoq.db (ARCHITECTURE 4.1, 규칙: docs/dev/core-b/DATABASE.md).
 * 스키마 변경은 코어 B 가 모아 반영한다. 사용자 데이터 테이블은 파괴적 마이그레이션 금지.
 */
@Database(
    version = PotoqDatabase.VERSION,
    exportSchema = true,
    entities = [
        // 파생: 미러 (B)
        MediaEntity::class,
        SyncStateEntity::class,
        // 파생: 분석 장부 (C), 분석 결과 (A)
        AnalysisEntity::class,
        MediaFeaturesEntity::class,
        // 파생: 색인 (A)
        VectorSlotEntity::class,
        OcrTextEntity::class,
        SearchFtsEntity::class,
        SimilarGroupEntity::class,
        SimilarMemberEntity::class,
        PlaceClusterEntity::class,
        // 사용자 데이터 (B)
        AlbumEntity::class,
        AlbumItemEntity::class,
        AlbumExclusionEntity::class,
        CategoryOverrideEntity::class,
        FolderAttrEntity::class,
        MediaFlagEntity::class,
        BasketItemEntity::class,
        SentRecordEntity::class,
        SearchHistoryEntity::class,
        PickProgressEntity::class,
    ],
)
abstract class PotoqDatabase : RoomDatabase() {
    abstract fun mediaDao(): MediaDao
    abstract fun albumDao(): AlbumDao
    abstract fun mediaFlagDao(): MediaFlagDao
    abstract fun basketDao(): BasketDao
    abstract fun sentRecordDao(): SentRecordDao
    abstract fun relinkDao(): RelinkDao
    abstract fun indexDao(): IndexDao
    abstract fun indexQueryDao(): IndexQueryDao
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun pickProgressDao(): PickProgressDao
    abstract fun placeDao(): PlaceDao
    abstract fun analysisDao(): AnalysisDao

    companion object {
        const val NAME = "potoq.db"

        /**
         * 스키마 버전. v1 = 첫 공개(0.8.x). 올릴 때마다 [PotoqMigrations] 에 Migration 을 더하고 MigrationTest 에 시험을 더한다.
         * v2(0.9.0): folder_attr.analysis_excluded(분석할 폴더).
         */
        const val VERSION = 2

        /** 라이브러리 보기에 영향을 주는 테이블(무효화 관찰 대상). */
        val LIBRARY_TABLES = arrayOf(
            "media", "album", "album_item", "media_flag", "folder_attr", "sent_record", "category_override", "media_features",
        )
    }
}
