package com.syntaxerror.readingstamp

import android.app.Application
import android.os.SystemClock
import com.syntaxerror.readingstamp.data.local.AppDatabase
import com.syntaxerror.readingstamp.data.repository.ReadingRepository
import com.syntaxerror.readingstamp.data.repository.SettingsRepository
import com.syntaxerror.readingstamp.data.repository.WordHistoryRepository
import com.syntaxerror.readingstamp.media.recording.RecorderHub
import com.syntaxerror.readingstamp.media.recording.RecorderHubOwner
import com.syntaxerror.readingstamp.media.recording.TakeStore
import com.syntaxerror.readingstamp.security.ParentLock
import com.syntaxerror.readingstamp.security.SharedPrefsParentLockStorage
import com.syntaxerror.readingstamp.security.SystemLockClock
import com.syntaxerror.readingstamp.translate.MlKitTranslationEngine
import com.syntaxerror.readingstamp.translate.WordTranslator
import com.syntaxerror.readingstamp.ui.parent.ParentModeController
import com.syntaxerror.readingstamp.util.FileStore
import com.syntaxerror.readingstamp.util.NetworkCheck
import com.syntaxerror.readingstamp.util.NotificationHelper
import com.syntaxerror.readingstamp.util.ReminderScheduler
import com.syntaxerror.readingstamp.util.ZipBackupManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ReadingStampApp : Application(), RecorderHubOwner {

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

    /** 찾아본 단어. 단어 창을 여는 화면들이 같은 목록을 보도록 앱에 하나만 둔다. 이 기기에만 있고 백업하지 않는다. */
    lateinit var wordHistory: WordHistoryRepository
        private set

    /**
     * 단어·문장 번역(기기 안, 영어 → 한국어)과 번역 데이터 상태. 화면들이 같은 캐시와 번역 데이터 받기 하나를 함께 쓰도록 앱에 하나만 둔다.
     * 만들 때는 ML Kit를 건드리지 않는다. 앱이 시작한 뒤에는 번역 데이터가 있는지만 백그라운드에서 본다(시작할 때 받지는 않는다).
     * 받기는 뜻이나 번역이 처음 필요할 때 시작한다.
     */
    lateinit var translator: WordTranslator
        private set

    /** 부모 PIN과 복구 코드. 프로세스에 하나만 둔다(틀린 시도를 세는 잠금이 객체마다 따로라서). */
    lateinit var parentLock: ParentLock
        private set

    /** 지금 아이 화면인지 부모 화면인지. 앱을 켜면 늘 아이 화면이다. */
    lateinit var parentMode: ParentModeController
        private set

    /**
     * 녹음 창구. 앱에 하나만 둔다. 녹음 서비스와 화면이 이것과 이것의 녹음 묶음 저장소(TakeStore) 하나를 함께 쓴다
     * (묶음을 고칠 때 잠금이 저장소마다 따로라서).
     */
    override lateinit var recorder: RecorderHub
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()

        database = AppDatabase.get(this)
        files = FileStore(this)
        settings = SettingsRepository(this)
        repository = ReadingRepository(database, files)
        backupManager = ZipBackupManager(this, repository, files, settings)
        wordHistory = WordHistoryRepository(this)
        translator = WordTranslator(MlKitTranslationEngine(), scope = appScope, isOnline = { NetworkCheck.isOnline(this) })
        parentLock = ParentLock(SharedPrefsParentLockStorage(this), SystemLockClock)
        parentMode = ParentModeController(elapsedMs = SystemClock::elapsedRealtime)
        recorder = RecorderHub(this, TakeStore(files.takesDir), liveAudioNames = repository::liveAudioFileNames)

        NotificationHelper.createChannel(this)
        NotificationHelper.createRecordingChannel(this)
        ReminderScheduler.sync(this, settings.current())

        // 공유하려고 만든 파일(녹음 사본·요약 카드, cache/share/) 가운데 1시간이 지난 것만 지운다. 다 비우지 않는 까닭:
        // 받는 앱(카톡 등)이 파일을 읽기 전에 시스템이 이 앱을 끝내면, 그 앱이 파일을 읽으려 할 때 이 앱이 다시 켜지며
        // 여기를 지나간다.
        appScope.launch { runCatching { files.deleteOldShareFiles() } }

        // 번역 데이터가 기기에 있는지 미리 본다(없다고 받지는 않는다). 첫 단어를 찾을 때 '확인 중'을 거치지 않게 하려는 것이다.
        appScope.launch { runCatching { translator.refresh() } }

        appScope.launch {
            // 지금 아이 = 설정이 가리키는 지워지지 않은 아이. 그런 아이가 없으면(1.3으로 올리면 1.2의 키를 지운다) 기록이 가장
            // 최근인 아이, 기록이 없으면 먼저 만든 아이(아이가 없으면 '우리 아이'를 만든다).
            val activeChildId = settings.current().activeChildId
            val resolved = repository.resolveActiveChild(activeChildId)
            if (resolved != activeChildId) settings.setActiveChild(resolved)
            // 만든 지 90일이 지난 사진의 원본을 지운다. 줄인 사진은 남는다.
            runCatching { repository.deleteOldOriginals() }
            // 이전 실행에서 남은 고아 파일 정리. 저장 전 녹음 묶음이 쓰는 사진과 저장하려고 둔 녹음은 남긴다.
            runCatching {
                repository.cleanupOrphanFiles(
                    takePhotoNames = recorder.takes.referencedPhotoNames(),
                    takeAudioNames = recorder.takes.referencedAudioNames()
                )
            }
        }
    }
}
