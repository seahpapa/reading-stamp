package com.syntaxerror.readingstamp.ui.screens.review

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.syntaxerror.readingstamp.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.syntaxerror.readingstamp.data.model.ReadingSession
import com.syntaxerror.readingstamp.data.model.StickerType
import com.syntaxerror.readingstamp.data.model.formatDuration
import com.syntaxerror.readingstamp.data.model.formatFriendlyDate
import com.syntaxerror.readingstamp.ui.components.CategoryTag
import com.syntaxerror.readingstamp.ui.components.DonePill
import com.syntaxerror.readingstamp.ui.components.EmptyState
import com.syntaxerror.readingstamp.ui.components.SectionCard
import com.syntaxerror.readingstamp.ui.components.SectionTitle
import com.syntaxerror.readingstamp.ui.components.WaitingPill
import com.syntaxerror.readingstamp.ui.theme.Blue
import com.syntaxerror.readingstamp.ui.theme.BlueSoft
import com.syntaxerror.readingstamp.ui.theme.CardBorder
import com.syntaxerror.readingstamp.ui.theme.CardWhite
import com.syntaxerror.readingstamp.ui.theme.Dimens
import com.syntaxerror.readingstamp.ui.theme.Success
import com.syntaxerror.readingstamp.ui.theme.TextMain
import com.syntaxerror.readingstamp.ui.theme.TextSub

/** 부모 모드 첫 탭: 확인 대기 기록을 최상단에 모아 보여 준다. */
@Composable
fun ReviewScreen(
    viewModel: ReviewViewModel,
    onOpenDetail: (String) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = Dimens.screenPadding,
            end = Dimens.screenPadding,
            top = Dimens.screenTop,
            bottom = Dimens.screenBottom
        ),
        verticalArrangement = Arrangement.spacedBy(Dimens.cardGap)
    ) {
        item {
            Column {
                Text(
                    text = "확인하기",
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextMain
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "${state.profileName}의 리딩을 듣고 칭찬해 주세요",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSub
                )
            }
        }

        item {
            SectionCard(
                color = if (state.pendingCount > 0) BlueSoft else CardWhite,
                borderColor = if (state.pendingCount > 0) Blue.copy(alpha = 0.18f) else CardBorder
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = CardWhite
                    ) {
                        Icon(
                            Icons.Rounded.TaskAlt,
                            contentDescription = null,
                            tint = Blue,
                            modifier = Modifier
                                .padding(9.dp)
                                .size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "확인 대기 ${state.pendingCount}건",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextMain
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (state.pendingCount > 0) {
                                "녹음을 듣고 확인 도장과 칭찬을 남겨 주세요"
                            } else {
                                "지금은 확인할 리딩이 없어요"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSub
                        )
                    }
                    if (state.pendingCount > 0) WaitingPill()
                }
            }
        }

        if (!state.isLoading && state.pending.isEmpty()) {
            item {
                SectionCard {
                    EmptyState(
                        emoji = "✅",
                        title = "확인할 리딩이 없어요",
                        description = "아이가 오늘 리딩을 올리면 여기에서 바로 들을 수 있어요."
                    )
                }
            }
        } else {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.pending.forEach { session ->
                        PendingCard(session = session, onClick = { onOpenDetail(session.id) })
                    }
                }
            }
        }

        if (state.recent.isNotEmpty()) {
            item {
                SectionTitle(
                    title = "최근 확인한 기록",
                    subtitle = "확인을 취소하려면 기록을 열어 다시 누르면 돼요"
                )
            }
            item {
                SectionCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                    state.recent.forEachIndexed { index, session ->
                        RecentRow(
                            session = session,
                            divider = index != state.recent.lastIndex,
                            onClick = { onOpenDetail(session.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingCard(session: ReadingSession, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = CardWhite,
        border = BorderStroke(Dimens.cardBorder, CardBorder)
    ) {
        Column(Modifier.padding(horizontal = 15.dp, vertical = 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CategoryTag(session.category)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = session.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = TextMain,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = buildString {
                    append(formatFriendlyDate(session.date))
                    append(" · ")
                    append(formatDuration(session.durationSec))
                    append(" · ")
                    append(if (session.photoPaths.isEmpty()) "사진 없음" else "사진 ${session.photoPaths.size}장")
                    // 확인 전에 아이가 다시 녹음한 기록(판 2 이상)에 붙인다.
                    if (session.recordingVersion >= 2) append(" · 다시 녹음함")
                },
                style = MaterialTheme.typography.labelSmall,
                color = TextSub
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "녹음 듣고 확인하기",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Blue
                )
                Spacer(Modifier.weight(1f))
                // 확인 대기 표시는 제목 줄이 아니라 이 줄에 둔다. 제목 줄에 두면 작은 화면·큰 글자에서 제목이 석 줄로 잘렸다.
                WaitingPill()
                Spacer(Modifier.width(4.dp))
                Icon(
                    Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = Blue,
                    modifier = Modifier.size(Dimens.iconMd)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecentRow(
    session: ReadingSession,
    divider: Boolean,
    onClick: () -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Surface(
            onClick = onClick,
            color = CardWhite,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = session.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = TextMain,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    // 스티커는 날짜·시간 옆에 두고 자리가 모자라면 다음 줄로 내린다(제목 옆에 두면 작은 화면·큰 글자에서 제목이 잘렸다).
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "${formatFriendlyDate(session.date)} · ${formatDuration(session.durationSec)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSub
                        )
                        val sticker = session.effectiveSticker
                        if (sticker != StickerType.NONE) {
                            Text(
                                text = "${sticker.emoji} ${sticker.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Success
                            )
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                DonePill(text = "확인 완료")
                Spacer(Modifier.width(4.dp))
                Icon(
                    Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = TextSub.copy(alpha = 0.6f),
                    modifier = Modifier.size(Dimens.iconMd)
                )
            }
        }
        if (divider) {
            androidx.compose.material3.HorizontalDivider(color = CardBorder, thickness = Dimens.cardBorder)
        }
    }
}
