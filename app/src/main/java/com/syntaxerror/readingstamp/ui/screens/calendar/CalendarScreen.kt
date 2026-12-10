@file:OptIn(ExperimentalLayoutApi::class)

package com.syntaxerror.readingstamp.ui.screens.calendar

import com.syntaxerror.readingstamp.ui.theme.SundayRed
import com.syntaxerror.readingstamp.ui.theme.Dimens
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import com.syntaxerror.readingstamp.ui.components.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.syntaxerror.readingstamp.ReadingStampApp
import com.syntaxerror.readingstamp.data.model.ReadingSession
import com.syntaxerror.readingstamp.data.model.TitleComparison
import com.syntaxerror.readingstamp.data.model.ReviewLoop
import com.syntaxerror.readingstamp.data.model.StickerType
import com.syntaxerror.readingstamp.data.model.formatDuration
import com.syntaxerror.readingstamp.data.model.formatFriendlyDate
import com.syntaxerror.readingstamp.data.model.toDbDate
import com.syntaxerror.readingstamp.data.model.toLocalDateOrNull
import com.syntaxerror.readingstamp.ui.components.CategoryTag
import com.syntaxerror.readingstamp.ui.components.DonePill
import com.syntaxerror.readingstamp.ui.components.EmptyState
import com.syntaxerror.readingstamp.ui.components.SectionCard
import com.syntaxerror.readingstamp.ui.components.WaitingPill
import com.syntaxerror.readingstamp.ui.theme.Blue
import com.syntaxerror.readingstamp.ui.theme.BlueSoft
import com.syntaxerror.readingstamp.ui.theme.BlueSoftStrong
import com.syntaxerror.readingstamp.ui.theme.CardBorder
import com.syntaxerror.readingstamp.ui.theme.CardWhite
import com.syntaxerror.readingstamp.ui.theme.CompareBg
import com.syntaxerror.readingstamp.ui.theme.CompareBorder
import com.syntaxerror.readingstamp.ui.theme.CompareInk
import com.syntaxerror.readingstamp.ui.theme.Success
import com.syntaxerror.readingstamp.ui.theme.SuccessBorder
import com.syntaxerror.readingstamp.ui.theme.SuccessSoft
import com.syntaxerror.readingstamp.ui.theme.TextMain
import com.syntaxerror.readingstamp.ui.theme.TextSub
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalendarScreen(
    viewModel: CalendarViewModel,
    snackbarHostState: SnackbarHostState,
    childMode: Boolean = false,
    onOpenDetail: (String) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val app = context.applicationContext as ReadingStampApp
    val scope = rememberCoroutineScope()

    val player = viewModel.player
    val isPlaying by player.isPlaying.collectAsStateWithLifecycle()
    val currentPath by player.currentPath.collectAsStateWithLifecycle()
    val playbackError by player.errorMessage.collectAsStateWithLifecycle()

    var showAllMonth by rememberSaveable { mutableStateOf(false) }
    var comparisonIndex by rememberSaveable { mutableIntStateOf(0) }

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

    val playSession: (ReadingSession) -> Unit = { session ->
        val file = app.files.resolveAudio(session.audioPath)
        if (file == null) {
            scope.launch { snackbarHostState.showSnackbar("녹음 파일을 찾을 수 없어요.") }
        } else {
            player.toggle(file)
        }
    }

    val comparisons = state.comparisons
    val selectedComparison = comparisons.getOrNull(
        comparisonIndex.coerceIn(0, (comparisons.size - 1).coerceAtLeast(0))
    )

    // '전체 보기'에서는 이번 달 기록을 날짜 구분 없이 모두 보여 준다.
    val monthRecords = remember(state.allSessions, state.month, state.filter) {
        state.allSessions
            .filter { session ->
                val inMonth = session.date.toLocalDateOrNull()?.let { YearMonth.from(it) == state.month } == true
                val matches = when (state.filter) {
                    CalendarFilter.ALL -> true
                    CalendarFilter.PENDING -> !session.parentChecked
                    else -> state.filter.matchesCategory(session.category)
                }
                inMonth && matches
            }
            .sortedWith(compareByDescending<ReadingSession> { it.date }.thenByDescending { it.createdAt })
    }
    val visibleRecords = if (showAllMonth) monthRecords else state.selectedSessions

    // 아이 모드: 부모님이 확인한 날은 초록 '확인' 도장으로 구분한다.
    val confirmedDays = remember(state.allSessions, state.month) {
        if (!childMode) {
            emptySet<Int>()
        } else {
            ReviewLoop.dayMarks(state.allSessions)
                .filterValues { it == ReviewLoop.DayMark.CONFIRMED }
                .keys
                .mapNotNull { date ->
                    date.toLocalDateOrNull()?.let { parsed ->
                        if (YearMonth.from(parsed) == state.month) parsed.dayOfMonth else null
                    }
                }
                .toSet()
        }
    }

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
        if (childMode) {
            item {
                Column {
                    Text(
                        text = "내 달력",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextMain
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "읽은 날과 부모님이 보내 준 확인 도장을 볼 수 있어요",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSub
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${state.month.year}년 ${state.month.monthValue}월",
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextMain,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    onClick = {
                        showAllMonth = !showAllMonth
                        player.pause()
                    },
                    shape = RoundedCornerShape(50),
                    color = if (showAllMonth) Blue else BlueSoft
                ) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = Dimens.chipHeightSm)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "전체 보기",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (showAllMonth) Color.White else Blue
                        )
                        Spacer(Modifier.width(3.dp))
                        Icon(
                            imageVector = if (showAllMonth) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = if (showAllMonth) Color.White else Blue,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        item {
            MonthCard(
                month = state.month,
                dayCounts = state.monthDayCounts,
                confirmedDays = confirmedDays,
                childMode = childMode,
                selectedDate = state.selectedDate,
                isCurrentMonth = YearMonth.from(LocalDate.now()) == state.month,
                onPrevious = viewModel::previousMonth,
                onNext = viewModel::nextMonth,
                onToday = viewModel::goToToday,
                onSelectDate = { date ->
                    showAllMonth = false
                    viewModel.selectDate(date)
                }
            )
        }

        if (comparisons.isNotEmpty() && selectedComparison != null) {
            item {
                GrowthCompareCard(
                    comparisons = comparisons,
                    selected = selectedComparison,
                    selectedIndex = comparisonIndex,
                    currentPath = currentPath,
                    isPlaying = isPlaying,
                    onSelect = {
                        player.pause()
                        comparisonIndex = it
                    },
                    onPlay = playSession
                )
            }
        } else {
            item { GrowthEmptyCard() }
        }

        item {
            FilterRow(
                selected = state.filter,
                pendingCount = state.pendingCount,
                childMode = childMode,
                onSelect = { filter ->
                    viewModel.selectFilter(filter)
                }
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
                        text = when {
                            isPending && childMode -> "확인 대기 ${state.pendingCount}건"
                            isPending -> "확인 대기중 ${state.pendingCount}건"
                            showAllMonth -> "${state.month.monthValue}월 리딩 기록 ${visibleRecords.size}개"
                            else -> "${formatFriendlyDate(state.selectedDate)} 리딩 기록"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextMain
                    )
                    if (!isPending && !showAllMonth) {
                        Text(
                            text = "기록 ${visibleRecords.size}개",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSub
                        )
                    }
                }
                if (isPending && state.pendingCount > 0) {
                    WaitingPill()
                }
            }
        }

        if (visibleRecords.isEmpty()) {
            item {
                EmptyState(
                    emoji = if (state.filter == CalendarFilter.PENDING) "✅" else "🗓️",
                    title = if (state.filter == CalendarFilter.PENDING) {
                        "확인 대기중인 기록이 없어요"
                    } else {
                        "이 날은 기록이 없어요"
                    },
                    description = if (state.filter == CalendarFilter.PENDING) {
                        if (childMode) {
                            "부모님이 모두 확인해 주셨어요."
                        } else {
                            "모든 기록에 부모 확인 도장이 찍혀 있어요."
                        }
                    } else if (childMode) {
                        "부모님이 확인해 주시면 이 날짜에 확인 도장이 생겨요."
                    } else {
                        "다른 날짜를 눌러 보거나, 오늘 리딩을 기록해 보세요."
                    }
                )
            }
        } else {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    visibleRecords.forEach { session ->
                        SessionCard(
                            session = session,
                            showDate = showAllMonth,
                            childMode = childMode,
                            onClick = { onOpenDetail(session.id) }
                        )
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
    confirmedDays: Set<Int>,
    childMode: Boolean,
    selectedDate: String,
    isCurrentMonth: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
    onSelectDate: (String) -> Unit
) {
    val today = LocalDate.now()

    SectionCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Spacer(Modifier.weight(1f))
            if (!isCurrentMonth) {
                TextButton(onClick = onToday, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("이번 달", style = MaterialTheme.typography.labelMedium, color = Blue)
                }
            }
            IconButton(onClick = onPrevious, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Rounded.ChevronLeft,
                    contentDescription = "이전 달",
                    tint = TextSub,
                    modifier = Modifier.size(22.dp)
                )
            }
            IconButton(onClick = onNext, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Rounded.ChevronRight,
                    contentDescription = "다음 달",
                    tint = TextSub,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth()) {
            listOf("일", "월", "화", "수", "목", "금", "토").forEachIndexed { index, day ->
                Text(
                    text = day,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = when (index) {
                        0 -> SundayRed
                        6 -> Blue
                        else -> TextSub
                    }
                )
            }
        }

        Spacer(Modifier.height(8.dp))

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
                        val confirmed = day in confirmedDays
                        val isSelected = dateText == selectedDate
                        val isToday = date == today

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelectDate(dateText) }
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 32.dp, height = 30.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .then(
                                        when {
                                            isToday && confirmed -> Modifier
                                                .background(SuccessSoft)
                                                .border(1.5.dp, Blue, RoundedCornerShape(8.dp))

                                            isToday -> Modifier
                                                .background(CardWhite)
                                                .border(1.5.dp, Blue, RoundedCornerShape(8.dp))

                                            confirmed -> Modifier
                                                .background(SuccessSoft)
                                                .border(1.dp, SuccessBorder, RoundedCornerShape(8.dp))

                                            count > 0 && childMode -> Modifier
                                                .background(BlueSoft)
                                                .border(1.dp, BlueSoftStrong, RoundedCornerShape(8.dp))

                                            count > 0 -> Modifier
                                                .background(SuccessSoft)
                                                .border(1.dp, SuccessBorder, RoundedCornerShape(8.dp))

                                            isSelected -> Modifier.background(BlueSoft)

                                            else -> Modifier
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "$day",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isToday || count > 0) FontWeight.SemiBold else FontWeight.Normal,
                                    color = when {
                                        isToday && confirmed -> Success
                                        isToday -> Blue
                                        confirmed -> Success
                                        count > 0 && childMode -> Blue
                                        count > 0 -> Success
                                        else -> TextSub
                                    }
                                )
                            }
                            if (isToday) {
                                Spacer(Modifier.height(1.dp))
                                Text(
                                    text = if (childMode && confirmed) "오늘 확인" else "오늘",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 9.sp,
                                    color = if (childMode && confirmed) Success else Blue
                                )
                            } else if (count > 0) {
                                Spacer(Modifier.height(1.dp))
                                Text(
                                    text = if (childMode && confirmed) "확인" else "완료",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 9.sp,
                                    color = if (childMode && confirmed) Success else if (childMode) Blue else Success
                                )
                            }
                        }
                    }
                }
                repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

