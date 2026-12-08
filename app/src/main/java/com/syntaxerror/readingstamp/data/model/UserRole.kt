package com.syntaxerror.readingstamp.data.model

/**
 * 앱을 쓰는 사람의 역할.
 *
 * - [PARENT]: 아이의 리딩을 확인하고 칭찬하는 부모 모드 (확인하기 · 캘린더 · 설정)
 * - [CHILD]: 오늘 리딩을 녹음하고 부모님 확인을 받는 아이 모드 (오늘 리딩 · 내 달력)
 *
 * 한 기기 모드에서 지금 역할은 ParentModeController가 정한다. 역할은 저장하지 않는다. 앱을 켜면 늘 [CHILD]이고,
 * 부모 PIN을 확인해야 [PARENT]가 된다. [storageKey]·[fromStorage]는 1.2가 설정에 저장하던 값의 모양이다.
 */
enum class UserRole(val storageKey: String, val label: String) {
    PARENT("PARENT", "부모 모드"),
    CHILD("CHILD", "아이 모드");

    companion object {
        fun fromStorage(value: String?): UserRole? =
            entries.firstOrNull { it.storageKey == value }
    }
}
