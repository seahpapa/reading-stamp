package com.syntaxerror.readingstamp

/** 판마다 켜고 끄는 기능 스위치. */
object AppFeatures {
    /**
     * 부모 문(부모 PIN·복구 코드·부모 화면·5분 뒤 아이 화면으로 돌아가기)을 쓰는지.
     *
     * 무료 시험판(1.3.1)은 false. true면 1.3.0처럼 아이·부모 화면이 나뉘고 PIN을 쓴다.
     * const라서 `if`에 바로 쓰면 '조건이 늘 같다'는 경고가 나므로, 값은 인자로 넘겨 쓴다.
     */
    const val PARENT_GATE: Boolean = false
}
