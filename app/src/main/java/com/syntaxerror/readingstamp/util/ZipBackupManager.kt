package com.syntaxerror.readingstamp.util

import android.content.Context
import android.net.Uri
import com.syntaxerror.readingstamp.BuildConfig
import com.syntaxerror.readingstamp.data.local.ChildProfileEntity
import com.syntaxerror.readingstamp.data.local.ReadingSessionEntity
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.StickerType
import com.syntaxerror.readingstamp.data.repository.ReadingRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

// ------------------------------------------------------------------ 백업 모델

@Serializable
data class BackupManifest(
    val schemaVersion: Int = SCHEMA_VERSION,
    val appVersion: String = "1.0.0",
    val exportedAt: Long = 0L,
    val profiles: List<BackupProfile> = emptyList(),
    val sessions: List<BackupSession> = emptyList()
) {
    companion object {
        const val SCHEMA_VERSION = 1
    }
}

@Serializable
data class BackupProfile(
    val id: Long,
    val name: String,
    val dailyGoalMin: Int,
    val weeklyGoalDays: Int,
    val createdAt: Long
)

@Serializable
data class BackupSession(
    val profileId: Long,
    val date: String,
    val category: String,
    val title: String,
    val audioFile: String? = null,
    val durationSec: Int = 0,
    val photoFiles: List<String> = emptyList(),
    val extractedText: String? = null,
    val parentChecked: Boolean = false,
    val stickerType: String = "NONE",
    val parentNote: String? = null,
    /** 부모 확인 시각(ms). v1.2 백업부터 포함되며, 예전 백업에는 없다. */
    val checkedAt: Long? = null,
    val selfRating: Int = 0,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

data class BackupResult(
    val success: Boolean,
    val message: String,
    val sessionCount: Int = 0,
    val missingFiles: Int = 0
)

/**
 * Room 데이터(JSON) + 녹음(.m4a) + 사진(.jpg)을 하나의 ZIP으로 내보내고 가져온다.
 * 서버 없이 기기 안에서만 도는 로컬 백업/복원이다.
 */
class ZipBackupManager(
    private val context: Context,
    private val repository: ReadingRepository,
    private val files: FileStore
) {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    suspend fun exportTo(uri: Uri): BackupResult = withContext(Dispatchers.IO) {
        val profiles = repository.getProfiles()
        val sessions = repository.getAllForBackup()
        if (sessions.isEmpty() && profiles.isEmpty()) {
            return@withContext BackupResult(false, "내보낼 기록이 없어요.")
        }

        val manifest = BackupManifest(
            schemaVersion = BackupManifest.SCHEMA_VERSION,
            appVersion = BuildConfig.VERSION_NAME,
            exportedAt = System.currentTimeMillis(),
            profiles = profiles.map {
                BackupProfile(
                    id = it.id,
                    name = it.name,
                    dailyGoalMin = it.dailyGoalMin,
                    weeklyGoalDays = it.weeklyGoalDays,
                    createdAt = it.createdAt
                )
            },
            sessions = sessions.map {
                BackupSession(
                    profileId = it.profileId,
                    date = it.date,
                    category = it.category.code,
                    title = it.title,
                    audioFile = it.audioPath,
                    durationSec = it.durationSec,
                    photoFiles = it.photoPaths,
                    extractedText = it.extractedText,
                    parentChecked = it.parentChecked,
                    stickerType = it.stickerType.name,
                    parentNote = it.parentNote,
                    checkedAt = it.checkedAt,
                    selfRating = it.selfRating,
                    createdAt = it.createdAt,
                    updatedAt = it.updatedAt
                )
            }
        )

        val stream = context.contentResolver.openOutputStream(uri)
            ?: return@withContext BackupResult(false, "선택한 위치에 파일을 만들 수 없어요.")

        var copiedAudio = 0
        var copiedPhotos = 0
        try {
            BufferedOutputStream(stream).use { buffered ->
                ZipOutputStream(buffered).use { zip ->
                    zip.putNextEntry(ZipEntry(MANIFEST_NAME))
                    zip.write(json.encodeToString(manifest).toByteArray(Charsets.UTF_8))
                    zip.closeEntry()

                    sessions.forEach { session ->
                        session.audioPath?.let { name ->
                            files.resolveAudio(name)?.let { file ->
                                putFile(zip, "$AUDIO_DIR/$name", file)
                                copiedAudio++
                            }
                        }
                        session.photoPaths.forEach { name ->
                            files.resolvePhoto(name)?.let { file ->
                                putFile(zip, "$PHOTO_DIR/$name", file)
                                copiedPhotos++
                            }
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            return@withContext BackupResult(false, "백업을 만들지 못했어요: ${t.message ?: "알 수 없는 오류"}")
        }

        BackupResult(
            success = true,
            message = "백업 완료 · 기록 ${sessions.size}건, 녹음 ${copiedAudio}개, 사진 ${copiedPhotos}장",
            sessionCount = sessions.size
        )
    }

    suspend fun importFrom(uri: Uri): BackupResult = withContext(Dispatchers.IO) {
        // ZIP을 보관 폴더에 바로 풀면 잘못된 백업으로 실패했을 때 미디어 찌꺼기가 남는다.
        // 그래서 앱 캐시의 임시 폴더에 먼저 풀고, manifest 검증을 통과했을 때만 보관 폴더로 옮긴다.
        val staging = File(context.cacheDir, "backup_import_${System.currentTimeMillis()}")
        try {
            if (!staging.exists() && !staging.mkdirs()) {
                return@withContext BackupResult(false, "백업을 풀 임시 공간을 만들지 못했어요.")
            }

            val input = context.contentResolver.openInputStream(uri)
                ?: return@withContext BackupResult(false, "선택한 파일을 열 수 없어요.")

            try {
                input.use { stream -> extractToStaging(stream, staging) }
            } catch (t: Throwable) {
                return@withContext BackupResult(false, "백업 파일을 읽지 못했어요: ${t.message ?: "알 수 없는 오류"}")
            }

            // 1) manifest 먼저 검증한다. 여기서 실패하면 보관 폴더는 손대지 않고 임시 폴더만 지운다.
            val manifestFile = File(staging, MANIFEST_NAME)
            val data = (if (manifestFile.isFile) {
                runCatching {
                    json.decodeFromString<BackupManifest>(manifestFile.readText(Charsets.UTF_8))
                }.getOrNull()
            } else {
                null
            }) ?: return@withContext BackupResult(false, "또박리딩 백업 파일이 아니에요.")

            if (data.schemaVersion > BackupManifest.SCHEMA_VERSION) {
                return@withContext BackupResult(false, "더 새로운 버전에서 만든 백업이에요. 앱을 업데이트해 주세요.")
            }

            // 2) 검증을 통과한 미디어만 실제 보관 폴더로 옮긴다.
            val importedAudio = mutableMapOf<String, String>()
            val importedPhotos = mutableMapOf<String, String>()
            File(staging, AUDIO_DIR).listFiles()
                ?.filter { it.isFile }
                ?.sortedBy { it.name }
                ?.forEach { file ->
                    file.inputStream().use { stream ->
                        files.importAudio(stream, file.name)?.let { importedAudio[file.name] = it }
                    }
                }
            File(staging, PHOTO_DIR).listFiles()
                ?.filter { it.isFile }
                ?.sortedBy { it.name }
                ?.forEach { file ->
                    file.inputStream().use { stream ->
                        files.importPhoto(stream, file.name)?.let { importedPhotos[file.name] = it }
                    }
                }

            // 3) 프로필 매핑: 같은 이름이 있으면 그대로 쓰고, 없으면 새로 만든다.
            val existingByName = repository.getProfiles().associateBy { it.name }
            val profileIdMap = mutableMapOf<Long, Long>()
            val createdByName = mutableMapOf<String, Long>()

            data.profiles.forEach { profile ->
                val mapped = existingByName[profile.name]?.id
                    ?: createdByName[profile.name]
                    ?: repository.insertImportedProfile(
                        ChildProfileEntity(
                            name = profile.name,
                            dailyGoalMin = profile.dailyGoalMin,
                            weeklyGoalDays = profile.weeklyGoalDays,
                            createdAt = profile.createdAt
                        )
                    ).also { createdByName[profile.name] = it }
                profileIdMap[profile.id] = mapped
            }

            val fallbackProfileId = profileIdMap.values.firstOrNull()
                ?: existingByName.values.firstOrNull()?.id
                ?: repository.ensureDefaultProfile()

            var missingFiles = 0
            val sessions = data.sessions.mapNotNull { session ->
                val profileId = profileIdMap[session.profileId] ?: fallbackProfileId
                val audioName = session.audioFile?.let { original ->
                    importedAudio[original] ?: run { missingFiles++; null }
                }
                val photoNames = session.photoFiles.mapNotNull { original ->
                    importedPhotos[original] ?: run { missingFiles++; null }
                }
                ReadingSessionEntity(
                    profileId = profileId,
                    date = session.date,
                    category = ReadingCategory.fromCode(session.category),
                    title = session.title,
                    audioPath = audioName,
                    durationSec = session.durationSec,
                    photoPaths = photoNames,
                    extractedText = session.extractedText,
                    parentChecked = session.parentChecked,
                    stickerType = StickerType.fromName(session.stickerType),
                    parentNote = session.parentNote,
                    checkedAt = session.checkedAt,
                    selfRating = session.selfRating.coerceIn(0, 3),
                    createdAt = session.createdAt,
                    updatedAt = session.updatedAt
                )
            }

            repository.insertImportedSessions(sessions)

            BackupResult(
                success = true,
                message = buildString {
                    append("복원 완료 · 기록 ${sessions.size}건")
                    if (missingFiles > 0) append(" (파일 ${missingFiles}개는 백업에 없어 제외)")
                },
                sessionCount = sessions.size,
                missingFiles = missingFiles
            )
        } finally {
            runCatching { staging.deleteRecursively() }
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
    }
}
