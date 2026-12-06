package com.syntaxerror.readingstamp.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/** 자녀(아이) 프로필. v1.0은 대표 프로필 1개를 기본 제공한다. */
@Entity(tableName = "child_profiles")
data class ChildProfileEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    /** 하루 목표(분) */
    val dailyGoalMin: Int = 10,
    /** 주간 목표(회/일수) */
    val weeklyGoalDays: Int = 5,
    val createdAt: Long = System.currentTimeMillis()
)
