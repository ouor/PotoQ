package app.potoq.ui

import app.potoq.ui.ExternalRules.ACTION_REVIEW
import app.potoq.ui.ExternalRules.ACTION_SEND
import app.potoq.ui.ExternalRules.ACTION_VIEW
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** ARCHITECTURE r7 2.6 외부 진입 규칙. */
class ExternalRulesTest {
    private val ours = setOf("app.potoq.debug.fileprovider", "app.potoq.fileprovider")
    private val owns: (String) -> Boolean = { it in ours }
    private val noType: (String) -> String? = { null }

    private fun decide(action: String?, uri: String?, intentType: String? = null, typeOf: (String) -> String? = noType, ownsAuthority: (String) -> Boolean = owns) =
        ExternalRules.decide(action, uri, intentType, typeOf, ownsAuthority)

    @Test fun mediaStoreImageOpens() {
        val r = decide(ACTION_VIEW, "content://media/external/images/media/42", typeOf = { "image/jpeg" })
        assertThat(r).isEqualTo(ExternalRequest.View("content://media/external/images/media/42", "image/jpeg"))
        assertThat(decide(ACTION_REVIEW, "content://com.other.app.provider/v/1", typeOf = { "video/mp4" })).isInstanceOf(ExternalRequest.View::class.java)
    }

    @Test fun fileSchemeIsRejected() {
        assertThat(decide(ACTION_VIEW, "file:///data/data/app.potoq/databases/potoq.db", intentType = "image/jpeg")).isNull()
        assertThat(decide(ACTION_VIEW, "file:///sdcard/DCIM/a.jpg", intentType = "image/jpeg")).isNull()
        assertThat(decide(ACTION_SEND, "FILE:///sdcard/a.jpg", intentType = "image/jpeg")).isNull()
        assertThat(decide(ACTION_VIEW, "https://example.com/a.jpg", intentType = "image/jpeg")).isNull()
    }

    @Test fun ourOwnAuthorityIsRejected() {
        assertThat(decide(ACTION_VIEW, "content://app.potoq.fileprovider/cache/share/a.jpg", typeOf = { "image/jpeg" })).isNull()
        assertThat(decide(ACTION_SEND, "content://app.potoq.debug.fileprovider/x", typeOf = { "image/png" })).isNull()
        // 판정이 실패하면 거부 쪽으로.
        assertThat(decide(ACTION_VIEW, "content://media/external/images/media/1", typeOf = { "image/jpeg" }, ownsAuthority = { error("pm") })).isNull()
    }

    @Test fun backslashEndsAuthorityLikeAndroidUri() {
        // android.net.Uri 는 `\` 에서 authority 를 끝낸다 → 우리 provider 로 보고 거부해야 한다.
        assertThat(ExternalRules.contentAuthority("content://app.potoq.fileprovider\\share/s1/a.jpg")).isEqualTo("app.potoq.fileprovider")
        assertThat(decide(ACTION_VIEW, "content://app.potoq.fileprovider\\share/s1/a.jpg", typeOf = { "image/jpeg" })).isNull()
        assertThat(decide(ACTION_SEND, "content://app.potoq.debug.fileprovider\\x", typeOf = { "image/png" })).isNull()
        // 포트·userinfo 모양은 거부.
        assertThat(decide(ACTION_VIEW, "content://media:80/external/images/media/1", typeOf = { "image/jpeg" })).isNull()
    }

    @Test fun typeComesFromResolverFirstAndMustMatch() {
        // 인텐트는 image 라고 하지만 실제(getType)는 다른 것 → 거부.
        assertThat(decide(ACTION_VIEW, "content://com.other/doc/1", intentType = "image/jpeg", typeOf = { "application/octet-stream" })).isNull()
        assertThat(decide(ACTION_VIEW, "content://com.other/doc/1", intentType = "text/plain")).isNull()
        assertThat(decide(ACTION_VIEW, "content://com.other/doc/1")).isNull() // 형식 모름
        // getType 이 없을 때만 인텐트 type.
        assertThat(decide(ACTION_VIEW, "content://com.other/p/1", intentType = "image/heic")).isEqualTo(ExternalRequest.View("content://com.other/p/1", "image/heic"))
        // 받기(SEND)는 사진만: 동영상은 거부.
        assertThat(decide(ACTION_SEND, "content://com.other/v/1", typeOf = { "video/mp4" })).isNull()
        assertThat(decide(ACTION_SEND, "content://com.other/p/1", typeOf = { "IMAGE/JPEG" })).isEqualTo(ExternalRequest.Send("content://com.other/p/1", "image/jpeg"))
    }

    @Test fun malformedInputDoesNotCrash() {
        assertThat(decide(ACTION_SEND, null, intentType = "image/jpeg")).isNull() // EXTRA_STREAM 없음·잘못된 Parcelable
        assertThat(decide(null, "content://com.other/p/1", typeOf = { "image/jpeg" })).isNull()
        assertThat(decide("android.intent.action.SEND_MULTIPLE", "content://com.other/p/1", typeOf = { "image/jpeg" })).isNull()
        assertThat(decide(ACTION_VIEW, "content://", typeOf = { "image/jpeg" })).isNull()
        assertThat(decide(ACTION_VIEW, "content:///no/authority", typeOf = { "image/jpeg" })).isNull()
        assertThat(decide(ACTION_VIEW, "content://user@media/external/images/media/1", typeOf = { "image/jpeg" })).isNull()
        assertThat(decide(ACTION_VIEW, "not a uri at all", typeOf = { "image/jpeg" })).isNull()
        // getType 이 예외(SecurityException 등)면 인텐트 type 으로, 그것도 없으면 거부.
        assertThat(decide(ACTION_VIEW, "content://com.other/p/1", typeOf = { throw SecurityException("no grant") })).isNull()
        assertThat(decide(ACTION_VIEW, "content://com.other/p/1", intentType = "image/png", typeOf = { throw SecurityException("no grant") }))
            .isEqualTo(ExternalRequest.View("content://com.other/p/1", "image/png"))
        assertThat(ExternalRequest.from(null, noType, owns)).isNull()
    }
}
