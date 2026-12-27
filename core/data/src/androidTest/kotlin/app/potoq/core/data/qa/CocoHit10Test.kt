package app.potoq.core.data.qa

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Paint
import androidx.test.platform.app.InstrumentationRegistry
import app.potoq.core.common.modelfiles.InstalledModelBundle
import app.potoq.core.common.modelfiles.ModelAsset
import app.potoq.core.common.modelfiles.ModelFileProblem
import app.potoq.core.common.modelfiles.ModelFiles
import app.potoq.core.common.modelfiles.TextEmbedQuant
import app.potoq.core.common.time.Clock
import app.potoq.core.data.search.SearchCore
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.PotoqDatabases
import app.potoq.core.database.media.MediaEntity
import app.potoq.core.database.media.MediaSignatures
import app.potoq.core.database.media.MediaTypes
import app.potoq.core.database.media.SourceCodes
import app.potoq.core.database.write
import app.potoq.core.index.text.TextNormalizer
import app.potoq.core.index.vector.VectorIndex
import app.potoq.core.media.decode.AndroidMediaDecoder
import app.potoq.core.media.boundary.DecodeRequest
import app.potoq.core.ml.api.HtpPerfMode
import app.potoq.core.ml.runtime.ModelRuntime
import app.potoq.core.ml.vector.NativeVectorKernel
import app.potoq.core.model.ComputeBackend
import app.potoq.core.model.SearchQuery
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 검색 품질(PRD 8.3 Hit@10) 측정: COCO val2017 + tools/qa/coco-val2017-queries.json.
 *
 * 자료는 이 테스트 APK 의 외부 파일 폴더에만 둔다(MediaStore·Pictures·DCIM 에 넣지 않는다, 오너 결정):
 *   files/coco/val2017/(사진 jpg), files/coco/queries.json, files/potoq-models-v1/… (scripts: tools/qa/push-coco.ps1)
 * 사진은 앱과 같은 절차로 줄여(ImageDecoder + AndroidMediaDecoder.sampleSize/embedHalvings → 224×224) 실제 ModelRuntime 으로 임베딩하고,
 * 질의는 실제 SearchCore(글자 근거 + 의미 근거 + SearchRanker)로 돌린다. 첫 화면 = 날짜 묶음 순서 그대로(접힌 "그 밖의 결과" 제외).
 *
 * 인자: cpu=1 CPU 경로로(ModelRuntime forceCpu), limit=N 앞 N 장만. 결과: files/coco/result-<npu|cpu>.json + logcat Potoq/Measure.
 * 벡터는 files/coco/vec-<path>.bin 에 저장해 두고 다시 쓴다.
 */
class CocoHit10Test {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val args = InstrumentationRegistry.getArguments()
    private val ext = context.getExternalFilesDir(null)!!
    private val coco = File(ext, "coco")
    private val modelRoot = File(ext, args.getString("bundle") ?: "potoq-models-v1")
    private val cpu = args.getString("cpu") == "1"
    private val tag = if (cpu) "cpu" else "npu"

    private fun bundle(): InstalledModelBundle = InstalledModelBundle(
        bundleId = "potoq-models-v1",
        root = modelRoot,
        manifestSha256 = "coco-hit10",
        textEmbed = File(modelRoot.parentFile, "potoq-models-v1.manifest.json").takeIf { it.isFile }?.let {
            val t = JSONObject(it.readText()).getJSONObject("textEmbed")
            TextEmbedQuant(t.getDouble("u16Scale"), t.getInt("u16ZeroPoint"))
        } ?: TextEmbedQuant(0.00024010967172216624, 34907),
    )

    private fun runtime(): ModelRuntime {
        val files = object : ModelFiles {
            override val installed: StateFlow<InstalledModelBundle?> = MutableStateFlow(bundle())
            override suspend fun reportUnusable(asset: ModelAsset, problem: ModelFileProblem, detail: String) =
                error("reportUnusable $asset $problem $detail")
        }
        return ModelRuntime(context, files, forceCpu = cpu)
    }

    private fun measure(key: String, value: Any) = android.util.Log.i("Potoq/Measure", "$key=$value")

    init {
        app.potoq.core.common.log.PotoqLog.sink = app.potoq.core.common.log.PotoqLog.Sink { p, tag, msg, e ->
            android.util.Log.println(p.ordinal + 3, tag, msg + (e?.let { "\n" + android.util.Log.getStackTraceString(it) } ?: ""))
        }
    }

