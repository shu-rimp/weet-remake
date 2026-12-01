package com.shurimp.weet_remake.service

import com.shurimp.weet_remake.common.AlreadyIssuedException
import com.shurimp.weet_remake.common.NotFoundException
import com.shurimp.weet_remake.domain.MemberCoupon
import com.shurimp.weet_remake.repository.CouponRepository
import com.shurimp.weet_remake.repository.MemberCouponRepository
import com.shurimp.weet_remake.repository.MemberRepository
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDate

@Service
class CouponService(
    private val memberRepository: MemberRepository,
    private val couponRepository: CouponRepository,
    private val memberCouponRepository: MemberCouponRepository,
    private val clock: Clock,
) {
    /** 쿠폰 발급: 한 회원은 같은 쿠폰을 한 장만 받을 수 있음 */
    @Transactional
    fun issue(memberId: Long, couponId: Long): Long {
        val today = LocalDate.now(clock)

        val member = memberRepository.findByIdOrNull(memberId)
            ?: throw NotFoundException("member not found: $memberId")
        val coupon = couponRepository.findByIdOrNull(couponId)
            ?: throw NotFoundException("coupon not found: $couponId")
        check(coupon.isUsable(today)) { "coupon is not usable on $today" }

        if (memberCouponRepository.existsByMemberIdAndCouponId(memberId, couponId)) {
            throw AlreadyIssuedException("already issued: member=$memberId, coupon=$couponId")
        }

        return memberCouponRepository.save(MemberCoupon(member, coupon)).id!!
    }
}