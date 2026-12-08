package com.syntaxerror.readingstamp.util

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.syntaxerror.readingstamp.ReadingStampApp
import com.syntaxerror.readingstamp.data.model.toDbDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.time.LocalDate

/**
 * 하루 한 번 실행되는 리딩 리마인더.
 * 오늘 이미 리딩을 기록했다면 알림을 보내지 않는다.
 */
class ReadingReminderWorker(
    context: Context,
    params: WorkerParameters
) : Worker(context, params) {

    override fun doWork(): Result {
        val app = applicationContext as? ReadingStampApp ?: return Result.success()
        if (!NotificationHelper.canPostNotifications(app)) return Result.success()

        val settings = app.settings.current()
        val childId = settings.activeChildId
        if (childId != null) {
            val today = LocalDate.now().toDbDate()
            val alreadyRead = runCatching {
                runBlocking { app.repository.observeSessions(childId).first().any { it.date == today } }
            }.getOrDefault(false)
            if (alreadyRead) return Result.success()
        }

        NotificationHelper.showReminder(app)
        return Result.success()
    }
}
