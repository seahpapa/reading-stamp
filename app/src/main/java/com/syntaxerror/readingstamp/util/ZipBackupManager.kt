package com.syntaxerror.readingstamp.util

import android.content.Context
import android.net.Uri
import com.syntaxerror.readingstamp.BuildConfig
import com.syntaxerror.readingstamp.data.migration.RowSet
import com.syntaxerror.readingstamp.data.repository.MediaPlacer
import com.syntaxerror.readingstamp.data.repository.ReadingRepository
import com.syntaxerror.readingstamp.data.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** 화면에 보일 백업 결과. */
data class BackupResult(
    val success: Boolean,
    val message: String,
    val sessionCount: Int = 0,
    val missingFiles: Int = 0
)

/** 백업을 만들거나 불러오지 못한 까닭. [message]는 화면에 그대로 보인다. */
class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * 기록(manifest.json, [BackupManifestV2]) + 녹음 + 사진 축소본을 하나의 ZIP으로 내보내고 불러온다.
 * 서버 없이 기기 안에서만 도는 로컬 백업이다.
 *
 * 불러오기는 기존 기록에 더한다. 기록은 모두 지금 아이에게 붙고, 이미 있는 행(같은 UUID)은 건너뛴다. 이 기기에서 지운
 * 기록도 되살리지 않고 건너뛰며, 그 수를 따로 알린다. 1.2까지 만든 v1 백업도 읽는다.
 */