    @Test fun hit10() = runBlocking {
        assumeTrue("COCO 없음: $coco", File(coco, "queries.json").isFile && File(coco, "val2017").isDirectory)
        assumeTrue("모델 없음: $modelRoot", File(modelRoot, "siglip2/image_encoder.onnx").isFile)
        val limit = args.getString("limit")?.toInt() ?: Int.MAX_VALUE
        val images = File(coco, "val2017").listFiles { f -> f.name.endsWith(".jpg") }!!.sortedBy { it.name }.take(limit)
        val ids = images.map { it.nameWithoutExtension.toLong() }
        val rt = runtime()

        // 1) 벡터(저장본이 있으면 다시 쓴다)
        val vecFile = File(coco, "vec-$tag.bin")
        val vecs = readVecs(vecFile)?.takeIf { v -> ids.all { it in v } } ?: run {
            val out = LinkedHashMap<Long, FloatArray>()
            var decodeNs = 0L
            var embedNs = 0L
            for ((i, f) in images.withIndex()) {
                val t0 = System.nanoTime()
                val bmp = embedBitmap(f)
                val t1 = System.nanoTime()
                out[ids[i]] = rt.embedImages(listOf(bmp), HtpPerfMode.BURST)!!.single()
                if (i == 0) {
                    val backend = rt.backends.value[ModelRuntime.FAMILY_IMAGE]
                    measure("$tag.imageBackend", backend.toString())
                    // NPU 측정인데 CPU 로 열렸으면(QNN so 포장·허용 목록 문제) 바로 멈춘다.
                    check(cpu || backend == ComputeBackend.NPU) { "image encoder opened on $backend, expected NPU" }
                }
                embedNs += System.nanoTime() - t1
                decodeNs += t1 - t0
                bmp.recycle()
                if (i % 500 == 0) measure("$tag.progress", "$i/${images.size}")
            }
            measure("$tag.decodeMsPerImage", "%.2f".format(decodeNs / 1e6 / images.size))
            measure("$tag.embedMsPerImage", "%.2f".format(embedNs / 1e6 / images.size))
            writeVecs(vecFile, out)
            out
        }
        measure("$tag.backends", rt.backends.value)

        // 2) DB + 색인(이 테스트 전용 이름, 끝나면 지운다)
        val dbName = "coco-hit10.db"
        context.deleteDatabase(dbName)
        val db = PotoqDatabases.build(context, kotlinx.coroutines.Dispatchers.IO, dbName)
        val dir = File(context.cacheDir, "coco-index").apply { deleteRecursively() }
        try {
            insertRows(db, ids)
            val index = VectorIndex(dir, db.indexDao(), NativeVectorKernel)
            for (id in ids) index.put(id, listOf(vecs.getValue(id)), ComputeBackend.NPU)
            val core = SearchCore(db.mediaDao(), db.indexDao(), db.indexQueryDao(), index, rt, rt, Clock.SYSTEM, app.potoq.core.data.library.AlbumScopes(db.albumDao(), Clock.SYSTEM))

            // 3) 질의
            val root = JSONObject(File(coco, "queries.json").readText())
            val qs = root.getJSONArray("queries")
            val idSet = ids.toHashSet()
            val rows = JSONArray()
            val agg = HashMap<String, IntArray>() // kind → [n, hit1, hit5, hit10, p10x1000, wrong3, rankedHit10, rankedP10x100, screenLen]
            var queryNs = 0L
            var nQueries = 0
            for (i in 0 until qs.length()) {
                val q = qs.getJSONObject(i)
                val rel = q.getJSONArray("relevant").let { a -> (0 until a.length()).map { a.getLong(it) }.filter { it in idSet }.toHashSet() }
                if (rel.size < 3) continue
                for (lang in listOf("ko", "en")) {
                    val text = q.optString(lang).takeIf { it.isNotEmpty() && it != "null" } ?: continue
                    val t0 = System.nanoTime()
                    val (screen, pure) = search(core, text)
                    queryNs += System.nanoTime() - t0
                    nQueries++
                    val kind = q.getString("kind") + if (lang == "en") "/en" else ""
                    val a = agg.getOrPut(kind) { IntArray(9) }
                    val top = screen.take(10)
                    a[0]++
                    if (top.take(1).any { it in rel }) a[1]++
                    if (top.take(5).any { it in rel }) a[2]++
                    if (top.any { it in rel }) a[3]++
                    a[4] += top.count { it in rel } * 100
                    if (top.take(3).none { it in rel }) a[5]++
                    if (pure.take(10).any { it in rel }) a[6]++
                    a[7] += pure.take(10).count { it in rel } * 10
                    a[8] += top.size
                    rows.put(JSONObject().put("id", q.getString("id")).put("lang", lang).put("q", text).put("rel", rel.size)
                        .put("top10", JSONArray(top)).put("hit10", top.any { it in rel })
                        .put("rankedHit10", pure.take(10).any { it in rel }).put("rankedTop10", JSONArray(pure.take(10))))
                }
            }
            val summary = JSONObject()
            fun put(name: String, a: IntArray) {
                val n = a[0].toDouble()
                summary.put(name, JSONObject().put("n", a[0]).put("hit1", a[1] / n).put("hit5", a[2] / n).put("hit10", a[3] / n)
                    .put("p10", a[4] / 1000.0 / n).put("wrongTop3", a[5] / n)
                    .put("rankedHit10", a[6] / n).put("rankedP10", a[7] / 100.0 / n).put("screenLen", a[8] / n))
                measure("$tag.$name", "n=${a[0]} hit1=%.3f hit5=%.3f hit10=%.3f p10=%.3f wrong3=%.3f rankedHit10=%.3f rankedP10=%.3f screen=%.1f".format(
                    a[1] / n, a[2] / n, a[3] / n, a[4] / 1000.0 / n, a[5] / n, a[6] / n, a[7] / 100.0 / n, a[8] / n))
            }
            fun sum(keys: List<String>) = IntArray(9) { j -> keys.sumOf { agg.getValue(it)[j] } }
            agg.keys.sorted().forEach { put(it, agg.getValue(it)) }
            val ko = agg.keys.filter { !it.endsWith("/en") }
            put("overall-ko", sum(ko))
            put("QA-ko", sum(ko.filter { it.startsWith("QA") }))
            put("QB-ko", sum(ko.filter { it.startsWith("QB") }))
            val twins = agg.keys.filter { it.endsWith("/en") }
            if (twins.isNotEmpty()) {
                put("twins-en", sum(twins))
                put("twins-ko", sum(twins.map { it.removeSuffix("/en") }))
            }
            measure("$tag.queryMs", "%.1f".format(queryNs / 1e6 / nQueries))
            File(coco, "result-$tag-${ids.size}.json").writeText(
                JSONObject().put("path", tag).put("images", ids.size).put("backends", rt.backends.value.toString())
                    .put("summary", summary).put("queries", rows).toString(),
            )
        } finally {
            db.close()
            context.deleteDatabase(dbName)
            dir.deleteRecursively()
            rt.close()
        }
    }