// ------------------------------------------------------------------ 필터

@Composable
private fun FilterRow(
    selected: CalendarFilter,
    pendingCount: Int,
    childMode: Boolean,
    onSelect: (CalendarFilter) -> Unit
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(CalendarFilter.entries.toList()) { filter ->
            val label = if (filter == CalendarFilter.PENDING) {
                if (childMode) "확인 대기 $pendingCount" else "확인 대기중 $pendingCount"
            } else {
                filter.label
            }
            val isSelected = selected == filter
            Surface(
                onClick = { onSelect(filter) },
                shape = RoundedCornerShape(50),
                color = if (isSelected) Blue else CardWhite,
                border = if (isSelected) null else BorderStroke(1.dp, CardBorder)
            ) {
                Text(
                    text = label,
                    modifier = Modifier
                        .heightIn(min = Dimens.chipHeightSm)
                        .padding(horizontal = 13.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSelected) Color.White else TextMain
                )
            }
        }
    }
}

// ------------------------------------------------------------------ 날짜별 기록 카드

@Composable
private fun SessionCard(
    session: ReadingSession,
    showDate: Boolean,
    childMode: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = CardWhite,
        border = BorderStroke(1.dp, CardBorder)
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CategoryTag(session.category)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = session.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (!childMode && session.parentChecked) Success else TextMain,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(5.dp))
            // 확인 표시는 제목 줄이 아니라 이 줄에 둔다. 제목 줄에 두면 작은 화면·큰 글자에서 제목이 잘렸다.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = buildString {
                        if (showDate) append("${formatShortDate(session.date)} · ")
                        append(formatDuration(session.durationSec))
                        val photos = session.photoPaths.size
                        if (photos > 0) append(" · 사진 ${photos}장")
                        if (!childMode) {
                            append(" · ")
                            append(if (session.parentChecked) "칭찬 완료" else "부모 확인 대기중")
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (!childMode && session.parentChecked) Success else TextSub,
                    modifier = Modifier.weight(1f)
                )
                if (childMode) {
                    Spacer(Modifier.width(8.dp))
                    if (session.parentChecked) {
                        DonePill(text = "확인 완료")
                    } else {
                        WaitingPill(text = "확인 대기")
                    }
                }
            }

            // 아이 모드: 부모님이 보낸 스티커와 한 줄 메모를 그대로 보여 준다.
            if (childMode && session.parentChecked) {
                Spacer(Modifier.height(9.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SuccessSoft
                ) {
                    Column(Modifier.padding(horizontal = 11.dp, vertical = 8.dp)) {
                        val sticker = session.effectiveSticker
                        Text(
                            text = if (sticker == StickerType.NONE) {
                                "⭐ 부모님이 확인했어요"
                            } else {
                                "${sticker.emoji} ${sticker.label}"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Success
                        )
                        if (!session.parentNote.isNullOrBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = "\"${session.parentNote}\"",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMain
                            )
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ 발음 성장 비교

@Composable
private fun GrowthEmptyCard() {
    SectionCard(
        color = CompareBg,
        borderColor = CompareBorder,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp)
    ) {
        Text(
            text = "발음 성장 비교 (무료)",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = CompareInk
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "같은 책을 두 번 읽으면 첫 녹음과 최근 녹음을 나란히 들으며 성장을 비교할 수 있어요.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMain
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GrowthCompareCard(
    comparisons: List<TitleComparison>,
    selected: TitleComparison,
    selectedIndex: Int,
    currentPath: String?,
    isPlaying: Boolean,
    onSelect: (Int) -> Unit,
    onPlay: (ReadingSession) -> Unit
) {
    SectionCard(
        color = CompareBg,
        borderColor = CompareBorder,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp)
    ) {
        Text(
            text = "발음 성장 비교 (무료)",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = CompareInk
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "${selected.title} 기준 ${gapLabel(selected.gapDays)} vs 오늘",
            style = MaterialTheme.typography.bodySmall,
            color = TextMain,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CompareButton(
                label = "${formatShortDate(selected.first.date)} 첫 녹음 (${formatDuration(selected.first.durationSec)})",
                session = selected.first,
                currentPath = currentPath,
                isPlaying = isPlaying,
                filled = false,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onPlay = onPlay
            )
            CompareButton(
                label = "${formatShortDate(selected.latest.date)} 최근 (${formatDuration(selected.latest.durationSec)})",
                session = selected.latest,
                currentPath = currentPath,
                isPlaying = isPlaying,
                filled = true,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onPlay = onPlay
            )
        }
        if (comparisons.size > 1) {
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                comparisons.take(6).forEachIndexed { index, comparison ->
                    val isSelected = index == selectedIndex
                    Surface(
                        onClick = { onSelect(index) },
                        shape = RoundedCornerShape(50),
                        color = if (isSelected) CompareBorder.copy(alpha = 0.45f) else CardWhite.copy(alpha = 0.75f),
                        border = BorderStroke(1.dp, CompareBorder.copy(alpha = 0.7f))
                    ) {
                        Text(
                            text = comparison.title,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = CompareInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompareButton(
    label: String,
    session: ReadingSession,
    currentPath: String?,
    isPlaying: Boolean,
    filled: Boolean,
    modifier: Modifier = Modifier,
    onPlay: (ReadingSession) -> Unit
) {
    val playingThis = isPlaying && currentPath != null &&
        session.audioPath != null && currentPath.endsWith("/${session.audioPath}")
    Surface(
        onClick = { onPlay(session) },
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = if (filled) Blue else CardWhite,
        border = if (filled) null else BorderStroke(1.dp, CardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .heightIn(min = 44.dp)
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (playingThis) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (playingThis) "일시정지" else "재생",
                tint = if (filled) Color.White else TextMain,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = if (filled) Color.White else TextMain
            )
        }
    }
}

private fun gapLabel(days: Long): String = when {
    days <= 0L -> "같은 날"
    days < 28L -> "${days}일 전"
    days in 28L..31L -> "1달 전"
    else -> "${days / 30L}개월 전"
}

private fun formatShortDate(date: String): String {
    val parsed = date.toLocalDateOrNull() ?: return date
    return "%02d/%02d".format(parsed.monthValue, parsed.dayOfMonth)
}
