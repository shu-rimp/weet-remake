package com.shurimp.weet_remake.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.test.util.ReflectionTestUtils
import java.time.Instant
import java.time.LocalDate
import kotlin.test.assertFailsWith

class PaymentTest {

    private val member = Member(
        email = "member@test.com",
        name = "회원",
        role = MemberRole.MEMBER,
        password = "password",
    ).also { ReflectionTestUtils.setField(it, "id", 1L) }

    private val trainer = Trainer(
        member = Member(
            email = "trainer@test.com",
            name = "김철수",
            role = MemberRole.TRAINER,
            password = "password",
        )
    )

    private val ptClass = PtClass(
        trainer = trainer,
        type = PtClassType.COUNT,
        title = "횟수제 PT",
        count = 10,
        amount = 100000,
        capacity = 10,
    )

    private val orderedAt = Instant.parse("2026-11-15T01:00:00Z")
    private val paidAt = Instant.parse("2026-11-15T01:05:00Z")

    private fun pendingOrder(memberCoupon: MemberCoupon? = null) = Orders(
        orderNo = "order-0001",
        member = member,
        ptClass = ptClass,
        memberCoupon = memberCoupon,
        orderedAt = orderedAt,
    )

    private fun paidOrder(memberCoupon: MemberCoupon? = null) =
        pendingOrder(memberCoupon).apply { confirm(orderedAt); pay() }

    /** 결제 취소는 환불을 시작한 주문(REFUNDING)에서만 가능 */
    private fun refundingPayment(): Payment = payment().also { it.order.startRefund() }

    private fun payment(
        order: Orders = paidOrder(),
        paymentKey: String = "tgen_20261115010500abcd",
        amount: Int = order.totalAmount,
        state: String = "DONE",
    ) = Payment(
        order = order,
        paymentKey = paymentKey,
        amount = amount,
        method = "카드",
        paidAt = paidAt,
        state = state,
    )

    @Nested
    inner class 생성 {

        @Test
        fun `결제 완료된 주문으로 결제를 저장할 수 있다`() {
            val payment = payment()

            assertEquals("DONE", payment.state)
            assertEquals(100000, payment.amount)
            assertEquals(paidAt, payment.paidAt)
            assertNull(payment.canceledAt)
            assertNull(payment.cancelReason)
        }

        @Test
        fun `쿠폰 할인된 주문은 할인 후 금액으로 결제한다`() {
            val coupon = Coupon(name = "5000원 할인 쿠폰", discountAmount = 5000)
            val memberCoupon = MemberCoupon(member = member, coupon = coupon)
                .apply { reserve(LocalDate.of(2026, 11, 15)) }
            val order = paidOrder(memberCoupon)

            assertEquals(95000, payment(order = order).amount)
        }

        @Test
        fun `paymentKey가 비어 있으면 저장할 수 없다`() {
            assertFailsWith<IllegalArgumentException> { payment(paymentKey = "") }
            assertFailsWith<IllegalArgumentException> { payment(paymentKey = "   ") }
        }

        @Test
        fun `결제 금액이 주문 금액과 다르면 저장할 수 없다`() {
            assertFailsWith<IllegalArgumentException> { payment(amount = 99999) }
            assertFailsWith<IllegalArgumentException> { payment(amount = 100001) }
        }

        @Test
        fun `결제 완료되지 않은 주문으로는 저장할 수 없다`() {
            assertFailsWith<IllegalStateException> { payment(order = pendingOrder()) }
            assertFailsWith<IllegalStateException> { payment(order = pendingOrder().apply { confirm(orderedAt) }) }
        }

        @Test
        fun `토스 상태가 DONE이 아니면 저장할 수 없다`() {
            assertFailsWith<IllegalArgumentException> { payment(state = "WAITING_FOR_DEPOSIT") }
            assertFailsWith<IllegalArgumentException> { payment(state = "ABORTED") }
        }
    }

