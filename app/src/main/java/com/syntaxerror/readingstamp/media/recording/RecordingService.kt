package com.syntaxerror.readingstamp.media.recording

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.syntaxerror.readingstamp.util.NotificationHelper
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 녹음 담당(포그라운드 서비스, 마이크). 화면이 아니라서 회전·탭 이동·앱 전환·화면 꺼짐에도 녹음이 이어진다.
 *
 * - [ACTION_START]: 녹음 묶음(takeId)에 새 조각을 열어 녹음한다. 새 녹음이든, 앱이 죽은 뒤 이어서 하는 녹음이든 같다.
 * - [ACTION_PAUSE]·[ACTION_RESUME]: 같은 조각 안에서 녹음기를 멈추고 잇는다.
 * - [ACTION_STOP]: 녹음기를 멈추고 조각을 이어 미리 듣기 파일을 만든다. 소리가 하나도 없으면 묶음을 지운다.
 * - [ACTION_DISCARD]: 녹음기를 멈추고 묶음을 지운다.
 *
 * 전화 등으로 오디오 포커스를 잃거나(API 29+) 다른 앱이 마이크를 가져가면 저절로 일시정지하고, 아이가 단추를 눌러야
 * 이어서 한다. 녹음기를 켜기 전(시작·이어서)에는 늘 오디오 포커스를 받는다. 통화 중이라 받지 못하면 녹음기를 켜지 않고
 * 일시정지인 채로 "전화나 다른 앱 때문에" 안내를 보인다(API 26-28은 통화 중에 녹음기를 켜면 통화 소리가 녹음된다).
 * 10분이 되면 스스로 멈춘다. 상태가 바뀔 때마다 take.json의 상태를 적고, 결과는 [RecorderHub.dispatch]로 알린다.
 *
 * 명령은 받은 차례대로 하나씩 한다. 녹음기는 메인 스레드에서만 만지고, 디스크 일은 IO에서 한다. 앱이 죽어도 조각 파일과
 * take.json이 남으므로 다음에 열면 '저장 안 된 녹음'으로 되살린다. 그래서 시스템이 다시 띄우지 않게 한다(START_NOT_STICKY).
 */
class RecordingService : Service() {

    private val hub: RecorderHub get() = (application as RecorderHubOwner).recorder
    private val takes: TakeStore get() = hub.takes

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val commands = Mutex()
    private var pendingCommands = 0
    private var lastStartId = 0

    /** 지금 녹음하는 묶음. 녹음이 없으면 null. */
    private var active: ActiveTake? = null
    private var recorder: MediaRecorder? = null
    private val clock = SegmentClock()
    private var ticker: Job? = null

