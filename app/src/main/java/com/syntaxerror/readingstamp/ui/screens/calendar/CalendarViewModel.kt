package com.syntaxerror.readingstamp.ui.screens.calendar

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.ReadingSession
import com.syntaxerror.readingstamp.data.model.TitleComparison
import com.syntaxerror.readingstamp.data.model.toDbDate
import com.syntaxerror.readingstamp.data.model.toLocalDateOrNull
import com.syntaxerror.readingstamp.data.repository.ReadingRepository
import com.syntaxerror.readingstamp.data.repository.SettingsRepository
import com.syntaxerror.readingstamp.media.AudioPlayerManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

enum class CalendarFilter(val label: String) {
    ALL("전체"),
    PENDING("확인 대기중"),
    NEWS("키즈영어신문"),
    BOOK("영어책"),
    TEXTBOOK("교재"),
    ETC("기타");

    fun matchesCategory(category: ReadingCategory): Boolean = when (this) {
        ALL, PENDING -> true
        NEWS -> category == ReadingCategory.NEWS
        BOOK -> category == ReadingCategory.BOOK
        TEXTBOOK -> category == ReadingCategory.TEXTBOOK
        ETC -> category == ReadingCategory.ETC
    }
}

data class CalendarUiState(
    /** 지금 아이. 아직 정해지지 않았으면 null. */
    val childId: String? = null,
    val profileName: String = "우리 아이",
    val month: YearMonth = YearMonth.now(),
    val selectedDate: String = LocalDate.now().toDbDate(),
    val filter: CalendarFilter = CalendarFilter.ALL,
    val allSessions: List<ReadingSession> = emptyList(),
    val pendingSessions: List<ReadingSession> = emptyList(),
    val monthDayCounts: Map<Int, Int> = emptyMap(),
    val selectedSessions: List<ReadingSession> = emptyList(),
    val comparisons: List<TitleComparison> = emptyList()
) {
    val pendingCount: Int get() = pendingSessions.size
}

@OptIn(ExperimentalCoroutinesApi::class)
class CalendarViewModel(
    private val repository: ReadingRepository,
    private val settingsRepository: SettingsRepository,
    appContext: Context
) : ViewModel() {

    /** 성장 비교 카드의 재생을 담당. onCleared에서 해제한다. */
    val player: AudioPlayerManager = AudioPlayerManager(appContext)

    private val _uiState = MutableStateFlow(CalendarUiState())
    val uiState: StateFlow<CalendarUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                settingsRepository.settings,
                repository.observeChildren()
            ) { settings, children -> settings to children }
                .collect { (settings, children) ->
                    val active = children.firstOrNull { it.id == settings.activeChildId }
                        ?: children.firstOrNull()
                        ?: return@collect
                    _uiState.update { recompute(it.copy(childId = active.id, profileName = active.name)) }
                }
        }

        viewModelScope.launch {
            _uiState
                .map { it.childId }
                .distinctUntilChanged()
                .flatMapLatest { childId ->
                    if (childId == null) flowOf(emptyList())
                    else repository.observeSessions(childId)
                }
                .collect { sessions ->
                    _uiState.update { recompute(it.copy(allSessions = sessions)) }
                }
        }

        viewModelScope.launch {
            _uiState
                .map { it.childId }
                .distinctUntilChanged()
                .flatMapLatest { childId ->
                    if (childId == null) flowOf(emptyList())
                    else repository.observePending(childId)
                }
                .collect { pending ->
                    _uiState.update { recompute(it.copy(pendingSessions = pending)) }
                }
        }
    }

    fun previousMonth() {
        _uiState.update {
            val month = it.month.minusMonths(1)
            recompute(it.copy(month = month, selectedDate = month.atDay(1).toDbDate()))
        }
    }

    fun nextMonth() {
        _uiState.update {
            val month = it.month.plusMonths(1)
            recompute(it.copy(month = month, selectedDate = month.atDay(1).toDbDate()))
        }
    }

    fun goToToday() {
        val today = LocalDate.now()
        _uiState.update {
            recompute(
                it.copy(month = YearMonth.from(today), selectedDate = today.toDbDate())
            )
        }
    }

    fun selectDate(date: String) {
        _uiState.update {
            val parsed = date.toLocalDateOrNull()
            recompute(
                it.copy(
                    selectedDate = date,
                    month = parsed?.let(YearMonth::from) ?: it.month,
                    filter = if (it.filter == CalendarFilter.PENDING) CalendarFilter.ALL else it.filter
                )
            )
        }
    }

    fun selectFilter(filter: CalendarFilter) {
        _uiState.update { recompute(it.copy(filter = filter)) }
    }

    private fun recompute(state: CalendarUiState): CalendarUiState {
        val monthSessions = state.allSessions.filter { session ->
            session.date.toLocalDateOrNull()?.let { YearMonth.from(it) == state.month } == true
        }
        val dayCounts = monthSessions
            .groupBy { it.date.toLocalDateOrNull()?.dayOfMonth ?: 0 }
            .mapValues { it.value.size }

        val filtered = when (state.filter) {
            CalendarFilter.ALL -> state.allSessions
            CalendarFilter.PENDING -> state.pendingSessions
            else -> state.allSessions.filter { state.filter.matchesCategory(it.category) }
        }

        val selected = if (state.filter == CalendarFilter.PENDING) {
            state.pendingSessions
        } else {
            filtered.filter { it.date == state.selectedDate }
                .sortedByDescending { it.createdAt }
        }

        return state.copy(
            monthDayCounts = dayCounts,
            selectedSessions = selected,
            comparisons = repository.buildComparisons(filtered)
        )
    }

    override fun onCleared() {
        super.onCleared()
        runCatching { player.release() }
    }

    companion object {
        fun factory(
            repository: ReadingRepository,
            settingsRepository: SettingsRepository,
            appContext: Context
        ) = viewModelFactory {
            initializer { CalendarViewModel(repository, settingsRepository, appContext) }
        }
    }
}
