package com.shurimp.weet_remake.repository

import com.shurimp.weet_remake.domain.MemberCoupon
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query

interface MemberCouponRepository : JpaRepository<MemberCoupon, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select mc from MemberCoupon mc where mc.id = :id")
    fun findByIdForUpdate(id: Long): MemberCoupon?
}