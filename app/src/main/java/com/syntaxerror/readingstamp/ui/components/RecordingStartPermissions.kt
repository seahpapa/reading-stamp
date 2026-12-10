package com.syntaxerror.readingstamp.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.syntaxerror.readingstamp.data.repository.SettingsRepository
import com.syntaxerror.readingstamp.util.NotificationHelper

/**
 * 녹음을 시작할 때 알림 허락을 물을지 정하는 순수 규칙(1.3.4). 안드로이드 13(API 33) 이상이고, 아직 허락하지 않았고, 이 규칙으로
 * 물은 적이 없을 때만 true다. 안드로이드 12 이하에는 알림 허락이 없다. 마이크를 허락한 뒤에 쓰는 규칙이라 마이크는 여기서 보지 않는다.
 */
fun shouldAskNotificationPermission(sdkInt: Int, granted: Boolean, alreadyAsked: Boolean): Boolean =
    sdkInt >= Build.VERSION_CODES.TIRAMISU && !granted && !alreadyAsked

/**
 * 녹음을 시작하기 전의 권한 차례(1.3.4). 녹음을 시작하는 모든 길(오늘 리딩, 기록 상세의 다시 녹음, 저장 안 된 녹음 이어서 하기)이
 * 이 하나를 쓴다. 복사하지 않는다.
 *
 * 1. 마이크: 아직 허락하지 않았으면 묻는다. 거절하면 [onMicDenied]를 부르고 녹음을 시작하지 않는다(알림은 묻지 않는다).
 * 2. 알림: 마이크가 허락된 뒤, [shouldAskNotificationPermission]이 true일 때만 한 번 묻는다. 새로 깐 안드로이드 13 이상은
 *    알림을 허락하기 전까지 녹음 중 알림이 보이지 않기 때문이다. '물었음'은 창을 띄우기 전에 [settings]에 적는다. 창이 떠 있는 동안
 *    화면이 돌아가 다시 만들어져도 두 번 뜨지 않게 하려는 것이다. 허락하든 거절하든(창을 닫아도) 3으로 간다.
 * 3. [onStart]를 부른다.
 *
 * 돌려주는 함수에 [action](무엇을 하려는지: 시작·다시 녹음, 이을 녹음 묶음의 id 등)을 주면 위 차례를 밟는다. 권한 창에 다녀오는
 * 사이 화면이 다시 만들어져도 [action]이 남는다(rememberSaveable). 설정의 매일 리딩 알림 스위치는 따로 알림 허락을 묻는다.
 */
@Composable
fun rememberRecordingStarter(
    settings: SettingsRepository,
    onMicDenied: () -> Unit,
    onStart: (action: String) -> Unit
): (action: String) -> Unit {
    val context = LocalContext.current

    // 마이크 창 뒤와 알림 창 뒤에 할 일을 따로 남긴다.
    var afterMic by rememberSaveable { mutableStateOf<String?>(null) }
    var afterNotification by rememberSaveable { mutableStateOf<String?>(null) }

    // 알림 런처를 마이크 런처보다 먼저 두고, 이 순서를 바꾸지 않는다. 화면이 돌아가는 사이 온 마이크 창의 답은 새 화면이 마이크 런처를
    // 등록하는 순간 전해지고, 그 답으로 바로 알림 창을 띄우기 때문이다(그때 알림 런처가 아직 없으면 멈춘다).
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        val action = afterNotification
        afterNotification = null
        // 허락하든 거절하든 하려던 일을 한다. 알림 때문에 녹음을 막지 않는다.
        if (action != null) onStart(action)
    }

    // 마이크가 허락된 뒤의 차례: 알림을 물을 때면 한 번 묻고, 아니면 곧바로 시작한다.
    val askNotificationThenStart: (String) -> Unit = { action ->
        val granted = NotificationHelper.canPostNotifications(context)
        if (shouldAskNotificationPermission(
                sdkInt = Build.VERSION.SDK_INT,
                granted = granted,
                alreadyAsked = settings.current().notificationPermissionAsked
            )
        ) {
            // 물었음을 먼저 적고 창을 띄운다(화면이 돌아도 두 번 묻지 않는다).
            settings.markNotificationPermissionAsked()
            afterNotification = action
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onStart(action)
        }
    }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = afterMic
        afterMic = null
        if (!granted) {
            onMicDenied()
        } else if (action != null) {
            askNotificationThenStart(action)
        }
    }

    return { action ->
        val micGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (micGranted) {
            askNotificationThenStart(action)
        } else {
            afterMic = action
            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}
