package com.syntaxerror.readingstamp.data.local

import androidx.room.Embedded
import androidx.room.Relation

/**
 * 기록 한 건과 거기 딸린 행 묶음. 질의는 `@Transaction`으로 읽는다.
 *
 * [Relation]은 지움 표시를 거르지 않으므로 녹음 판·사진·확인에는 지운 행도 들어 있다.
 * 어느 행을 쓸지는 `SessionMapper`가 정한다.
 */
data class SessionBundle(
    @Embedded val session: SessionEntity,
    @Relation(parentColumn = "bookId", entityColumn = "id") val book: BookEntity?,
    @Relation(parentColumn = "id", entityColumn = "sessionId") val recordings: List<RecordingEntity>,
    @Relation(parentColumn = "id", entityColumn = "sessionId") val photos: List<PhotoEntity>,
    @Relation(parentColumn = "id", entityColumn = "sessionId") val reviews: List<ReviewEntity>
)
