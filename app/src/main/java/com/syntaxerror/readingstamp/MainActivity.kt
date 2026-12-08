package com.syntaxerror.readingstamp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.syntaxerror.readingstamp.ui.navigation.ReadingStampRoot
import com.syntaxerror.readingstamp.ui.theme.ReadingStampTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 앱을 새로 켜면 언제나 아이 화면부터다(설계 6.11). 프로세스가 살아 있어 부모 화면이 남아 있었어도 그렇다.
        // 회전처럼 화면만 다시 만들 때(저장된 상태가 있을 때)는 그대로 둔다.
        if (savedInstanceState == null) {
            (application as ReadingStampApp).parentMode.lock()
        }
        enableEdgeToEdge()
        setContent {
            ReadingStampTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    ReadingStampRoot()
                }
            }
        }
    }
}