    private var focusRequest: AudioFocusRequest? = null
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        // 알림 소리처럼 잠깐 줄이기만 하면 되는 것(…CAN_DUCK)에는 멈추지 않는다.
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            runCommand { pause(InterruptReason.FOCUS_LOSS) }
        }
    }

    // 알림은 보이는 초가 바뀔 때만 고친다.
    private var shownNotification: NotificationLine? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        val takeId = intent?.getStringExtra(EXTRA_TAKE_ID)
        when (intent?.action) {
            ACTION_START -> {
                // startForegroundService로 띄웠으니 곧바로 포그라운드가 돼야 한다.
                val foreground = enterForeground()
                runCommand(startsRecording = true) { if (takeId != null) start(takeId, foreground) }
            }

            ACTION_PAUSE -> runCommand { pause(reason = null) }
            ACTION_RESUME -> runCommand { resume() }
            ACTION_STOP -> runCommand { stop() }
            ACTION_DISCARD -> runCommand { discard(takeId) }
            // 할 일이 없는 시작(알 수 없는 동작). 녹음이 없으면 곧 멈춘다.
            else -> runCommand { }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        val unfinished = active
        stopTicker()
        closeRecorder()
        abandonFocus()
        active = null
        scope.cancel()
        if (unfinished != null) {
            // 녹음 중에 서비스가 끝났다. 녹음은 디스크에 남기고, 다음에 '저장 안 된 녹음'으로 되살린다.
            runCatching { takes.update(unfinished.take.id) { it.copy(status = TakeStatus.PAUSED) } }
            hub.dispatch(RecordingEvent.Cleared)
        }
        super.onDestroy()
    }

    // ---------------------------------------------------------------- 명령

    private suspend fun start(takeId: String, foreground: Boolean) {
        // 허브는 녹음이 없을 때만 시작을 보내므로 녹음 중에는 오지 않는다. 그래도 오면 지금 녹음을 지키고, 실제 녹음을
        // 허브에 다시 알려 둘을 맞춘다(새 묶음은 디스크에 남아 나중에 '저장 안 된 녹음'으로 나온다).
        active?.let { current ->
            hub.dispatch(RecordingEvent.Started(current.take.id, current.take.purpose, current.take.sessionId, current.baseMs))
            if (current.paused) hub.dispatch(RecordingEvent.Paused)
            return
        }
        val prepared = withContext(Dispatchers.IO) {
            runCatching {
                takes.load(takeId)?.let { take -> take to takes.recordedMs(take) }
            }.getOrNull()
        }
        if (prepared == null) {
            // 묶음이 없거나 읽을 수 없다. 읽을 수 없는 묶음은 지우지 않는다.
            hub.dispatch(RecordingEvent.Failed(RecorderHub.MESSAGE_START_FAILED))
            return
        }
        val (take, baseMs) = prepared
        when {
            !foreground -> failStart(take, baseMs)
            // 이미 10분을 채운 묶음이다. 더 녹음하지 않고 미리 듣기로 간다. 허브가 저장·버리기를 할 수 있게 어떤 녹음인지
            // 먼저 알린다(허브의 openRecovered와 같다).
            RecordingLimits.signal(baseMs) == LimitSignal.LIMIT_REACHED -> {
                hub.dispatch(RecordingEvent.Started(take.id, take.purpose, take.sessionId, baseMs))
                finishTake(take)
            }

            // 통화 중이라 오디오 포커스를 받지 못했다. 녹음기를 켜지 않고 일시정지로 쥔다.
            !requestFocus() -> holdWithoutFocus(take, baseMs)
            !openSegment(take, baseMs) -> failStart(take, baseMs)
        }
    }

    /**
     * 오디오 포커스를 받지 못해(통화 중) 녹음기를 켜지 않은 채 [take]를 일시정지로 쥔다. 허브에는 어떤 녹음인지와
     * "전화나 다른 앱 때문에" 일시정지를 한 번에 알린다. 아이가 통화 뒤 [이어서]를 누르면 [resume]이 새 조각을 연다.
     */
    private suspend fun holdWithoutFocus(take: Take, baseMs: Long) {
        clock.reset()
        active = ActiveTake(take = take, baseMs = baseMs, paused = true)
        saveStatus(take.id, TakeStatus.PAUSED)
        hub.dispatch(
            RecordingEvent.Started(take.id, take.purpose, take.sessionId, baseMs),
            RecordingEvent.Interrupted(InterruptReason.FOCUS_LOSS)
        )
        updateNotification()
    }

    // 녹음을 시작하지 못했다. 소리가 하나도 없는 묶음이면 지우고, 앞 조각에 소리가 있으면 '저장 안 된 녹음'으로 남긴다.
    private suspend fun failStart(take: Take, baseMs: Long) {
        if (baseMs == 0L) withContext(Dispatchers.IO) { runCatching { takes.delete(take.id) } }
        hub.dispatch(RecordingEvent.Failed(RecorderHub.MESSAGE_START_FAILED))
    }

    private suspend fun pause(reason: InterruptReason?) {
        val current = active ?: return
        if (current.paused) return
        val paused = recorder?.let { runCatching { it.pause() }.isSuccess } ?: false
        // 녹음기를 멈출 수 없으면 이 조각을 닫는다. 이어서 하면 새 조각을 연다.
        if (!paused) closeRecorder()
        clock.pause()
        active = current.copy(paused = true)
        hub.dispatch(if (reason == null) RecordingEvent.Paused else RecordingEvent.Interrupted(reason))
        saveStatus(current.take.id, TakeStatus.PAUSED)
        updateNotification()
    }

    private suspend fun resume() {
        val current = active ?: return
        if (!current.paused) return
        // 통화 중이면 포커스를 받지 못한다. 녹음기를 다시 켜지 않고 일시정지인 채로 까닭을 보인다.
        if (!requestFocus()) {
            hub.dispatch(RecordingEvent.ResumeRefused(InterruptReason.FOCUS_LOSS))
            return
        }
        val resumed = recorder?.let { runCatching { it.resume() }.isSuccess } ?: false
        if (resumed) {
            clock.resume()
            active = current.copy(paused = false)
            hub.dispatch(RecordingEvent.Resumed)
            saveStatus(current.take.id, TakeStatus.RECORDING)
            updateNotification()
            return
        }
        // 녹음기가 없거나 이어서 할 수 없다. 새 조각을 연다. 앞 조각들의 시간은 디스크에서 다시 센다.
        closeRecorder()
        val baseMs = withContext(Dispatchers.IO) {
            runCatching { takes.load(current.take.id)?.let(takes::recordedMs) }.getOrNull()
        } ?: (current.baseMs + clock.elapsedMs())
        if (!openSegment(current.take, baseMs)) {
            // 새 조각도 열 수 없다. 지금까지 녹음한 것으로 마무리한다.
            active = null
            stopTicker()
            abandonFocus()
            finishTake(current.take)
        }
    }

    private suspend fun stop() {
        val current = active ?: return
        stopTicker()
        closeRecorder()
        abandonFocus()
        active = null
        finishTake(current.take)
    }

    private suspend fun discard(takeId: String?) {
        val current = active
        if (current != null && takeId != null && current.take.id != takeId) return
        stopTicker()
        closeRecorder()
        abandonFocus()
        active = null
        val doomed = current?.take?.id ?: takeId ?: return
        withContext(Dispatchers.IO) { runCatching { takes.delete(doomed) } }
        hub.dispatch(RecordingEvent.Cleared)
    }

    // ---------------------------------------------------------------- 조각과 녹음기

    /**
     * [take]에 새 조각을 열고 녹음을 시작한다. [baseMs]는 앞 조각들이 녹음한 시간이다. 오디오 포커스는 부른 쪽이 먼저
     * 받는다([requestFocus]). 시작하지 못하면 포커스를 놓고 false.
     */
    private suspend fun openSegment(take: Take, baseMs: Long): Boolean {
        val opened = withContext(Dispatchers.IO) {
            runCatching { takes.newSegment(take) }.getOrNull()
        }
        val started = opened?.let { (_, file) -> createRecorder(file) }
        if (opened == null || started == null) {
            abandonFocus()
            return false
        }
        val withSegment = opened.first
        recorder = started
        clock.start()
        active = ActiveTake(take = withSegment, baseMs = baseMs, paused = false)
        saveStatus(withSegment.id, TakeStatus.RECORDING)
        hub.dispatch(RecordingEvent.Started(withSegment.id, withSegment.purpose, withSegment.sessionId, baseMs))
        startTicker()
        updateNotification()
        return true
    }

    /** 녹음기를 만든다. 시험이 만들기 실패를 흉내 낼 수 있게 바꿔 끼울 수 있다. */
    @VisibleForTesting
    internal var newRecorder: () -> MediaRecorder = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(this)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
    }

    @SuppressLint("MissingPermission") // 허브가 마이크 권한을 확인한 뒤에만 시작한다.
    private fun createRecorder(file: File): MediaRecorder? {
        // 만들기부터 try 안에서 한다. 만들다 던져도(기기 녹음기를 쓸 수 없다) 시작 실패로 끝나 허브가 기다림에 묶이지 않는다.
        var created: MediaRecorder? = null
        return try {
            newRecorder().also { created = it }.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(BIT_RATE)
                setAudioSamplingRate(SAMPLE_RATE_HZ)
                setAudioChannels(1)
                setOutputFile(file.absolutePath)
                // 녹음기가 죽으면 지금까지 녹음한 것으로 마무리한다.
                setOnErrorListener { _, _, _ -> runCommand { stop() } }
                prepare()
                start()
            }
        } catch (e: Exception) {
            created?.let { failed ->
                runCatching { failed.reset() }
                runCatching { failed.release() }
            }
            null
        }
    }

    private fun closeRecorder() {
        val closing = recorder ?: return
        recorder = null
        // 소리가 거의 없으면 stop()이 던진다. 그래도 그때까지 쓴 프레임은 파일에 남는다.
        runCatching { closing.stop() }
        runCatching { closing.reset() }
        runCatching { closing.release() }
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                delay(TICK_MS)
                val current = active ?: break
                if (current.paused) continue
                if (micSilenced()) {
                    runCommand { pause(InterruptReason.MIC_TAKEN) }
                    continue
                }
                val elapsed = current.baseMs + clock.elapsedMs()
                hub.dispatch(RecordingEvent.Tick(elapsed))
                updateNotification()
                if (RecordingLimits.signal(elapsed) == LimitSignal.LIMIT_REACHED) {
                    runCommand { stop() }
                    break
                }
            }
        }
    }

    private fun stopTicker() {
        ticker?.cancel()
        ticker = null
    }

    // 다른 앱이 마이크를 가져가면 이 녹음에는 조용한 소리만 들어온다(API 29+에서만 알 수 있다).
    private fun micSilenced(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return runCatching { recorder?.activeRecordingConfiguration?.isClientSilenced == true }.getOrDefault(false)
    }

    // ---------------------------------------------------------------- 마무리

    /** 조각을 이어 미리 듣기 파일을 만들고 알린다. 소리가 하나도 없으면 묶음을 지우고 "녹음이 너무 짧아요". */
    private suspend fun finishTake(take: Take) {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                takes.finalize(take)?.let { merged -> merged to AdtsAudio.scan(merged).frames }
            }.getOrNull()
        }
        when {
            // 잇지 못했다. 조각은 디스크에 그대로 있어 다음에 '저장 안 된 녹음'으로 다시 열 수 있다.
            result == null -> hub.dispatch(RecordingEvent.Failed(RecorderHub.MESSAGE_FINISH_FAILED))
            result.second == 0 -> {
                withContext(Dispatchers.IO) { runCatching { takes.delete(take.id) } }
                hub.dispatch(RecordingEvent.Failed(RecorderHub.MESSAGE_TOO_SHORT))
            }

            else -> hub.dispatch(RecordingEvent.Stopped(result.first))
        }
    }

    private suspend fun saveStatus(takeId: String, status: TakeStatus) {
        withContext(Dispatchers.IO) {
            runCatching { takes.update(takeId) { it.copy(status = status) } }
        }
    }

    // ---------------------------------------------------------------- 명령 차례

    // 받은 차례대로 하나씩 한다. 다 하고 녹음도 남은 명령도 없으면 서비스를 끝낸다. [startsRecording]은 허브가 결과를
    // 기다리는 녹음 시작 명령이라는 뜻이다.
    private fun runCommand(startsRecording: Boolean = false, block: suspend () -> Unit) {
        pendingCommands++
        scope.launch {
            try {
                commands.withLock { block() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                abandonAfterError(startsRecording)
            } finally {
                pendingCommands--
                finishIfIdle()
            }
        }
    }

    // 뜻밖의 실패. 녹음기를 놓고, 녹음은 디스크에 남겨 '저장 안 된 녹음'으로 되살리게 한다. 녹음을 시작하던 중이었으면
    // 아직 녹음 묶음을 쥐기 전이라도 시작 실패를 알린다. 허브는 그 답을 기다리며 다른 일을 받지 않기 때문이다.
    private fun abandonAfterError(whileStarting: Boolean) {
        val current = active
        stopTicker()
        closeRecorder()
        abandonFocus()
        active = null
        when {
            current != null -> hub.dispatch(RecordingEvent.Failed(RecorderHub.MESSAGE_FINISH_FAILED))
            whileStarting -> hub.dispatch(RecordingEvent.Failed(RecorderHub.MESSAGE_START_FAILED))
        }
    }

    private fun finishIfIdle() {
        if (active != null || pendingCommands > 0) return
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // 그 사이 새 시작이 들어왔으면(lastStartId보다 새 것) 시스템이 멈추지 않고 그 명령을 마저 보낸다.
        // 그 명령이 녹음 시작이면 받을 때 다시 포그라운드가 된다.
        stopSelfResult(lastStartId)
    }

    // ---------------------------------------------------------------- 포커스와 알림

    /**
     * 오디오 포커스를 달라고 한다. 받았으면 true, 통화 중처럼 거절되면 false다. 물을 수 없으면(오디오 관리자가 없거나 묻다가
     * 던짐) 막지 않고 true로 본다. 녹음을 아예 못 하게 되는 쪽이 더 나쁘다.
     */
    private fun requestFocus(): Boolean {
        val manager = getSystemService(AudioManager::class.java) ?: return true
        val request = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setOnAudioFocusChangeListener(focusListener, Handler(Looper.getMainLooper()))
            .build()
            .also { focusRequest = it }
        return runCatching { manager.requestAudioFocus(request) }
            .map { result -> result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED }
            .getOrDefault(true)
    }

    private fun abandonFocus() {
        val request = focusRequest ?: return
        val manager = getSystemService(AudioManager::class.java) ?: return
        runCatching { manager.abandonAudioFocusRequest(request) }
    }

    @SuppressLint("InlinedApi") // ServiceCompat이 API 29 아래에서는 종류를 빼고 부른다.
    private fun enterForeground(): Boolean = try {
        ServiceCompat.startForeground(
            this,
            NotificationHelper.RECORDING_NOTIFICATION_ID,
            notificationFor(currentLine()),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        )
        true
    } catch (e: RuntimeException) {
        // 마이크 권한이 없거나 앱이 뒤에 있어 마이크 포그라운드 서비스를 시작할 수 없다.
        false
    }

    @SuppressLint("MissingPermission") // 알림 권한을 확인한 뒤에만 고친다.
    private fun updateNotification() {
        val line = currentLine()
        if (line == shownNotification) return
        shownNotification = line
        if (!NotificationHelper.canPostNotifications(this)) return
        runCatching {
            NotificationManagerCompat.from(this).notify(NotificationHelper.RECORDING_NOTIFICATION_ID, notificationFor(line))
        }
    }

    private fun notificationFor(line: NotificationLine) =
        NotificationHelper.recordingNotification(this, line.seconds, line.paused, line.warning)

    private fun currentLine(): NotificationLine {
        val current = active ?: return NotificationLine(seconds = 0L, paused = false, warning = false)
        val elapsed = current.baseMs + clock.elapsedMs()
        return NotificationLine(
            seconds = elapsed / 1000L,
            paused = current.paused,
            warning = RecordingLimits.signal(elapsed) != LimitSignal.NONE
        )
    }

    /** 지금 녹음하는 묶음과 그 조각의 앞 조각들이 녹음한 시간. */
    private data class ActiveTake(val take: Take, val baseMs: Long, val paused: Boolean)

    /** 알림 한 줄에 보일 것. 녹음한 시간(초), 일시정지, 9분이 넘었는지. */
    private data class NotificationLine(val seconds: Long, val paused: Boolean, val warning: Boolean)

    companion object {
        const val ACTION_START = "com.syntaxerror.readingstamp.recording.START"
        const val ACTION_PAUSE = "com.syntaxerror.readingstamp.recording.PAUSE"
        const val ACTION_RESUME = "com.syntaxerror.readingstamp.recording.RESUME"
        const val ACTION_STOP = "com.syntaxerror.readingstamp.recording.STOP"
        const val ACTION_DISCARD = "com.syntaxerror.readingstamp.recording.DISCARD"
        const val EXTRA_TAKE_ID = "takeId"

        private const val BIT_RATE = 64_000
        private const val SAMPLE_RATE_HZ = 44_100
        private const val TICK_MS = 250L

        fun intent(context: Context, action: String, takeId: String? = null): Intent =
            Intent(context, RecordingService::class.java)
                .setAction(action)
                .apply { if (takeId != null) putExtra(EXTRA_TAKE_ID, takeId) }
    }
}

