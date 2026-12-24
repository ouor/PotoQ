package app.potoq.core.data.library

import app.potoq.core.common.time.DayKeys
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.media.MediaEntity
import app.potoq.core.database.media.MediaSignatures
import app.potoq.core.database.media.MediaTypes
import app.potoq.core.database.media.SourceCodes
import app.potoq.core.database.write
import java.time.ZoneId
import kotlin.random.Random

/**
 * 시험용 합성 라이브러리(DB 행만, MediaStore 파일 없음). 4만 장 규모의 레이아웃·페이징·위치 계산 측정용.
 * 분포: 최근 5년, 하루 평균 약 22장(날짜 약 1,800개), 몰아 찍는 날(여행)과 빈 날 섞임, 동영상 6%, 스크린샷 15%.
 */
object SyntheticLibrary {
    suspend fun populate(db: PotoqDatabase, count: Int, nowMs: Long, zone: ZoneId = ZoneId.systemDefault(), seed: Int = 7) {
        val rnd = Random(seed)
        val rows = ArrayList<MediaEntity>(count)
        var t = nowMs
        var id = 1L
        while (rows.size < count) {
            // 다음 촬영일까지 0~2일, 그날 1~60장
            t -= (rnd.nextInt(0, 3) * 86_400_000L) + rnd.nextLong(3_600_000L, 86_400_000L)
            val burst = if (rnd.nextInt(10) == 0) rnd.nextInt(40, 120) else rnd.nextInt(1, 30)
            var shot = t
            repeat(minOf(burst, count - rows.size)) {
                shot -= rnd.nextLong(5_000, 600_000)
                val video = rnd.nextInt(100) < 6
                val screenshot = !video && rnd.nextInt(100) < 15
                val day = DayKeys.of(shot, zone)
                val name = if (screenshot) "Screenshot_${day}_120000_KakaoTalk.jpg" else "IMG_$id.jpg"
                val path = if (screenshot) "DCIM/Screenshots/" else "DCIM/Camera/"
                rows += MediaEntity(
                    id = id++, volumeName = "external_primary", mediaType = if (video) MediaTypes.VIDEO else MediaTypes.IMAGE,
                    mime = if (video) "video/mp4" else "image/jpeg", displayName = name, relativePath = path,
                    bucketId = if (screenshot) 2L else 1L, bucketName = if (screenshot) "Screenshots" else "Camera",
                    dateTaken = shot, dateAdded = shot / 1000, dateModified = shot / 1000, generationModified = id,
                    sortKey = shot, dayKey = day, monthKey = day / 100, sizeBytes = 3_000_000, width = 4000, height = 3000,
                    orientation = 0, durationMs = if (video) 12_000 else null, isFavorite = rnd.nextInt(50) == 0,
                    source = if (screenshot) SourceCodes.SCREENSHOT else SourceCodes.CAMERA,
                    screenshotApp = if (screenshot) "KakaoTalk" else null,
                    mediaSig = MediaSignatures.of(path, name, 3_000_000, shot),
                )
            }
            t = shot
        }
        rows.chunked(2_000).forEach { chunk -> db.write { db.mediaDao().upsert(chunk) } }
    }
}
