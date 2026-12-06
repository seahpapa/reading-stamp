package com.syntaxerror.readingstamp.ui.screens.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.syntaxerror.readingstamp.ReadingStampApp
import com.syntaxerror.readingstamp.data.local.ReadingSessionEntity
import com.syntaxerror.readingstamp.data.model.TitleComparison
import com.syntaxerror.readingstamp.data.model.formatDuration
import com.syntaxerror.readingstamp.data.model.formatFriendlyDate
import com.syntaxerror.readingstamp.data.model.toDbDate
import com.syntaxerror.readingstamp.data.model.toLocalDateOrNull
import com.syntaxerror.readingstamp.ui.components.EmptyState
import com.syntaxerror.readingstamp.ui.components.PhotoThumb
import com.syntaxerror.readingstamp.ui.components.Pill
import com.syntaxerror.readingstamp.ui.components.PlayPauseButton
import com.syntaxerror.readingstamp.ui.components.SectionCard
import com.syntaxerror.readingstamp.ui.components.SectionTitle
import com.syntaxerror.readingstamp.ui.components.StarRatingDisplay
import com.syntaxerror.readingstamp.ui.components.categoryColor
import com.syntaxerror.readingstamp.ui.theme.Amber
import com.syntaxerror.readingstamp.ui.theme.Coral
import com.syntaxerror.readingstamp.ui.theme.Teal
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun CalendarScreen(
    viewModel: CalendarViewModel,
    snackbarHostState: SnackbarHostState,
    onOpenDetail: (Long) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val app = context.applicationContext as ReadingStampApp
    val scope = rememberCoroutineScope()

    val player = viewModel.player
    val isPlaying by player.isPlaying.collectAsStateWithLifecycle()
    val currentPath by player.currentPath.collectAsStateWithLifecycle()
    val playbackError by player.errorMessage.collectAsStateWithLifecycle()

    // 손상·누락된 녹음을 재생하려 할 때 안내한다.
    LaunchedEffect(playbackError) {
        playbackError?.let {
            snackbarHostState.showSnackbar(it)
            player.clearError()
        }
    }

    DisposableEffect(player) {
        onDispose { player.pause() }
    }

    val playSession: (ReadingSessionEntity) -> Unit = { session ->
        val file = app.files.resolveAudio(session.audioPath)
        if (file == null) {
            scope.launch { snackbarHostState.showSnackbar("녹음 파일을 찾을 수 없어요.") }
        } else {
            player.toggle(file)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column {
                Text(
                    text = "리딩 캘린더",
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = "${state.profileName}의 출석과 성장 기록",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            MonthCard(
                month = state.month,
                dayCounts = state.monthDayCounts,
                selectedDate = state.selectedDate,
                onPrevious = viewModel::previousMonth,
                onNext = viewModel::nextMonth,
                onToday = viewModel::goToToday,
                onSelectDate = viewModel::selectDate
            )
        }

        item {
            FilterRow(
                selected = state.filter,
                pendingCount = state.pendingCount,
                onSelect = viewModel::selectFilter
            )
        }

        item {
            val isPending = state.filter == CalendarFilter.PENDING
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (isPending) {
                            "확인 대기중 ${state.pendingCount}건"
                        } else {
                            formatFriendlyDate(state.selectedDate)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isPending) {
                            "아직 부모 확인 도장을 찍지 않은 기록이에요"
                        } else {
                            "기록 ${state.selectedSessions.size}개"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (isPending && state.pendingCount > 0) {
                    Pill(text = "도장 대기", color = Amber.copy(alpha = 0.18f), textColor = Amber)
                }
            }
        }

        if (state.selectedSessions.isEmpty()) {
            item {
                EmptyState(
                    emoji = if (state.filter == CalendarFilter.PENDING) "✅" else "🗓️",
                    title = if (state.filter == CalendarFilter.PENDING) {
                        "확인 대기중인 기록이 없어요"
                    } else {
                        "이 날은 기록이 없어요"
                    },
                    description = if (state.filter == CalendarFilter.PENDING) {
                        "모든 기록에 부모 확인 도장이 찍혀 있어요."
                    } else {
                        "다른 날짜를 눌러 보거나, 오늘 리딩을 기록해 보세요."
                    }
                )
            }
        } else {
            items(state.selectedSessions, key = { it.id }) { session ->
                SessionCard(
                    session = session,
                    photoFile = { name -> app.files.resolvePhoto(name) },
                    onClick = { onOpenDetail(session.id) }
                )
            }
        }

        if (state.comparisons.isNotEmpty()) {
            item {
                SectionCard {
                    SectionTitle(
                        title = "같은 책, 성장 비교",
                        subtitle = "첫 녹음과 최근 녹음을 나란히 들어 보세요",
                        emoji = "🌱"
                    )
                    Spacer(Modifier.height(6.dp))
                    state.comparisons.take(8).forEachIndexed { index, comparison ->
                        ComparisonBlock(
                            comparison = comparison,
                            currentPath = currentPath,
                            isPlaying = isPlaying,
                            onPlay = playSession
                        )
                        if (index < state.comparisons.take(8).lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 4.dp),
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                            )
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ 달력

@Composable
private fun MonthCard(
    month: YearMonth,
    dayCounts: Map<Int, Int>,
    selectedDate: String,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
    onSelectDate: (String) -> Unit
) {
    val today = LocalDate.now()

    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrevious) {
                Icon(Icons.Rounded.ChevronLeft, contentDescription = "이전 달")
            }
            Text(
                text = "${month.year}년 ${month.monthValue}월",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            if (YearMonth.from(today) != month) {
                TextButton(onClick = onToday) { Text("이번 달") }
            }
            IconButton(onClick = onNext) {
                Icon(Icons.Rounded.ChevronRight, contentDescription = "다음 달")
            }
        }

        Spacer(Modifier.height(6.dp))

        Row(Modifier.fillMaxWidth()) {
            listOf("일", "월", "화", "수", "목", "금", "토").forEachIndexed { index, day ->
                Text(
                    text = day,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = when (index) {
                        0 -> Coral.copy(alpha = 0.8f)
                        6 -> Teal.copy(alpha = 0.9f)
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }

        Spacer(Modifier.height(4.dp))

        val firstOffset = month.atDay(1).dayOfWeek.value % 7
        val daysInMonth = month.lengthOfMonth()
        val cells: List<Int?> = List(firstOffset) { null } + (1..daysInMonth).toList()

        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { day ->
                    if (day == null) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        val date = month.atDay(day)
                        val dateText = date.toDbDate()
                        val count = dayCounts[day] ?: 0
                        val isSelected = dateText == selectedDate
                        val isToday = date == today

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .padding(2.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .then(
                                    if (isSelected) {
                                        Modifier
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                                            .border(
                                                1.dp,
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                                                RoundedCornerShape(12.dp)
                                            )
                                    } else {
                                        Modifier
                                    }
                                )
                                .clickable { onSelectDate(dateText) },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "$day",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                    color = when {
                                        count > 0 -> MaterialTheme.colorScheme.onSurface
                                        isToday -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                Spacer(Modifier.height(3.dp))
                                if (count > 0) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        repeat(count.coerceAtMost(3)) {
                                            Box(
                                                Modifier
                                                    .size(4.dp)
                                                    .background(Coral, CircleShape)
                                            )
                                        }
                                    }
                                } else {
                                    Box(Modifier.height(4.dp))
                                }
                            }
                        }
                    }
                }
                repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(4.dp).background(Coral, CircleShape))
            Spacer(Modifier.width(6.dp))
            Text(
                text = "리딩한 날 · 점 하나가 기록 한 건",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// ------------------------------------------------------------------ 필터

@Composable
private fun FilterRow(
    selected: CalendarFilter,
    pendingCount: Int,
    onSelect: (CalendarFilter) -> Unit
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(CalendarFilter.entries.toList()) { filter ->
            val label = if (filter == CalendarFilter.PENDING) {
                "확인 대기중 ${pendingCount}"
            } else {
                filter.label
            }
            FilterChip(
                selected = selected == filter,
                onClick = { onSelect(filter) },
                shape = RoundedCornerShape(50),
                label = {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (filter == CalendarFilter.PENDING && pendingCount > 0) {
                            FontWeight.Bold
                        } else {
                            FontWeight.Normal
                        }
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = if (filter == CalendarFilter.PENDING) {
                        Amber.copy(alpha = 0.25f)
                    } else {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                    }
                )
            )
        }
    }
}

// ------------------------------------------------------------------ 날짜별 기록 카드

@Composable
private fun SessionCard(
    session: ReadingSessionEntity,
    photoFile: (String) -> File?,
    onClick: () -> Unit
) {
    val firstPhoto = session.photoPaths.firstOrNull()
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (firstPhoto != null) {
                PhotoThumb(file = photoFile(firstPhoto), modifier = Modifier.size(56.dp))
            } else {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(categoryColor(session.category).copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(session.category.emoji, fontSize = 22.sp)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = session.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${session.category.label} · ${formatDuration(session.durationSec)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (session.selfRating > 0) {
                    Spacer(Modifier.height(2.dp))
                    StarRatingDisplay(rating = session.selfRating, starSize = 12.dp)
                }
            }
            Spacer(Modifier.width(8.dp))
            if (session.parentChecked) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(session.stickerType.emoji.ifBlank { "✅" }, fontSize = 20.sp)
                    Text(
                        text = "확인 완료",
                        style = MaterialTheme.typography.labelSmall,
                        color = Teal
                    )
                }
            } else {
                Pill(text = "확인 대기", color = Amber.copy(alpha = 0.18f), textColor = Amber)
            }
        }
    }
}

// ------------------------------------------------------------------ 성장 비교

@Composable
private fun ComparisonBlock(
    comparison: TitleComparison,
    currentPath: String?,
    isPlaying: Boolean,
    onPlay: (ReadingSessionEntity) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = comparison.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Pill(
                text = "${comparison.gapDays}일 사이",
                color = Teal.copy(alpha = 0.16f),
                textColor = Teal
            )
        }
        Spacer(Modifier.height(6.dp))
        CompareRow(
            label = "첫 녹음",
            session = comparison.first,
            currentPath = currentPath,
            isPlaying = isPlaying,
            onPlay = onPlay
        )
        Spacer(Modifier.height(4.dp))
        CompareRow(
            label = "최근 녹음",
            session = comparison.latest,
            currentPath = currentPath,
            isPlaying = isPlaying,
            onPlay = onPlay
        )
    }
}

@Composable
private fun CompareRow(
    label: String,
    session: ReadingSessionEntity,
    currentPath: String?,
    isPlaying: Boolean,
    onPlay: (ReadingSessionEntity) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "${formatShortDate(session.date)} · ${formatDuration(session.durationSec)}",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        // currentPath는 절대 경로이므로 파일 이름으로 비교한다.
        val fileName = session.audioPath
        val isThisPlaying = isPlaying && currentPath != null && fileName != null && currentPath.endsWith("/$fileName")
        PlayPauseButton(
            isPlaying = isThisPlaying,
            onClick = { onPlay(session) },
            size = 34.dp,
            containerColor = if (isThisPlaying) Coral else MaterialTheme.colorScheme.secondaryContainer,
            contentColor = if (isThisPlaying) Color.White else MaterialTheme.colorScheme.onSecondaryContainer
        )
    }
}

private fun formatShortDate(date: String): String {
    val parsed = date.toLocalDateOrNull() ?: return date
    return "%02d.%02d".format(parsed.monthValue, parsed.dayOfMonth)
}
