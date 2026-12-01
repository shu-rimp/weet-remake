package com.shurimp.weet_remake.service

import com.shurimp.weet_remake.domain.PtClassState
import com.shurimp.weet_remake.domain.PtClassType
import java.time.LocalDate

data class PtClassDetail(
    val id: Long,
    val title: String,
    val description: String?,
    val type: PtClassType,
    val trainerName: String,
    val trainerIntro: String?,
    val trainerCareer: String?,
    val amount: Int,
    val capacity: Int,
    val reservedCount: Int,
    val state: PtClassState,
    val startDate: LocalDate?,
    val endDate: LocalDate?,
    val count: Int?,
)
