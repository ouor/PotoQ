package app.potoq.core.data.media

/**
 * RAW+JPEG 짝 판정(2B-18). 짝 = 같은 폴더(볼륨·bucket), 확장자를 뺀 같은 이름(대소문자 무시), 같은 촬영 시각(1초 안),
 * 한쪽은 RAW 이고 다른 쪽은 JPEG·HEIC. 잘못된 짝을 만들지 않는 것이 먼저: 후보가 둘 이상이면 짝이 없다고 본다.
 * 이름은 판정에만 쓰고 로그에 남기지 않는다.
 */
object RawPairs {
    const val TIME_WINDOW_MS = 999L

    private val RAW_EXT = setOf("dng", "arw", "cr2", "cr3", "nef", "nrw", "orf", "rw2", "raf", "pef", "srw", "rwl", "3fr", "iiq")
    private val PAIR_EXT = setOf("jpg", "jpeg", "heic", "heif")
    private val RAW_MIME = setOf(
        "image/x-adobe-dng", "image/dng", "image/x-sony-arw", "image/x-canon-cr2", "image/x-canon-cr3", "image/x-nikon-nef",
        "image/x-nikon-nrw", "image/x-olympus-orf", "image/x-panasonic-rw2", "image/x-fuji-raf", "image/x-pentax-pef",
        "image/x-samsung-srw", "image/x-leica-rwl",
    )
    private val PAIR_MIME = setOf("image/jpeg", "image/heic", "image/heif")

    data class Row(val id: Long, val name: String?, val mime: String?, val takenMs: Long?)

    private fun ext(name: String) = name.substringAfterLast('.', "").lowercase()
    private fun base(name: String) = name.substringBeforeLast('.', "").lowercase()

    fun isRaw(r: Row): Boolean = r.mime?.lowercase() in RAW_MIME || r.name?.let { ext(it) in RAW_EXT } == true

    /** RAW 가 아니고 JPEG·HEIC 임이 이름과 형식 둘 다에서 어긋나지 않는다. */
    private fun isPairable(r: Row): Boolean {
        val m = r.mime?.lowercase()
        val e = r.name?.let(::ext)
        return !isRaw(r) && (m == null || m in PAIR_MIME) && e in PAIR_EXT
    }

    /** [a] 와 [b] 가 한 장면의 RAW+JPEG 짝인가. 폴더가 같다는 것은 호출자가 맞춘다. */
    fun isPair(a: Row, b: Row): Boolean {
        if (a.id == b.id) return false
        val an = a.name ?: return false
        val bn = b.name ?: return false
        val at = a.takenMs ?: return false
        val bt = b.takenMs ?: return false
        if (kotlin.math.abs(at - bt) > TIME_WINDOW_MS) return false
        val ab = base(an)
        if (ab.isEmpty() || ab != base(bn)) return false
        return (isRaw(a) && isPairable(b)) || (isRaw(b) && isPairable(a))
    }

    /** 같은 폴더 후보 중 [a] 의 짝. 딱 하나일 때만. */
    fun pairOf(a: Row, sameFolder: Collection<Row>): Row? = sameFolder.filter { isPair(a, it) }.singleOrNull()
}