    @Nested
    inner class 취소 {

        private val canceledAt = Instant.parse("2026-11-16T03:00:00Z")

        @Test
        fun `결제를 취소하면 상태와 취소 시각과 사유가 기록된다`() {
            val payment = refundingPayment()
            payment.cancel("CANCELED", canceledAt, "고객 요청")

            assertEquals("CANCELED", payment.state)
            assertEquals(canceledAt, payment.canceledAt)
            assertEquals("고객 요청", payment.cancelReason)
        }

        @Test
        fun `결제 시각과 같은 시각에 취소할 수 있다`() {
            val payment = refundingPayment()
            payment.cancel("CANCELED", paidAt, "고객 요청")

            assertEquals(paidAt, payment.canceledAt)
        }

        @Test
        fun `취소 시각이 결제 시각보다 앞서면 취소할 수 없다`() {
            assertFailsWith<IllegalArgumentException> {
                refundingPayment().cancel("CANCELED", paidAt.minusSeconds(1), "고객 요청")
            }
        }

        @Test
        fun `이미 취소된 결제는 다시 취소할 수 없다`() {
            val payment = refundingPayment()
            payment.cancel("CANCELED", canceledAt, "고객 요청")

            assertFailsWith<IllegalStateException> {
                payment.cancel("CANCELED", canceledAt, "고객 요청")
            }
        }

        @Test
        fun `환불을 시작하지 않은 주문의 결제는 취소할 수 없다`() {
            assertFailsWith<IllegalStateException> {
                payment().cancel("CANCELED", canceledAt, "고객 요청")
            }
        }

        @Test
        fun `주문 환불이 끝난 뒤에는 결제를 취소할 수 없다`() {
            val order = paidOrder()
            val payment = payment(order = order)
            order.startRefund()
            order.refund()

            assertFailsWith<IllegalStateException> {
                payment.cancel("CANCELED", canceledAt, "고객 요청")
            }
        }

        @Test
        fun `결제 취소 후 주문을 환불할 수 있다`() {
            val order = paidOrder()
            val payment = payment(order = order)
            order.startRefund()

            payment.cancel("CANCELED", canceledAt, "고객 요청")
            order.refund()

            assertEquals("CANCELED", payment.state)
            assertEquals(OrdersState.REFUNDED, order.state)
        }

        @Test
        fun `토스 상태가 CANCELED가 아니면 취소할 수 없다`() {
            assertFailsWith<IllegalArgumentException> {
                refundingPayment().cancel("PARTIAL_CANCELED", canceledAt, "고객 요청")
            }
        }

        @Test
        fun `취소 사유가 비어 있으면 취소할 수 없다`() {
            assertFailsWith<IllegalArgumentException> { refundingPayment().cancel("CANCELED", canceledAt, "") }
            assertFailsWith<IllegalArgumentException> { refundingPayment().cancel("CANCELED", canceledAt, "   ") }
        }

        @Test
        fun `취소 사유는 200자까지 허용한다`() {
            val payment = refundingPayment()
            payment.cancel("CANCELED", canceledAt, "가".repeat(200))

            assertEquals(200, payment.cancelReason?.length)
        }

        @Test
        fun `취소 사유가 200자를 넘으면 취소할 수 없다`() {
            assertFailsWith<IllegalArgumentException> {
                refundingPayment().cancel("CANCELED", canceledAt, "가".repeat(201))
            }
        }

        @Test
        fun `취소 사유 규칙은 토스 호출 전에도 같은 함수로 검사할 수 있다`() {
            Payment.validateCancelReason("가".repeat(200))
            assertFailsWith<IllegalArgumentException> { Payment.validateCancelReason("") }
            assertFailsWith<IllegalArgumentException> { Payment.validateCancelReason("   ") }
            assertFailsWith<IllegalArgumentException> { Payment.validateCancelReason("가".repeat(201)) }
        }

        @Test
        fun `검증에 실패하면 아무 값도 바뀌지 않는다`() {
            val payment = refundingPayment()

            assertFailsWith<IllegalArgumentException> {
                payment.cancel("CANCELED", canceledAt, "가".repeat(201))
            }

            assertEquals("DONE", payment.state)
            assertNull(payment.canceledAt)
            assertNull(payment.cancelReason)
        }
    }
}
