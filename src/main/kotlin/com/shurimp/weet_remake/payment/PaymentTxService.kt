package com.shurimp.weet_remake.payment

import com.shurimp.weet_remake.common.AmountMismatchException
import com.shurimp.weet_remake.common.NotFoundException
import com.shurimp.weet_remake.domain.OrdersState
import com.shurimp.weet_remake.domain.Payment
import com.shurimp.weet_remake.domain.Reservation
import com.shurimp.weet_remake.repository.MemberCouponRepository
import com.shurimp.weet_remake.repository.OrdersRepository
import com.shurimp.weet_remake.repository.PaymentRepository
import com.shurimp.weet_remake.repository.PtClassRepository
import com.shurimp.weet_remake.repository.ReservationRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant

@Service
class PaymentTxService(
    private val ordersRepository: OrdersRepository,
    private val ptClassRepository: PtClassRepository,
    private val memberCouponRepository: MemberCouponRepository,
    private val paymentRepository: PaymentRepository,
    private val reservationRepository: ReservationRepository,
    private val clock: Clock,
) {
    @Transactional
    fun startConfirm(memberId: Long, orderNo: String, amount: Int): ConfirmTarget {
        val order = ordersRepository.findByOrderNoForUpdate(orderNo)
            ?: throw NotFoundException("order not found: $orderNo")

        // 남의 주문은 응답하지 않음
        if (order.member.id != memberId) throw NotFoundException("order not found: $orderNo")

        // 결제 금액 위변조 방지
        if (order.totalAmount != amount) throw AmountMismatchException("amount mismatch: $amount != ${order.totalAmount}")

        order.confirm(Instant.now(clock)) // PENDING인지, 기한 전인지 확인

        return ConfirmTarget(order.id!!, order.ptClass.id!!, order.memberCoupon?.id)
    }

    @Transactional
    fun completeSuccess(target: ConfirmTarget, result: TossConfirmResult.Success) {
        // 락 순서: 쿠폰 -> 주문
        target.memberCouponId?.let {
            memberCouponRepository.findByIdForUpdate(it)
        }
        val order = ordersRepository.findByIdForUpdate(target.orderId)!!

        if (order.state != OrdersState.CONFIRMING) return // 복구 작업이 먼저 처리한 경우

        order.pay() // 쿠폰 USED + 주문 PAID
        paymentRepository.save(
            Payment(
                order = order,
                paymentKey = result.paymentKey,
                amount = result.totalAmount,
                method = result.method,
                paidAt = result.approvedAt,
                state = result.status,
            )
        )

        reservationRepository.save(Reservation(order = order))
    }

    @Transactional
    fun completeFailure(target: ConfirmTarget, reason: String) {
        // 락 순서: 클래스 -> 쿠폰 -> 주문
        ptClassRepository.findByIdForUpdate(target.ptClassId)
        target.memberCouponId?.let {
            memberCouponRepository.findByIdForUpdate(it)
        }
        val order = ordersRepository.findByIdForUpdate(target.orderId)!!

        if (order.state != OrdersState.CONFIRMING) return

        order.fail(reason.take(500))
    }
}