package app.potoq.core.ui.format

import app.potoq.core.model.MediaItem

/**
 * RAW 파일(2B-18, 표지 M13 "RAW"). MediaStore 형식(mime)으로만 판단한다 — 화면에는 파일 이름이 없다.
 * 목록은 core:data RawPairs 의 RAW_MIME 과 같다(짝 찾기와 표지가 같은 파일을 RAW 로 본다).
 */
object RawKind {
    private val RAW_MIME = setOf(
        "image/x-adobe-dng", "image/dng", "image/x-sony-arw", "image/x-canon-cr2", "image/x-canon-cr3", "image/x-nikon-nef",
        "image/x-nikon-nrw", "image/x-olympus-orf", "image/x-panasonic-rw2", "image/x-fuji-raf", "image/x-pentax-pef",
        "image/x-samsung-srw", "image/x-leica-rwl",
    )

    fun isRaw(mime: String?): Boolean = mime?.lowercase() in RAW_MIME
}

val MediaItem.isRaw: Boolean get() = RawKind.isRaw(mime)
