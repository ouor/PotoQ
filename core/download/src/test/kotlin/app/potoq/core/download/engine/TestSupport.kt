package app.potoq.core.download.engine

import app.potoq.core.download.BundleSpec
import app.potoq.core.download.Compression
import app.potoq.core.download.ModelFile
import app.potoq.core.download.db.DownloadFileDao
import app.potoq.core.download.db.DownloadFileEntity
import app.potoq.core.download.db.NetworkLogEntity
import app.potoq.core.download.toHex
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import kotlin.random.Random

internal fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

internal fun gzip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()

/** 시험용 파일: 원본·압축본과 manifest 항목. */
internal class TestAsset(val path: String, size: Int, seed: Int) {
    val raw: ByteArray = Random(seed).nextBytes(size)
    val gz: ByteArray = gzip(raw)

    fun modelFile(url: String, compressedSha: String = sha(gz)) =
        ModelFile(path, raw.size.toLong(), sha(raw), listOf(url), Compression.GZIP, gz.size.toLong(), compressedSha)
}

internal fun spec(host: String, vararg files: ModelFile) = BundleSpec("test-bundle", files.toList(), setOf(host), requireHttps = false)

internal class MemoryFileDao : DownloadFileDao {
    val rows = linkedMapOf<String, DownloadFileEntity>()
    override suspend fun forBundle(bundleId: String) = rows.values.filter { it.bundleId == bundleId }
    override suspend fun get(bundleId: String, path: String) = rows[path]?.takeIf { it.bundleId == bundleId }
    override suspend fun upsert(entity: DownloadFileEntity) {
        rows[entity.path] = entity
    }
    override suspend fun clear() = rows.clear()
}

internal class MemoryRecorder : NetworkRecorder {
    val entries = mutableListOf<NetworkLogEntity>()
    override suspend fun record(entry: NetworkLogEntity) {
        entries += entry
    }
}
