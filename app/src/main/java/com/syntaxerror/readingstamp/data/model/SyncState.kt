package com.syntaxerror.readingstamp.data.model

/**
 * 2단계(Firebase 클라우드) 대비 동기화 상태.
 *
 * 로컬 단계(v1.2)에서는 아직 업로더가 없으므로 모든 기록이 [NONE]으로 남는다.
 * 2단계에서 새 기록·수정된 기록은 [PENDING], 업로드 실패는 [FAILED]로 표시한다.
 */
enum class SyncState {
    NONE,
    PENDING,
    FAILED;

    companion object {
        fun fromStorage(value: String?): SyncState =
            entries.firstOrNull { it.name == value } ?: NONE
    }
}
