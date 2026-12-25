package app.potoq.core.media.share

import android.content.Context
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.media.log.MediaLog
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 공유 사본(`cacheDir/share/<세션>`)·PDF(`cacheDir/pdf/<파일>`) 정리(S2-28). 앱 시작 때와 공유·PDF 를 만들 때마다 부른다.
 * 24 시간이 지난 항목은 지우고, 합계가 250 MB 를 넘으면 1 시간이 지난 항목만 오래된 것부터 지운다.
 * 1 시간 안의 항목은 받는 앱이 아직 읽는 중일 수 있어(앱이 죽은 뒤 Drive 가 FileProvider 로 다시 깨우는 경우 포함)
 * 크기 때문에는 지우지 않는다. 그래서 잠깐 250 MB 를 넘을 수 있다. [keep] 은 나이와 상관없이 남긴다.
 */
@Singleton
class PreparedCache @Inject constructor(@ApplicationContext private val context: Context) {
    private val roots get() = listOf(File(context.cacheDir, "share"), File(context.cacheDir, "pdf"))

    fun prune(keep: File? = null) {
        val r = PreparedCachePolicy.prune(roots, System.currentTimeMillis(), MAX_AGE_MS, MAX_BYTES, keep, GRACE_MS)
        if (r.deleted > 0) PotoqLog.i(MediaLog.MEDIA) { "prepared cache pruned deleted=${r.deleted} freed=${r.freedBytes / 1024}KB left=${r.leftBytes / 1024}KB" }
    }

    companion object {
        const val MAX_AGE_MS = 24 * 60 * 60 * 1000L
        const val MAX_BYTES = 250L shl 20

        /** 크기 한도로 지울 수 있는 최소 나이(전송 중일 수 있는 사본 보호, 보안 리뷰 c2 #1). */
        const val GRACE_MS = 60 * 60 * 1000L
    }
}

/** 정리 규칙(순수 파일 연산, JVM 테스트). 항목 = 각 뿌리의 바로 아래 파일·폴더, 나이 = 그 안에서 가장 최근 수정 시각. */
object PreparedCachePolicy {
    data class Result(val deleted: Int, val freedBytes: Long, val leftBytes: Long)

    private class Entry(val file: File, val bytes: Long, val newestMs: Long)

    fun prune(roots: List<File>, nowMs: Long, maxAgeMs: Long, maxBytes: Long, keep: File? = null, graceMs: Long = 0): Result {
        val keepPath = keep?.canonicalFile
        fun kept(f: File) = keepPath != null && (keepPath == f.canonicalFile || keepPath.path.startsWith(f.canonicalFile.path + File.separator))
        val entries = roots.flatMap { it.listFiles()?.toList().orEmpty() }.map { f ->
            val tree = f.walkBottomUp().filter { it.isFile }.toList()
            Entry(f, tree.sumOf { it.length() }, (tree.maxOfOrNull { it.lastModified() } ?: f.lastModified()))
        }
        var deleted = 0
        var freed = 0L
        val left = ArrayList<Entry>()
        for (e in entries) {
            if (!kept(e.file) && nowMs - e.newestMs > maxAgeMs && e.file.deleteRecursively()) { deleted++; freed += e.bytes } else left += e
        }
        var total = left.sumOf { it.bytes }
        for (e in left.sortedBy { it.newestMs }) {
            if (total <= maxBytes) break
            if (kept(e.file) || nowMs - e.newestMs < graceMs) continue
            if (e.file.deleteRecursively()) { deleted++; freed += e.bytes; total -= e.bytes }
        }
        return Result(deleted, freed, total)
    }
}
