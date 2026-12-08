package com.syntaxerror.readingstamp.ui.screens.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.syntaxerror.readingstamp.data.model.ReadingSession
import com.syntaxerror.readingstamp.data.model.ReviewLoop
import com.syntaxerror.readingstamp.data.repository.ReadingRepository
import com.syntaxerror.readingstamp.data.repository.SettingsRepository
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

data class ReviewUiState(
    /** 지금 아이. 아직 정해지지 않았으면 null. */
    val childId: String? = null,
    val profileName: String = "우리 아이",
    val pending: List<ReadingSession> = emptyList(),
    val recent: List<ReadingSession> = emptyList(),
    val isLoading: Boolean = true
) {
    val pendingCount: Int get() = pending.size
}

/** 부모 모드 '확인하기' 화면: 확인을 기다리는 아이의 리딩을 모아 보여 준다. */
@OptIn(ExperimentalCoroutinesApi::class)
class ReviewViewModel(
    private val repository: ReadingRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReviewUiState())
    val uiState: StateFlow<ReviewUiState> = _uiState.asStateFlow()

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
                    _uiState.update { it.copy(childId = active.id, profileName = active.name) }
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
                    _uiState.update {
                        it.copy(
                            pending = ReviewLoop.pendingForParent(sessions),
                            recent = ReviewLoop.recentlyConfirmed(sessions),
                            isLoading = false
                        )
                    }
                }
        }
    }

    companion object {
        fun factory(
            repository: ReadingRepository,
            settingsRepository: SettingsRepository
        ) = viewModelFactory {
            initializer { ReviewViewModel(repository, settingsRepository) }
        }
    }
}