    /** 앱 검색과 같은 계산(RealSearchRepository.compute 의 COMPLETE). 반환 = (첫 화면 순서, 점수 순서). */
    private suspend fun search(core: SearchCore, text: String): Pair<List<Long>, List<Long>> {
        val q = SearchQuery(text)
        val allow = core.allowed(q).associateBy { it.mediaId }
        val cands = core.textCandidates(q.text, q, allow) + core.semanticCandidates(q.text, allow).orEmpty()
        val r = core.rank(q, cands, conditionOnly = false)
        val screen = r.groups.flatMap { g -> g.hits.map { it.c.mediaId } }
        // 점수 순서, 접힌 "그 밖의 결과" 포함(순위 자체의 품질).
        val pure = (r.groups.flatMap { it.hits } + r.others).sortedByDescending { it.score }.map { it.c.mediaId }
        return screen to pure
    }

    /** 사진 5천 장을 2년(730일)에 흩는다(하루 평균 약 7장, id 로 정해진다). */
    private suspend fun insertRows(db: PotoqDatabase, ids: List<Long>) {
        val zone = ZoneId.systemDefault()
        val start = LocalDate.of(2024, 1, 1)
        val rows = ids.map { id ->
            val date = start.plusDays(Math.floorMod(id * 2654435761L, 730L))
            val ms = date.atStartOfDay(zone).toInstant().toEpochMilli() + Math.floorMod(id * 40503L, 86_000_000L)
            val name = "%012d.jpg".format(id)
            MediaEntity(
                id = id, volumeName = "external_primary", mediaType = MediaTypes.IMAGE, mime = "image/jpeg", displayName = name,
                relativePath = "DCIM/Camera/", bucketId = 1L, bucketName = "Camera", dateTaken = ms, dateAdded = ms / 1000,
                dateModified = ms / 1000, generationModified = id, sortKey = ms,
                dayKey = date.year * 10000 + date.monthValue * 100 + date.dayOfMonth, monthKey = date.year * 100 + date.monthValue,
                sizeBytes = 200_000, width = 640, height = 480, orientation = 0, durationMs = null, isFavorite = false,
                source = SourceCodes.CAMERA, screenshotApp = null, mediaSig = MediaSignatures.of("DCIM/Camera/", name, 200_000, ms),
            )
        }
        rows.chunked(2_000).forEach { chunk -> db.write { db.mediaDao().upsert(chunk) } }
    }

