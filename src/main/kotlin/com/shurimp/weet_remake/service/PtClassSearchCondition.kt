package com.shurimp.weet_remake.service

import com.shurimp.weet_remake.domain.PtClassType

data class PtClassSearchCondition(
    val type: PtClassType? = null, // null이면 전체 타입
    val recruitingOnly: Boolean = false,
)