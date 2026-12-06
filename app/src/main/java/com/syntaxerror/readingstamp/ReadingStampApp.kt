package com.syntaxerror.readingstamp

import android.app.Application
import com.syntaxerror.readingstamp.data.local.AppDatabase
import com.syntaxerror.readingstamp.data.repository.ReadingRepository
import com.syntaxerror.readingstamp.data.repository.SettingsRepository
import com.syntaxerror.readingstamp.util.FileStore
import com.syntaxerror.readingstamp.util.NotificationHelper
import com.syntaxerror.readingstamp.util.ReminderScheduler
import com.syntaxerror.readingstamp.util.ZipBackupManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ReadingStampApp : Application() {

    lateinit var database: AppDatabase
        private set
    lateinit var files: FileStore
        private set
    lateinit var settings: SettingsRepository
        private set
    lateinit var repository: ReadingRepository
        private set
    lateinit var backupManager: ZipBackupManager
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()

        database = AppDatabase.get(this)
        files = FileStore(this)
        settings = SettingsRepository(this)
        repository = ReadingRepository(database.readingDao(), files)
        backupManager = ZipBackupManager(this, repository, files)

        NotificationHelper.createChannel(this)
        ReminderScheduler.sync(this, settings.current())

        appScope.launch {
            val profileId = repository.ensureDefaultProfile()
            if (settings.current().activeProfileId == 0L) {
                settings.setActiveProfile(profileId)
            }
            // 이전 실행에서 남은 고아 파일 정리
            runCatching { repository.cleanupOrphanFiles() }
        }
    }
}
