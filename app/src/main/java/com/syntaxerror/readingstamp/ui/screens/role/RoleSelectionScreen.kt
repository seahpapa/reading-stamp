package com.syntaxerror.readingstamp.ui.screens.role

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.SupervisorAccount
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.syntaxerror.readingstamp.data.model.UserRole
import com.syntaxerror.readingstamp.ui.theme.Blue
import com.syntaxerror.readingstamp.ui.theme.BlueSoft
import com.syntaxerror.readingstamp.ui.theme.Canvas
import com.syntaxerror.readingstamp.ui.theme.CardBorder
import com.syntaxerror.readingstamp.ui.theme.CardWhite
import com.syntaxerror.readingstamp.ui.theme.Dimens
import com.syntaxerror.readingstamp.ui.theme.TextMain
import com.syntaxerror.readingstamp.ui.theme.TextSub

/**
 * 첫 실행 전체 화면: 부모로 시작할지, 아이로 시작할지 고른다.
 * 선택은 로컬 설정에 저장되고, 앱을 다시 켜도 유지된다.
 */
@Composable
fun RoleSelectionScreen(onSelect: (UserRole) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.weight(1f))

        Text(
            text = "또박리딩",
            style = MaterialTheme.typography.labelLarge,
            color = Blue
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "누구로 시작할까요?",
            style = MaterialTheme.typography.headlineMedium,
            color = TextMain
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "아이가 영어 리딩을 녹음하면,\n부모가 듣고 칭찬해 주는 앱이에요.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSub
        )

        Spacer(Modifier.height(28.dp))

        RoleCard(
            icon = Icons.Rounded.SupervisorAccount,
            title = "부모로 시작하기",
            description = "아이의 녹음과 사진을 확인하고,\n칭찬 스티커와 메모를 남겨요.",
            onClick = { onSelect(UserRole.PARENT) }
        )

        Spacer(Modifier.height(12.dp))

        RoleCard(
            icon = Icons.Rounded.Mic,
            title = "아이로 시작하기",
            description = "오늘 읽은 책을 녹음하고,\n부모님의 확인 도장을 받아요.",
            onClick = { onSelect(UserRole.CHILD) }
        )

        Spacer(Modifier.weight(1.3f))

        Text(
            text = "역할은 나중에 부모 확인 퀴즈를 거쳐 언제든 바꿀 수 있어요.\n기록과 녹음은 그대로 남아요.",
            style = MaterialTheme.typography.labelSmall,
            color = TextSub
        )
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun RoleCard(
    icon: ImageVector,
    title: String,
    description: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Dimens.cardCorner),
        color = CardWhite,
        border = BorderStroke(Dimens.cardBorder, CardBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(BlueSoft, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Blue,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextMain
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSub
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = TextSub.copy(alpha = 0.6f),
                modifier = Modifier.size(Dimens.iconLg)
            )
        }
    }
}
