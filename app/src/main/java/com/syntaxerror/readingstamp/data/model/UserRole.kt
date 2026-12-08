package com.syntaxerror.readingstamp.data.model

/**
 * 앱을 쓰는 사람의 역할.
 *
 * - [PARENT]: 아이의 리딩을 확인하고 칭찬하는 부모 모드 (확인하기 · 캘린더 · 설정)
 * - [CHILD]: 오늘 리딩을 녹음하고 부모님 확인을 받는 아이 모드 (오늘 리딩 · 내 달력)
 * - [FAMILY]: 한 화면으로 아이와 부모가 같이 쓰는 가족 화면 (오늘 리딩 · 달력 · 확인하기 · 설정). 무료 시험판(1.3.1)처럼
 *   부모 문을 끄면 컨트롤러 역할과 상관없이 늘 이 역할이다(NavigationPlan.roleFor).
 *
 * 한 기기 모드에서 지금 역할은 ParentModeController가 정한다. 역할은 저장하지 않는다. 앱을 켜면 늘 [CHILD]이고,
 * 부모 PIN을 확인해야 [PARENT]가 된다. [FAMILY]는 컨트롤러가 정하지 않고 부모 문 스위치가 꺼졌을 때 화면 쪽에서 정한다.
 * [storageKey]·[fromStorage]는 1.2가 설정에 저장하던 값의 모양이다.
 */
enum class UserRole(val storageKey: String, val label: String) {
    PARENT("PARENT", "부모 모드"),
    CHILD("CHILD", "아이 모드"),
    FAMILY("FAMILY", "가족");

    companion object {
        fun fromStorage(value: String?): UserRole? =
            entries.firstOrNull { it.storageKey == value }
    }
}
