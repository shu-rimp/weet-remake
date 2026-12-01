package com.shurimp.weet_remake.service

import com.shurimp.weet_remake.common.NotFoundException
import com.shurimp.weet_remake.domain.Coupon
import com.shurimp.weet_remake.domain.MemberCouponState
import com.shurimp.weet_remake.domain.Orders
import com.shurimp.weet_remake.repository.CouponRepository
import com.shurimp.weet_remake.repository.MemberCouponRepository
import com.shurimp.weet_remake.repository.PtClassRepository
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDate

@Service
@Transactional(readOnly = true)
class CouponQueryService(
    private val couponRepository: CouponRepository,
    private val memberCouponRepository: MemberCouponRepository,
    private val ptClassRepository: PtClassRepository,
    private val clock: Clock,
) {
    /** 쿠폰 받기 목록: 내가 이미 받았는지, 지금 받을 수 있는지 함께 */
    fun findIssuable(memberId: Long): List<CouponRow> {
        val today = LocalDate.now(clock)
        val issued = memberCouponRepository.findCouponIdsByMemberId(memberId).toSet()

        return couponRepository.findNotEnded(today).map {
            CouponRow(
                couponId = it.id!!,
                benefit = CouponBenefit.from(it),
                issued = it.id in issued,
                issuable = it.isUsable(today),
            )
        }
    }

    /**
     * 내 쿠폰함. ptClassId를 주면 그 클래스에 적용했을 때의 할인 금액을 서버가 계산해서 함께 준다
     * (할인 규칙을 화면 JS에 다시 구현하지 않는다)
     */
    fun findMine(memberId: Long, ptClassId: Long?): List<MyCouponRow> {
        val today = LocalDate.now(clock)
        val amount = ptClassId?.let {
            ptClassRepository.findByIdOrNull(it)?.amount ?: throw NotFoundException("ptClass not found: $it")
        }

        return memberCouponRepository.findAllWithCouponByMemberId(memberId).map { mc ->
            val usable = mc.state == MemberCouponState.UNUSED && mc.coupon.isUsable(today)
            MyCouponRow(
                memberCouponId = mc.id!!,
                benefit = CouponBenefit.from(mc.coupon),
                state = mc.state,
                usable = usable,
                expectedDiscount = if (usable && amount != null) mc.coupon.discountFor(amount) else null,
            )
        }
    }

    /** 최소 주문 금액을 못 채우거나, 할인 후 금액이 최소 결제 금액보다 작아지면 null (이 클래스에는 못 씀) */
    private fun Coupon.discountFor(amount: Int): Int? {
        if (amount < (minimumOrderAmount ?: 0)) return null
        val discount = calculateDiscount(amount)
        return if (amount - discount >= Orders.MINIMUM_PAYMENT_AMOUNT) discount else null
    }
}

/** 쿠폰 자체의 정보 (화면 표시용) */
data class CouponBenefit(
    val name: String,
    val description: String?,
    val discountPercent: Int?,
    val discountAmount: Int?,
    val minimumOrderAmount: Int?,
    val maximumDiscountAmount: Int?,
    val startDate: LocalDate?,
    val endDate: LocalDate?,
) {
    companion object {
        fun from(c: Coupon) = CouponBenefit(
            c.name, c.description, c.discountPercent, c.discountAmount,
            c.minimumOrderAmount, c.maximumDiscountAmount, c.startDate, c.endDate,
        )
    }
}

data class CouponRow(
    val couponId: Long,
    val benefit: CouponBenefit,
    val issued: Boolean,
    val issuable: Boolean,
)

data class MyCouponRow(
    val memberCouponId: Long,
    val benefit: CouponBenefit,
    val state: MemberCouponState,
    val usable: Boolean,
    val expectedDiscount: Int?,
)