    /** AndroidMediaDecoder 의 임베딩 입력 절차와 같게(파일 경로로 열 뿐). */
    private fun embedBitmap(f: File): Bitmap {
        val req = DecodeRequest(embed = true)
        val decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.setTargetSampleSize(AndroidMediaDecoder.sampleSize(info.size.width, info.size.height, req))
            d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }.let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
        var cur = decoded
        repeat(AndroidMediaDecoder.embedHalvings(decoded.width, decoded.height)) {
            val next = Bitmap.createScaledBitmap(cur, (cur.width / 2).coerceAtLeast(1), (cur.height / 2).coerceAtLeast(1), true)
            if (cur !== decoded) cur.recycle()
            cur = next
        }
        val out = Bitmap.createScaledBitmap(cur, AndroidMediaDecoder.EMBED_SIDE, AndroidMediaDecoder.EMBED_SIDE, true)
        if (cur !== out) cur.recycle()
        if (decoded !== out && decoded !== cur) decoded.recycle()
        return out
    }

    private fun readVecs(f: File): Map<Long, FloatArray>? = runCatching {
        if (!f.isFile) return null
        DataInputStream(f.inputStream().buffered()).use { inp ->
            val n = inp.readInt()
            (0 until n).associate { inp.readLong() to FloatArray(768) { inp.readFloat() } }
        }
    }.getOrNull()

    private fun writeVecs(f: File, v: Map<Long, FloatArray>) {
        DataOutputStream(f.outputStream().buffered()).use { out ->
            out.writeInt(v.size)
            for ((id, x) in v) { out.writeLong(id); x.forEach(out::writeFloat) }
        }
    }

    /**
     * OCR 긴 캡처 조각 검출(OcrTiling): 세로로 긴 합성 캡처(1080×H, 가상 문구 줄)를 그려 실제 OCR 로 읽고
     * 넣은 문구 재현율·시간을 잰다. 개인 정보 없음(문구는 여기서 만든다).
     */
    @Test fun ocrTallScreenshots() = runBlocking {
        assumeTrue("모델 없음: $modelRoot", File(modelRoot, "ocr/det.onnx").isFile || File(modelRoot, "siglip2/image_encoder.onnx").isFile)
        val rt = runtime()
        val words = listOf("포톡상회", "주문번호 A1234", "배송 완료", "합계 48,000원", "서울우유", "감가상각", "도시락 지참", "반품 접수",
            "세금계산서", "근무표 3월", "회의실 예약", "택배 도착", "쿠폰 사용", "결제 승인", "적립 포인트", "영수증 출력")
        try {
            for (h in listOf(2400, 4000, 6000)) {
                val lines = words.indices.map { i -> words[(i + h / 100) % words.size] + " " + (i + 1) }
                val bmp = tall(1080, h, lines)
                val t0 = System.nanoTime()
                val got = rt.recognize(bmp, HtpPerfMode.BURST) ?: error("ocr not available")
                val ms = (System.nanoTime() - t0) / 1_000_000
                val all = TextNormalizer.normalize(got.joinToString("\n") { it.text })
                val found = lines.count { all.contains(TextNormalizer.normalize(it)) }
                measure("ocrTall.$h", "found=$found/${lines.size} lines=${got.size} ms=$ms backend=${rt.backends.value["ocr"]}")
                bmp.recycle()
            }
        } finally {
            rt.close()
        }
    }

    private fun tall(w: Int, h: Int, lines: List<String>): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 48f }
        val step = h.toFloat() / (lines.size + 1)
        lines.forEachIndexed { i, s -> c.drawText(s, 60f, step * (i + 1), p) }
        return bmp
    }
}
