package com.syntaxerror.readingstamp.data.model

/**
 * 앱을 쓰는 사람의 역할.
 *
 * - [PARENT]: 아이의 리딩을 확인하고 칭찬하는 부모 모드 (확인하기 · 캘린더 · 설정)
 * - [CHILD]: 오늘 리딩을 녹음하고 부모님 확인을 받는 아이 모드 (오늘 리딩 · 내 달력)
 *
 * 값은 로컬 설정에 문자열로 저장된다. 저장된 값이 없으면(null) 아직 역할을 고르지 않은
 * 첫 실행 상태로 보고 역할 선택 화면을 보여 준다.
 */
enum class UserRole(val storageKey: String, val label: String) {
    PARENT("PARENT", "부모 모드"),
    CHILD("CHILD", "아이 모드");

    companion object {
        fun fromStorage(value: String?): UserRole? =
            entries.firstOrNull { it.storageKey == value }
    }
}