/**
 * 지금 조각의 녹음 시간을 잰다. 일시정지한 동안은 세지 않는다. [now]는 부팅 뒤 시간(ms)이라 기기 시계를 바꿔도 흔들리지 않는다.
 * 같은 신호가 겹쳐 와도(멈춘 채 또 멈춤, 녹음 중에 또 이어서) 그대로다.
 */
internal class SegmentClock(private val now: () -> Long = SystemClock::elapsedRealtime) {

    private var startedAt = NOT_STARTED
    private var pausedAt = NOT_PAUSED
    private var pausedTotal = 0L

    /** 새 조각을 시작한다. 0부터 다시 센다. */
    fun start() {
        startedAt = now()
        pausedAt = NOT_PAUSED
        pausedTotal = 0L
    }

    /** 시작하기 전으로 돌린다. 조각을 열지 않고 쥐고 있는 동안(통화 중 시작) 지난 녹음의 시간이 남지 않게 한다. */
    fun reset() {
        startedAt = NOT_STARTED
        pausedAt = NOT_PAUSED
        pausedTotal = 0L
    }

    fun pause() {
        if (startedAt == NOT_STARTED || pausedAt != NOT_PAUSED) return
        pausedAt = now()
    }

    fun resume() {
        if (pausedAt == NOT_PAUSED) return
        pausedTotal += now() - pausedAt
        pausedAt = NOT_PAUSED
    }

    /** 이 조각을 녹음한 시간(ms). 시작하기 전에는 0. */
    fun elapsedMs(): Long {
        if (startedAt == NOT_STARTED) return 0L
        val end = if (pausedAt != NOT_PAUSED) pausedAt else now()
        return (end - startedAt - pausedTotal).coerceAtLeast(0L)
    }

    private companion object {
        const val NOT_STARTED = Long.MIN_VALUE
        const val NOT_PAUSED = Long.MIN_VALUE
    }
}
