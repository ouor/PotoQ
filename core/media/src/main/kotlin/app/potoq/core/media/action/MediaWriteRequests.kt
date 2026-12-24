package app.potoq.core.media.action

import android.app.PendingIntent
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import app.potoq.core.database.media.MediaTypes
import app.potoq.core.media.store.MediaStoreScanner
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * MediaStore 쓰기 요청(ADR-0006): 휴지통·복구·영구 삭제·즐겨찾기. 원본 파일 내용은 바꾸지 않는다(표시만).
 * 돌려주는 `IntentSender` 를 UI 가 띄운다(`MANAGE_MEDIA` 가 있으면 대화상자 없이 바로 RESULT_OK).
 * MediaStore 가 받지 않는 항목(지원하지 않는 형식 등)이 섞이면 null.
 */
@Singleton
class MediaWriteRequests @Inject constructor(@ApplicationContext private val context: Context) {
    private val resolver get() = context.contentResolver

    fun trash(refs: Collection<MediaRef>, trashed: Boolean): PendingIntent? =
        guarded { MediaStore.createTrashRequest(resolver, uris(refs), trashed) }

    fun favorite(refs: Collection<MediaRef>, favorite: Boolean): PendingIntent? =
        guarded { MediaStore.createFavoriteRequest(resolver, uris(refs), favorite) }

    fun delete(refs: Collection<MediaRef>): PendingIntent? =
        guarded { MediaStore.createDeleteRequest(resolver, uris(refs)) }

    private fun uris(refs: Collection<MediaRef>): List<Uri> = refs.map {
        MediaStoreScanner.contentUri(it.id, if (it.kind == MediaKind.VIDEO) MediaTypes.VIDEO else MediaTypes.IMAGE)
    }

    private inline fun guarded(block: () -> PendingIntent): PendingIntent? = try {
        block()
    } catch (e: IllegalArgumentException) {
        null
    }
}
