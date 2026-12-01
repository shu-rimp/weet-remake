package com.shurimp.weet_remake.payment

import com.shurimp.weet_remake.TestcontainersConfiguration
import com.shurimp.weet_remake.common.NotFoundException
import com.shurimp.weet_remake.common.RefundFailedException
import com.shurimp.weet_remake.domain.Coupon
import com.shurimp.weet_remake.domain.Member
import com.shurimp.weet_remake.domain.MemberCoupon
import com.shurimp.weet_remake.domain.MemberCouponState
import com.shurimp.weet_remake.domain.MemberRole
import com.shurimp.weet_remake.domain.OrdersState
import com.shurimp.weet_remake.domain.PtClass
import com.shurimp.weet_remake.domain.PtClassType
import com.shurimp.weet_remake.domain.Reservation
import com.shurimp.weet_remake.domain.Trainer
import com.shurimp.weet_remake.service.CreateOrderResult
import com.shurimp.weet_remake.service.OrderService
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.net.SocketTimeoutException
import java.sql.Timestamp
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertFailsWith

@Import(TestcontainersConfiguration::class, FakeTossConfig::class)
@SpringBootTest
class RefundIntegrationTest @Autowired constructor(
    private val refundService: RefundService,
    private val recoveryService: PaymentRecoveryService,
    private val scheduler: PaymentRecoveryScheduler,
    private val paymentConfirmService: PaymentConfirmService,
    private val orderService: OrderService,
    private val toss: FakeTossPaymentsClient,
    private val em: EntityManager,
    private val transactionTemplate: TransactionTemplate,
    private val jdbcTemplate: JdbcTemplate,
) {

    private val afterStale get() = Instant.now().plus(PaymentRecoveryService.STALE_AFTER).plusSeconds(30)

    @BeforeEach
    fun resetToss() = toss.reset()

    @AfterEach
    fun cleanUp() {
        jdbcTemplate.execute(
            "TRUNCATE payment, reservation, orders, member_coupon, coupon, pt_class, trainer, member RESTART IDENTITY CASCADE"
        )
    }

    // ---------------------------------------------------------------- fixtures

    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() }!!

    private fun saveMember(): Long = tx {
        Member(email = "${UUID.randomUUID()}@test.com", name = "회원", role = MemberRole.MEMBER, password = "password")
            .also { em.persist(it) }.id!!
    }

    private fun savePtClass(): Long = tx {
        val trainerMember = Member(
            email = "${UUID.randomUUID()}@test.com", name = "트레이너", role = MemberRole.TRAINER, password = "password",
        ).also { em.persist(it) }
        val trainer = Trainer(member = trainerMember).also { em.persist(it) }
        PtClass(
            trainer = trainer, type = PtClassType.COUNT, title = "횟수제 PT",
            count = 10, amount = 100000, capacity = 10,
        ).also { em.persist(it) }.id!!
    }

    private fun saveMemberCoupon(memberId: Long): Long = tx {
        val coupon = Coupon(name = "5000원 할인", discountAmount = 5000).also { em.persist(it) }
        MemberCoupon(member = em.find(Member::class.java, memberId), coupon = coupon).also { em.persist(it) }.id!!
    }

    /** 결제까지 끝나서 예약이 ACTIVE인 주문 */
    private inner class Paid(withCoupon: Boolean = true) {
        val memberId = saveMember()
        val ptClassId = savePtClass()
        val memberCouponId: Long? = if (withCoupon) saveMemberCoupon(memberId) else null
        val order: CreateOrderResult = orderService.createOrder(memberId, ptClassId, memberCouponId)
        val orderNo get() = order.orderNo
        val paymentKey = "pay_${UUID.randomUUID()}"

        init {
            paymentConfirmService.confirm(memberId, paymentKey, orderNo, order.amount)
        }

        fun refund(reason: String = "고객 요청") = refundService.refund(memberId, orderNo, reason)

        /** 토스 취소 응답을 받지 못해 REFUNDING에 멈추게 한다 */
        fun stuckInRefunding(): Paid {
            toss.nextCancel = { _, _ -> TossCancelResult.Unknown(SocketTimeoutException("read timed out")) }
            refund()
            toss.nextCancel = FakeTossPaymentsClient::cancelOk
            return this
        }

        val refundTarget: RecoveryTarget
            get() = recoveryService.findRefundTargets(afterStale, 100).single { it.orderNo == orderNo }

        fun tossSays(status: String) {
            toss.nextLookup = {
                TossLookupResult.Found(FakeTossPaymentsClient.payment(it, status, order.amount, paymentKey = paymentKey))
            }
        }

        fun makeStale() {
            jdbcTemplate.update(
                "update orders set updated_at = ? where order_no = ?",
                Timestamp.from(Instant.now().minus(Duration.ofMinutes(5))), orderNo,
            )
        }
    }

    private fun orderState(orderNo: String): OrdersState = OrdersState.valueOf(
        jdbcTemplate.queryForObject("select state from orders where order_no = ?", String::class.java, orderNo)!!
    )

    private data class PaymentRow(val state: String, val canceledAt: Timestamp?, val cancelReason: String?)

    private fun paymentRow(orderNo: String): PaymentRow = jdbcTemplate.queryForObject(
        "select p.state, p.canceled_at, p.cancel_reason from payment p join orders o on o.id = p.order_id where o.order_no = ?",
        { rs, _ -> PaymentRow(rs.getString(1), rs.getTimestamp(2), rs.getString(3)) },
        orderNo,
    )!!

    private fun reservationState(orderNo: String): String = jdbcTemplate.queryForObject(
        "select r.state from reservation r join orders o on o.id = r.order_id where o.order_no = ?",
        String::class.java, orderNo,
    )!!

    private fun reservedCount(ptClassId: Long): Int = tx { em.find(PtClass::class.java, ptClassId).reservedCount }

    private fun couponState(memberCouponId: Long): MemberCouponState =
        tx { em.find(MemberCoupon::class.java, memberCouponId).state }

    /** 환불이 끝까지 반영됐는지 */
    private fun assertRefunded(p: Paid, reason: String = "고객 요청") {
        assertEquals(OrdersState.REFUNDED, orderState(p.orderNo))
        val payment = paymentRow(p.orderNo)
        assertEquals("CANCELED", payment.state)
        assertNotNull(payment.canceledAt)
        assertEquals(reason, payment.cancelReason)
        assertEquals("CANCELED", reservationState(p.orderNo))
        assertEquals(0, reservedCount(p.ptClassId))
        p.memberCouponId?.let { assertEquals(MemberCouponState.UNUSED, couponState(it)) }
    }

    /** 결제·예약·자리·쿠폰이 결제 완료 그대로인지 (주문 상태는 따로 확인) */
    private fun assertStillPaidSide(p: Paid) {
        val payment = paymentRow(p.orderNo)
        assertEquals("DONE", payment.state)
        assertNull(payment.canceledAt)
        assertEquals("ACTIVE", reservationState(p.orderNo))
        assertEquals(1, reservedCount(p.ptClassId))
        p.memberCouponId?.let { assertEquals(MemberCouponState.USED, couponState(it)) }
    }

    // ---------------------------------------------------------------- tests

    @Nested
    inner class 환불_결과 {

        @Test
        fun `토스가 취소하면 주문 REFUNDED, 결제 CANCELED, 예약 CANCELED, 자리 반환, 쿠폰 복구`() {
            val p = Paid()
            var sentKey: String? = null
            var sentReason: String? = null
            toss.nextCancel = { key, reason -> sentKey = key; sentReason = reason; FakeTossPaymentsClient.cancelOk(key, reason) }

            val result = p.refund("일정이 맞지 않아요")

            assertEquals(RefundResult.REFUNDED, result)
            assertEquals(p.paymentKey, sentKey)
            assertEquals("일정이 맞지 않아요", sentReason)
            assertRefunded(p, "일정이 맞지 않아요")
        }

        @Test
        fun `토스가 거절하면 예외와 함께 PAID로 되돌리고 아무것도 풀지 않는다`() {
            val p = Paid()
            toss.nextCancel = { _, _ -> TossCancelResult.Failure("NOT_CANCELABLE_PAYMENT", "취소 할 수 없는 결제 입니다.") }

            val e = assertFailsWith<RefundFailedException> { p.refund() }

            assertEquals("NOT_CANCELABLE_PAYMENT", e.code)
            assertEquals(OrdersState.PAID, orderState(p.orderNo))
            assertStillPaidSide(p)
        }

        @Test
        fun `거절된 뒤에는 다시 환불을 요청할 수 있다`() {
            val p = Paid()
            toss.nextCancel = { _, _ -> TossCancelResult.Failure("PROVIDER_ERROR", "일시적인 오류가 발생했습니다.") }
            assertFailsWith<RefundFailedException> { p.refund() }
            toss.nextCancel = FakeTossPaymentsClient::cancelOk

            assertEquals(RefundResult.REFUNDED, p.refund())
            assertRefunded(p)
        }

        @Test
        fun `결과를 모르면 REFUNDING으로 두고 아무것도 풀지 않는다`() {
            val p = Paid()
            toss.nextCancel = { _, _ -> TossCancelResult.Unknown(SocketTimeoutException("read timed out")) }

            assertEquals(RefundResult.REFUNDING, p.refund())

            assertEquals(OrdersState.REFUNDING, orderState(p.orderNo))
            assertStillPaidSide(p)
        }

        @Test
        fun `토스는 취소했지만 저장에 실패하면 500 대신 REFUNDING을 돌려준다`() {
            val p = Paid()
            // 취소 내역(cancels)이 없는 응답 → completeRefund의 checkNotNull에서 실패
            toss.nextCancel = { key, _ ->
                TossCancelResult.Success(
                    FakeTossPaymentsClient.payment(p.orderNo, "CANCELED", p.order.amount, paymentKey = key).copy(cancels = null)
                )
            }

            assertEquals(RefundResult.REFUNDING, p.refund())

            assertEquals(OrdersState.REFUNDING, orderState(p.orderNo))
            assertStillPaidSide(p)
        }
    }

    @Nested
    inner class 토스_호출_전_거부 {

        @Test
        fun `남의 주문이면 없는 주문으로 거부한다`() {
            val p = Paid()

            assertFailsWith<NotFoundException> { refundService.refund(saveMember(), p.orderNo, "고객 요청") }

            assertEquals(0, toss.cancels.get())
            assertEquals(OrdersState.PAID, orderState(p.orderNo))
        }

        @Test
        fun `없는 주문번호면 거부한다`() {
            assertFailsWith<NotFoundException> { refundService.refund(saveMember(), "no-such-order", "고객 요청") }
            assertEquals(0, toss.cancels.get())
        }

        @Test
        fun `결제하지 않은 주문은 예약이 없으므로 거부한다`() {
            val memberId = saveMember()
            val order = orderService.createOrder(memberId, savePtClass(), null)

            assertFailsWith<NotFoundException> { refundService.refund(memberId, order.orderNo, "고객 요청") }

            assertEquals(0, toss.cancels.get())
            assertEquals(OrdersState.PENDING, orderState(order.orderNo))
        }

        @Test
        fun `한 번이라도 수업을 들은 예약은 거부한다`() {
            val p = Paid()
            tx {
                em.createQuery("select r from Reservation r where r.order.orderNo = :no", Reservation::class.java)
                    .setParameter("no", p.orderNo).singleResult.useCount()
            }

            assertFailsWith<IllegalStateException> { p.refund() }

            assertEquals(0, toss.cancels.get())
            assertEquals(OrdersState.PAID, orderState(p.orderNo))
        }

        @Test
        fun `이미 환불된 주문은 거부한다`() {
            val p = Paid()
            p.refund()

            assertFailsWith<IllegalStateException> { p.refund() }

            assertEquals(1, toss.cancels.get())
        }

        @Test
        fun `취소 사유가 비었거나 200자를 넘으면 토스를 부르지 않고 거부한다`() {
            val p = Paid()

            assertFailsWith<IllegalArgumentException> { p.refund("   ") }
            assertFailsWith<IllegalArgumentException> { p.refund("가".repeat(201)) }

            assertEquals(0, toss.cancels.get())
            assertEquals(OrdersState.PAID, orderState(p.orderNo))
        }
    }

    @Nested
    inner class 중복_요청 {

        @Test
        fun `토스가 취소하는 동안 들어온 두 번째 요청은 거부되고 토스는 한 번만 불린다`() {
            val p = Paid(withCoupon = false)
            val tossEntered = CountDownLatch(1)
            val releaseToss = CountDownLatch(1)
            toss.nextCancel = { key, reason ->
                tossEntered.countDown()
                releaseToss.await(10, TimeUnit.SECONDS)
                FakeTossPaymentsClient.cancelOk(key, reason)
            }

            val first = CompletableFuture.supplyAsync { p.refund() }
            try {
                assertTrue(tossEntered.await(5, TimeUnit.SECONDS))

                // 1단계가 커밋되어 REFUNDING이므로 바로 거부된다 (락에 막혀 기다리지 않음)
                assertFailsWith<IllegalStateException> { p.refund() }
            } finally {
                releaseToss.countDown()
            }

            assertEquals(RefundResult.REFUNDED, first.get(10, TimeUnit.SECONDS))
            assertEquals(1, toss.cancels.get())
            assertRefunded(p)
        }
    }

    @Nested
    inner class 복구 {

        @Test
        fun `2분이 지난 REFUNDING 주문만 대상이 되고, 승인 대상과 섞이지 않는다`() {
            val refunding = Paid().stuckInRefunding()
            Paid() // PAID

            val targets = recoveryService.findRefundTargets(afterStale, 100)

            assertEquals(listOf(refunding.orderNo), targets.map { it.orderNo })
            assertTrue(recoveryService.findRefundTargets(Instant.now(), 100).isEmpty())
            assertTrue(recoveryService.findTargets(afterStale, 100).none { it.orderNo == refunding.orderNo })
        }

        @Test
        fun `토스가 CANCELED면 환불을 마무리한다`() {
            val p = Paid().stuckInRefunding()
            p.tossSays("CANCELED")

            assertEquals(RecoveryResult.REFUNDED, recoveryService.recoverRefund(p.refundTarget))
            assertRefunded(p)
        }

        @Test
        fun `토스가 DONE이면 취소가 일어나지 않았으므로 PAID로 되돌린다`() {
            val p = Paid().stuckInRefunding()
            p.tossSays("DONE")

            assertEquals(RecoveryResult.REVERTED, recoveryService.recoverRefund(p.refundTarget))
            assertEquals(OrdersState.PAID, orderState(p.orderNo))
            assertStillPaidSide(p)
        }

        @Test
        fun `PARTIAL_CANCELED처럼 예상하지 못한 상태면 건드리지 않는다`() {
            val p = Paid().stuckInRefunding()
            p.tossSays("PARTIAL_CANCELED")

            assertEquals(RecoveryResult.SKIPPED, recoveryService.recoverRefund(p.refundTarget))
            assertEquals(OrdersState.REFUNDING, orderState(p.orderNo))
            assertStillPaidSide(p)
        }

        @Test
        fun `조회가 실패하거나 결제가 없다고 하면 건드리지 않는다`() {
            val p = Paid().stuckInRefunding()

            toss.nextLookup = { TossLookupResult.Unknown(SocketTimeoutException("read timed out")) }
            assertEquals(RecoveryResult.SKIPPED, recoveryService.recoverRefund(p.refundTarget))

            toss.nextLookup = { TossLookupResult.NotFound }
            assertEquals(RecoveryResult.SKIPPED, recoveryService.recoverRefund(p.refundTarget))

            assertEquals(OrdersState.REFUNDING, orderState(p.orderNo))
            assertStillPaidSide(p)
        }

        @Test
        fun `원래 요청이 먼저 마무리했다면 복구는 다시 처리하지 않는다`() {
            val p = Paid().stuckInRefunding()
            val target = p.refundTarget
            p.tossSays("CANCELED")
            recoveryService.recoverRefund(target)

            // 같은 대상을 한 번 더 (늦게 도착한 처리)
            recoveryService.recoverRefund(target)

            assertRefunded(p)
            assertEquals(0, reservedCount(p.ptClassId))
        }

        @Test
        fun `스케줄러가 오래된 환불 중 주문을 마무리한다`() {
            val p = Paid().stuckInRefunding().apply { makeStale() }
            p.tossSays("CANCELED")

            scheduler.recoverPayments()

            assertRefunded(p)
        }
    }
}
