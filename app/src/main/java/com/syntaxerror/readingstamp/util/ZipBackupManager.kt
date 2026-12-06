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
        var manifest: BackupManifest? = null
        val importedAudio = mutableMapOf<String, String>()
        val importedPhotos = mutableMapOf<String, String>()

        val input = context.contentResolver.openInputStream(uri)
            ?: return@withContext BackupResult(false, "선택한 파일을 열 수 없어요.")

        try {
            ZipInputStream(BufferedInputStream(input)).use { zip ->
                var entry: ZipEntry? = zip.nextEntry
                while (entry != null) {
                    val current = entry
                    val name = current.name
                    when {
                        name == MANIFEST_NAME -> {
                            val text = zip.readBytes().toString(Charsets.UTF_8)
                            manifest = json.decodeFromString<BackupManifest>(text)
                        }

                        name.startsWith("$AUDIO_DIR/") && !current.isDirectory -> {
                            val original = name.removePrefix("$AUDIO_DIR/")
                            files.importAudio(zip, original)?.let { importedAudio[original] = it }
                        }

                        name.startsWith("$PHOTO_DIR/") && !current.isDirectory -> {
                            val original = name.removePrefix("$PHOTO_DIR/")
                            files.importPhoto(zip, original)?.let { importedPhotos[original] = it }
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } catch (t: Throwable) {
            return@withContext BackupResult(false, "백업 파일을 읽지 못했어요: ${t.message ?: "알 수 없는 오류"}")
        }

        val data = manifest ?: return@withContext BackupResult(
            false,
            "ReadingStamp 백업 파일이 아니에요."
        )
        if (data.schemaVersion > BackupManifest.SCHEMA_VERSION) {
            return@withContext BackupResult(false, "더 새로운 버전에서 만든 백업이에요. 앱을 업데이트해 주세요.")
        }

        // 프로필 매핑: 같은 이름이 있으면 그대로 쓰고, 없으면 새로 만든다.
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
    }
}