class ZipBackupManager(
    private val context: Context,
    private val repository: ReadingRepository,
    private val files: FileStore,
    private val settings: SettingsRepository
) {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    suspend fun exportTo(uri: Uri): BackupResult = withContext(Dispatchers.IO) {
        try {
            val stream = context.contentResolver.openOutputStream(uri)
                ?: return@withContext BackupResult(false, "선택한 위치에 파일을 만들 수 없어요.")
            val report = stream.use { writeBackup(it) }
            BackupResult(
                success = true,
                message = "백업 완료 · 기록 ${report.sessions}건, 녹음 ${report.audioFiles}개, 사진 ${report.photoFiles}장",
                sessionCount = report.sessions
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: BackupException) {
            BackupResult(false, e.message.orEmpty())
        } catch (e: Exception) {
            BackupResult(false, "백업을 만들지 못했어요: ${e.message ?: "알 수 없는 오류"}")
        }
    }

    suspend fun importFrom(uri: Uri): BackupResult = withContext(Dispatchers.IO) {
        try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: return@withContext BackupResult(false, "선택한 파일을 열 수 없어요.")
            val report = stream.use { readBackup(it) }
            BackupResult(
                success = true,
                message = importMessage(report),
                sessionCount = report.added,
                missingFiles = report.missingFiles
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: BackupException) {
            BackupResult(false, e.message.orEmpty())
        } catch (e: Exception) {
            BackupResult(false, "백업을 불러오지 못했어요: ${e.message ?: "알 수 없는 오류"}")
        }
    }

    /**
     * 지워지지 않은 모든 행을 v2 manifest로 쓰고, 그 행이 가리키는 녹음·사진 축소본 파일을 함께 ZIP으로 [out]에 쓴다.
     * 보관 폴더에 없는 파일은 넣지 않는다(불러올 때 빠진 파일로 센다). [out]은 닫지 않는다.
     * 아이도 기록도 없으면 [BackupException]이다.
     */
    suspend fun writeBackup(out: OutputStream): ExportReport = withContext(Dispatchers.IO) {
        val rows = repository.exportRows()
        if (rows.children.isEmpty() && rows.sessions.isEmpty()) {
            throw BackupException("내보낼 기록이 없어요.")
        }
        val manifest = rows.toManifestV2(
            appVersion = BuildConfig.VERSION_NAME,
            exportedAt = System.currentTimeMillis()
        )

        val zip = ZipOutputStream(BufferedOutputStream(out))
        zip.putNextEntry(ZipEntry(MANIFEST_NAME))
        zip.write(json.encodeToString(manifest).toByteArray(Charsets.UTF_8))
        zip.closeEntry()
        // 같은 파일을 가리키는 행이 여럿일 수 있다(옮겨 온 같은 기록 쌍). 파일은 한 번만 넣는다.
        var audioFiles = 0
        for (name in rows.recordings.map { it.fileName }.distinct()) {
            val file = files.resolveAudio(name) ?: continue
            putFile(zip, "$AUDIO_DIR/$name", file)
            audioFiles++
        }
        var photoFiles = 0
        for (name in rows.photos.map { it.fileName }.distinct()) {
            val file = files.resolvePhoto(name) ?: continue
            putFile(zip, "$PHOTO_DIR/$name", file)
            photoFiles++
        }
        zip.finish()
        zip.flush()

        ExportReport(sessions = rows.sessions.size, audioFiles = audioFiles, photoFiles = photoFiles)
    }

    /**
     * [input]의 백업 ZIP(v1·v2)을 기존 기록에 더한다.
     * - ZIP은 앱 캐시의 임시 폴더에 먼저 푼다. manifest를 확인하기 전에는 DB와 보관 폴더를 건드리지 않는다.
     * - 기록은 모두 지금 아이에게 붙고, 이미 있는 행은 건너뛴다([ReadingRepository.importRows], 한 트랜잭션).
     * - 녹음·사진은 실제로 넣는 행이 가리키는 것만 보관 폴더로 복사한다. 같은 이름의 파일이 있으면 덮어쓰지 않고
     *   새 이름으로 복사한다. DB에 넣다가 실패하면 이번에 복사한 파일만 지운다.
     * 백업 파일이 아니거나 더 새로운 형식이면 [BackupException]이다.
     */
    suspend fun readBackup(input: InputStream): ImportReport = withContext(Dispatchers.IO) {
        val staging = File(context.cacheDir, "backup_import_${System.currentTimeMillis()}")
        try {
            if (!staging.isDirectory && !staging.mkdirs()) {
                throw BackupException("백업을 풀 임시 공간을 만들지 못했어요.")
            }
            try {
                extractToStaging(input, staging)
            } catch (e: Exception) {
                throw BackupException("백업 파일을 읽지 못했어요: ${e.message ?: "알 수 없는 오류"}", e)
            }

            val rows = readManifest(File(staging, MANIFEST_NAME))
            val childId = currentChildId()
            val media = StagedMedia(staging)
            // 시작한 가져오기는 끝까지 한다. 중간에 취소되면 커밋된 행이 가리키는 파일까지 지울 수 있기 때문이다.
            val counts = withContext(NonCancellable) {
                try {
                    repository.importRows(rows, childId, media)
                } catch (e: Throwable) {
                    media.deleteCopied()
                    throw e
                }
            }
            ImportReport(
                added = counts.added,
                skipped = counts.skipped,
                missingFiles = media.missingFiles,
                deletedSkipped = counts.deletedSkipped
            )
        } finally {
            runCatching { staging.deleteRecursively() }
        }
    }

    /** 지금 아이: 설정이 가리키는 지워지지 않은 아이. 없으면 기록이 가장 최근인 아이다([ReadingRepository.resolveActiveChild]). */
    private suspend fun currentChildId(): String =
        repository.resolveActiveChild(settings.current().activeChildId)

    /** manifest를 읽어 넣을 행으로 바꾼다. v1은 옛 기록 변환을 거친다. */
    private fun readManifest(file: File): RowSet {
        if (!file.isFile) throw BackupException(NOT_A_BACKUP)
        val text = file.readText(Charsets.UTF_8)
        val version = decode<BackupHeader>(text).schemaVersion
        if (version > BackupManifestV2.SCHEMA_VERSION) {
            throw BackupException("더 새로운 버전에서 만든 백업이에요. 앱을 업데이트해 주세요.")
        }
        return if (version == BackupManifestV2.SCHEMA_VERSION) {
            decode<BackupManifestV2>(text).toRows()
        } else {
            decode<BackupManifestV1>(text).toRows()
        }
    }

    private inline fun <reified T> decode(text: String): T = try {
        json.decodeFromString<T>(text)
    } catch (e: IllegalArgumentException) {
        // SerializationException도 여기로 온다: JSON이 아니거나 모양이 다르다.
        throw BackupException(NOT_A_BACKUP, e)
    }

    /**
     * 임시 폴더에 푼 녹음·사진을 보관 폴더로 복사한다. 저장소는 실제로 넣을 행의 파일만 묻는다.
     * - 보관 폴더에 같은 이름이 없으면 그 이름으로, 있으면 새 이름으로 복사한다. 있던 파일은 덮어쓰지 않는다.
     * - 같은 이름을 여러 행이 가리키면(옮겨 온 같은 기록 쌍) 한 번만 복사하고 같은 이름을 돌려준다.
     * - 백업에 없는 파일은 [missingFiles]로 센다. 행은 그대로 넣고 보관 폴더에 없는 이름을 담는다
     *   (화면은 '녹음 파일을 찾을 수 없어요'를 보인다). 경로가 든 이름은 임시 폴더 밖을 읽을 수 있어 없는 파일로 본다.
     */
    private inner class StagedMedia(private val staging: File) : MediaPlacer {

        private val audioNames = HashMap<String, String>()
        private val photoNames = HashMap<String, String>()
        private val copied = ArrayList<File>()

        var missingFiles = 0
            private set

        override fun placeAudio(name: String): String = audioNames.getOrPut(name) {
            place(name, AUDIO_DIR, files.audioDir, FALLBACK_AUDIO_NAME, files::uniqueAudioName, files::importAudio)
        }

        override fun placePhoto(name: String): String = photoNames.getOrPut(name) {
            place(name, PHOTO_DIR, files.photoDir, FALLBACK_PHOTO_NAME, files::uniquePhotoName, files::importPhoto)
        }

        /** 이번에 복사한 파일만 지운다. 원래 있던 파일은 건드리지 않는다. */
        fun deleteCopied() {
            copied.forEach { runCatching { it.delete() } }
        }

        private fun place(
            name: String,
            folder: String,
            targetDir: File,
            fallbackName: String,
            freeName: (String) -> String,
            copy: (InputStream, String) -> String?
        ): String {
            val plain = name.takeIf(::isPlainFileName)
            val source = plain?.let { File(staging, "$folder/$it") }?.takeIf { it.isFile && it.length() > 0 }
            if (plain == null || source == null) {
                missingFiles++
                return freeName(plain ?: fallbackName)
            }
            val stored = source.inputStream().use { copy(it, plain) }
                ?: throw IOException("백업의 파일을 보관 폴더로 옮기지 못했어요: $plain")
            copied += File(targetDir, stored)
            return stored
        }
    }

    /**
     * ZIP을 임시 폴더에 푼다.
     * 항목 이름은 manifest.json / audio/<파일> / photos/<파일>만 허용하고,
     * `../` 같은 경로 이탈과 절대 경로는 버린다. 압축 폭탄에 대비해 총 풀린 용량도 제한한다.
     */
    private fun extractToStaging(input: InputStream, staging: File): Int {
        var extracted = 0
        var totalBytes = 0L
        ZipInputStream(BufferedInputStream(input)).use { zip ->
            var entry: ZipEntry? = zip.nextEntry
            while (entry != null) {
                val safeName = safeEntryPath(entry.name)
                if (!entry.isDirectory && safeName != null) {
                    val target = File(staging, safeName)
                    target.parentFile?.mkdirs()
                    target.outputStream().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val read = zip.read(buffer)
                            if (read <= 0) break
                            totalBytes += read
                            if (totalBytes > MAX_EXTRACT_BYTES) {
                                throw IOException("백업 파일이 너무 커서 복원할 수 없어요.")
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                    extracted++
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return extracted
    }

    /** ZIP 항목 이름을 경로 이탈 없이 허용된 이름으로 바꾼다. 허용 밖이면 null. */
    private fun safeEntryPath(rawName: String?): String? {
        if (rawName.isNullOrBlank()) return null
        val normalized = rawName.replace('\\', '/').trim()
        if (normalized.startsWith("/")) return null
        val parts = normalized.split('/')
        if (parts.any { it.isBlank() || it == "." || it == ".." }) return null
        return when {
            parts.size == 1 && parts[0] == MANIFEST_NAME -> MANIFEST_NAME
            parts.size == 2 && parts[0] == AUDIO_DIR -> "$AUDIO_DIR/${File(parts[1]).name}"
            parts.size == 2 && parts[0] == PHOTO_DIR -> "$PHOTO_DIR/${File(parts[1]).name}"
            else -> null
        }
    }

    /** 경로 없이 이름만 있는지. manifest의 파일 이름이 임시 폴더나 보관 폴더 밖을 가리키지 못하게 한다. */
    private fun isPlainFileName(name: String): Boolean =
        name.isNotBlank() && name != "." && name != ".." && name.none { it == '/' || it == '\\' || it == '\u0000' }

    private fun putFile(zip: ZipOutputStream, entryName: String, file: File) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        zip.putNextEntry(ZipEntry(entryName))
        file.inputStream().use { input ->
            copy(input, zip, buffer)
        }
        zip.closeEntry()
    }

    @Suppress("SameParameterValue")
    private fun copy(input: InputStream, output: ZipOutputStream, buffer: ByteArray) {
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            output.write(buffer, 0, read)
        }
    }

    companion object {
        const val MANIFEST_NAME = "manifest.json"
        const val AUDIO_DIR = "audio"
        const val PHOTO_DIR = "photos"

        /** 임시 폴더에 풀리는 총 용량 상한(2GB). 넘으면 복원을 중단한다. */
        private const val MAX_EXTRACT_BYTES = 2L * 1024 * 1024 * 1024

        private const val NOT_A_BACKUP = "또박리딩 백업 파일이 아니에요."

        /** manifest의 파일 이름을 쓸 수 없을 때 행에 담을 이름의 바탕. */
        private const val FALLBACK_AUDIO_NAME = "audio.m4a"
        private const val FALLBACK_PHOTO_NAME = "photo.jpg"

        /**
         * 불러오기를 마친 뒤 보일 문구. 이 기기에서 지운 기록이라 되살리지 않은 것과 백업에 없던 파일이 있으면 그 수를
         * 덧붙인다.
         */
        fun importMessage(report: ImportReport): String = buildString {
            append("기록 ${report.added}개를 더했어요. 이미 있던 ${report.skipped}개는 건너뛰었어요.")
            if (report.deletedSkipped > 0) append(" 지운 기록 ${report.deletedSkipped}개는 되살리지 않았어요.")
            if (report.missingFiles > 0) append(" 파일 ${report.missingFiles}개는 찾지 못했어요.")
        }
    }
}
