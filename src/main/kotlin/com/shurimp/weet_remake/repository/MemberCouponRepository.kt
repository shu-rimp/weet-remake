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

    fun existsByMemberIdAndCouponId(memberId: Long, couponId: Long): Boolean

    @Query("select mc.coupon.id from MemberCoupon mc where mc.member.id = :memberId")
    fun findCouponIdsByMemberId(memberId: Long): List<Long>

    /** 내 쿠폰함: 쿠폰 정보까지 한 번에 (N+1 방지) */
    @Query("select mc from MemberCoupon mc join fetch mc.coupon where mc.member.id = :memberId order by mc.id desc")
    fun findAllWithCouponByMemberId(memberId: Long): List<MemberCoupon>
}