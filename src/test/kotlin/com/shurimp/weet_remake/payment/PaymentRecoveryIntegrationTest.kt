package com.shurimp.weet_remake.payment

import com.shurimp.weet_remake.TestcontainersConfiguration
import com.shurimp.weet_remake.domain.Coupon
import com.shurimp.weet_remake.domain.Member
import com.shurimp.weet_remake.domain.MemberCoupon
import com.shurimp.weet_remake.domain.MemberCouponState
import com.shurimp.weet_remake.domain.MemberRole
import com.shurimp.weet_remake.domain.OrdersState
import com.shurimp.weet_remake.domain.PtClass
import com.shurimp.weet_remake.domain.PtClassType
import com.shurimp.weet_remake.domain.Trainer
import com.shurimp.weet_remake.service.CreateOrderResult
import com.shurimp.weet_remake.service.OrderService
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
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
import tools.jackson.databind.json.JsonMapper
import java.net.SocketTimeoutException
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.assertFailsWith

@Import(TestcontainersConfiguration::class, FakeTossConfig::class)
@SpringBootTest
class PaymentRecoveryIntegrationTest @Autowired constructor(
    private val recoveryService: PaymentRecoveryService,
    private val scheduler: PaymentRecoveryScheduler,
    private val paymentConfirmService: PaymentConfirmService,
    private val paymentTxService: PaymentTxService,
    private val orderService: OrderService,
    private val toss: FakeTossPaymentsClient,
    private val jsonMapper: JsonMapper,
    private val em: EntityManager,
    private val transactionTemplate: TransactionTemplate,
    private val jdbcTemplate: JdbcTemplate,
) {

    /** 승인 시도는 실제 현재 시각에 일어나므로, 복구 판단 시각은 그 기준으로 앞뒤를 잡는다 */
    private val afterStale get() = Instant.now().plus(PaymentRecoveryService.STALE_AFTER).plusSeconds(30)
    private val beforeStale get() = Instant.now().plus(PaymentRecoveryService.STALE_AFTER).minusSeconds(30)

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

    /** 승인 요청에서 토스 응답을 받지 못해 CONFIRMING에 멈춘 주문 */
    private inner class Stuck(withCoupon: Boolean = true) {
        val memberId = saveMember()
        val ptClassId = savePtClass()
        val memberCouponId: Long? = if (withCoupon) saveMemberCoupon(memberId) else null
        val order: CreateOrderResult = orderService.createOrder(memberId, ptClassId, memberCouponId)
        val orderNo get() = order.orderNo

        init {
            toss.next = { _, _, _ -> TossConfirmResult.Unknown(SocketTimeoutException("read timed out")) }
            paymentConfirmService.confirm(memberId, "pay_$orderNo", orderNo, order.amount)
            toss.next = FakeTossPaymentsClient::approve
        }

        val target: RecoveryTarget get() = recoveryService.findTargets(afterStale, 100).single { it.orderNo == orderNo }

        /** 토스 조회 API가 이 주문에 대해 status를 돌려주도록 한다 */
        fun tossSays(status: String, amount: Int = order.amount, failure: TossErrorResponse? = null) {
            toss.nextLookup = { TossLookupResult.Found(FakeTossPaymentsClient.payment(it, status, amount, failure)) }
        }

        /** 스케줄러는 실제 현재 시각을 쓰므로, 승인 시작 시각을 과거로 옮긴다 */
        fun makeStale(ago: Duration = Duration.ofMinutes(5)) {
            jdbcTemplate.update("update orders set updated_at = ? where order_no = ?",
                java.sql.Timestamp.from(Instant.now().minus(ago)), orderNo)
        }
    }

    private fun orderState(orderNo: String): OrdersState = OrdersState.valueOf(
        jdbcTemplate.queryForObject("select state from orders where order_no = ?", String::class.java, orderNo)!!
    )

    private fun failReason(orderNo: String): String? =
        jdbcTemplate.queryForObject("select fail_reason from orders where order_no = ?", String::class.java, orderNo)

    private fun paymentKeys(orderNo: String): List<String?> = jdbcTemplate.queryForList(
        "select p.payment_key from payment p join orders o on o.id = p.order_id where o.order_no = ?",
        String::class.java, orderNo,
    )

    private fun reservationState(orderNo: String): String? = jdbcTemplate.queryForList(
        "select r.state from reservation r join orders o on o.id = r.order_id where o.order_no = ?",
        String::class.java, orderNo,
    ).singleOrNull()

    private fun reservedCount(ptClassId: Long): Int = tx { em.find(PtClass::class.java, ptClassId).reservedCount }

    private fun couponState(memberCouponId: Long): MemberCouponState =
        tx { em.find(MemberCoupon::class.java, memberCouponId).state }

    private fun assertUntouched(s: Stuck) {
        assertEquals(OrdersState.CONFIRMING, orderState(s.orderNo))
        assertEquals(MemberCouponState.RESERVED, couponState(s.memberCouponId!!))
        assertEquals(1, reservedCount(s.ptClassId))
        assertTrue(paymentKeys(s.orderNo).isEmpty())
        assertNull(reservationState(s.orderNo))
    }

    private fun assertFailedAndReleased(s: Stuck, reason: String) {
        assertEquals(OrdersState.FAILED, orderState(s.orderNo))
        assertEquals(reason, failReason(s.orderNo))
        assertEquals(MemberCouponState.UNUSED, couponState(s.memberCouponId!!))
        assertEquals(0, reservedCount(s.ptClassId))
        assertTrue(paymentKeys(s.orderNo).isEmpty())
    }

    // ---------------------------------------------------------------- tests

    @Nested
    inner class 대상_조회 {

        @Test
        fun `승인을 시작한 지 2분이 지난 CONFIRMING 주문은 주문번호, 클래스, 쿠폰 id와 함께 대상이 된다`() {
            val s = Stuck()

            val target = recoveryService.findTargets(afterStale, 100).single()

            val orderId = jdbcTemplate.queryForObject(
                "select id from orders where order_no = ?", Long::class.java, s.orderNo,
            )!!
            assertEquals(RecoveryTarget(orderId, s.orderNo, s.ptClassId, s.memberCouponId), target)
        }

        @Test
        fun `2분이 지나지 않은 주문은 아직 토스 응답을 기다리는 중일 수 있으므로 대상이 아니다`() {
            Stuck()

            assertTrue(recoveryService.findTargets(beforeStale, 100).isEmpty())
        }

        @Test
        fun `결제 대기, 결제 완료, 실패한 주문은 대상이 아니다`() {
            val memberId = saveMember()
            orderService.createOrder(memberId, savePtClass(), null) // PENDING

            val paid = orderService.createOrder(saveMember(), savePtClass(), null)
            paymentConfirmService.confirm(
                jdbcTemplate.queryForObject("select member_id from orders where order_no = ?", Long::class.java, paid.orderNo)!!,
                "pay_x", paid.orderNo, paid.amount,
            )

            val failed = Stuck(withCoupon = false)
            failed.tossSays("ABORTED")
            recoveryService.recover(failed.target)

            assertTrue(recoveryService.findTargets(afterStale, 100).isEmpty())
        }

        @Test
        fun `쿠폰 없는 주문도 대상이 된다`() {
            val s = Stuck(withCoupon = false)

            assertNull(s.target.memberCouponId)
        }
    }

    @Nested
    inner class 토스_상태별_처리 {

        @Test
        fun `DONE이면 성공 처리한다 - 주문 PAID, 쿠폰 USED, 토스 결제키로 결제와 예약 저장`() {
            val s = Stuck()
            s.tossSays("DONE")

            val result = recoveryService.recover(s.target)

            assertEquals(RecoveryResult.PAID, result)
            assertEquals(OrdersState.PAID, orderState(s.orderNo))
            assertEquals(MemberCouponState.USED, couponState(s.memberCouponId!!))
            assertEquals(listOf("pay_${s.orderNo}"), paymentKeys(s.orderNo))
            assertEquals("ACTIVE", reservationState(s.orderNo))
            assertEquals(1, reservedCount(s.ptClassId))
        }

        @Test
        fun `ABORTED면 토스의 실패 사유로 실패 처리하고 쿠폰과 자리를 푼다`() {
            val s = Stuck()
            s.tossSays("ABORTED", failure = TossErrorResponse("REJECT_CARD_COMPANY", "카드사에서 거절했습니다"))

            assertEquals(RecoveryResult.FAILED, recoveryService.recover(s.target))
            assertFailedAndReleased(s, "카드사에서 거절했습니다")
        }

        @Test
        fun `EXPIRED이고 실패 사유가 없으면 토스 상태를 사유로 남긴다`() {
            val s = Stuck()
            s.tossSays("EXPIRED")

            assertEquals(RecoveryResult.FAILED, recoveryService.recover(s.target))
            assertFailedAndReleased(s, "toss status: EXPIRED")
        }

        @Test
        fun `CANCELED면 이미 돈이 돌아갔으므로 실패 처리한다`() {
            val s = Stuck()
            s.tossSays("CANCELED")

            assertEquals(RecoveryResult.FAILED, recoveryService.recover(s.target))
            assertFailedAndReleased(s, "toss status: CANCELED")
        }

        @Test
        fun `토스에 결제가 없으면 실패 처리한다`() {
            val s = Stuck()
            toss.nextLookup = { TossLookupResult.NotFound }

            assertEquals(RecoveryResult.FAILED, recoveryService.recover(s.target))
            assertFailedAndReleased(s, "payment not found")
        }

        @Test
        fun `IN_PROGRESS면 늦게 승인될 수 있으므로 건드리지 않는다`() {
            val s = Stuck()
            s.tossSays("IN_PROGRESS")

            assertEquals(RecoveryResult.SKIPPED, recoveryService.recover(s.target))
            assertUntouched(s)
        }

        @Test
        fun `PARTIAL_CANCELED처럼 예상하지 못한 상태도 건드리지 않는다`() {
            val s = Stuck()
            s.tossSays("PARTIAL_CANCELED")

            assertEquals(RecoveryResult.SKIPPED, recoveryService.recover(s.target))
            assertUntouched(s)
        }

        @Test
        fun `토스 조회가 실패하면 건드리지 않는다`() {
            val s = Stuck()
            toss.nextLookup = { TossLookupResult.Unknown(SocketTimeoutException("read timed out")) }

            assertEquals(RecoveryResult.SKIPPED, recoveryService.recover(s.target))
            assertUntouched(s)
        }

        @Test
        fun `DONE인데 금액이 다르면 예외를 던지고 사람이 확인할 수 있게 CONFIRMING으로 둔다`() {
            val s = Stuck()
            s.tossSays("DONE", amount = s.order.amount + 1)

            assertFailsWith<IllegalArgumentException> { recoveryService.recover(s.target) }
            assertUntouched(s)
        }

        @Test
        fun `토스가 다른 주문번호의 결제를 돌려주면 예외를 던지고 건드리지 않는다`() {
            val s = Stuck()
            toss.nextLookup = {
                TossLookupResult.Found(FakeTossPaymentsClient.payment("other-order", "DONE", s.order.amount))
            }

            assertFailsWith<IllegalStateException> { recoveryService.recover(s.target) }
            assertUntouched(s)
        }
    }

    @Nested
    inner class 경쟁 {

        @Test
        fun `대상 조회 후 원래 승인 요청이 먼저 끝났다면 복구는 결제를 다시 저장하지 않는다`() {
            val s = Stuck()
            val target = s.target

            // 원래 요청의 3단계가 늦게 끝남
            paymentTxService.completeSuccess(
                target.toConfirmTarget(),
                FakeTossPaymentsClient.approve("pay_original", s.orderNo, s.order.amount),
            )
            s.tossSays("DONE")

            recoveryService.recover(target)

            assertEquals(OrdersState.PAID, orderState(s.orderNo))
            assertEquals(listOf("pay_original"), paymentKeys(s.orderNo))
        }

        @Test
        fun `복구가 실패 처리한 뒤 늦게 도착한 처리는 무시된다`() {
            val s = Stuck()
            val target = s.target
            s.tossSays("EXPIRED")
            recoveryService.recover(target)

            paymentTxService.completeFailure(target.toConfirmTarget(), "late failure")

            assertEquals("toss status: EXPIRED", failReason(s.orderNo))
            assertEquals(0, reservedCount(s.ptClassId))
            assertEquals(MemberCouponState.UNUSED, couponState(s.memberCouponId!!))
        }
    }

    @Nested
    inner class 스케줄러 {

        @Test
        fun `오래된 CONFIRMING 주문만 복구하고, 한 주문이 실패해도 나머지는 계속 처리한다`() {
            val broken = Stuck().apply { makeStale(Duration.ofMinutes(10)) }  // 가장 먼저 처리됨
            val done = Stuck().apply { makeStale() }
            val aborted = Stuck().apply { makeStale() }
            val inProgress = Stuck().apply { makeStale() }
            val fresh = Stuck()

            val answers = mapOf(
                broken.orderNo to FakeTossPaymentsClient.payment(broken.orderNo, "DONE", broken.order.amount + 1),
                done.orderNo to FakeTossPaymentsClient.payment(done.orderNo, "DONE", done.order.amount),
                aborted.orderNo to FakeTossPaymentsClient.payment(aborted.orderNo, "ABORTED", aborted.order.amount),
                inProgress.orderNo to FakeTossPaymentsClient.payment(inProgress.orderNo, "IN_PROGRESS", inProgress.order.amount),
            )
            toss.nextLookup = { TossLookupResult.Found(answers.getValue(it)) }

            scheduler.recoverPayments()

            assertEquals(4, toss.lookups.get())
            assertUntouched(broken)
            assertEquals(OrdersState.PAID, orderState(done.orderNo))
            assertEquals(OrdersState.FAILED, orderState(aborted.orderNo))
            assertUntouched(inProgress)
            assertUntouched(fresh)
        }
    }

    @Nested
    inner class 조회_응답_파싱 {

        @Test
        fun `실패한 결제 조회 응답은 approvedAt이 null이고 failure가 담긴다`() {
            val json = """
                {
                  "mId": "tosspayments", "version": "2022-11-16", "type": "NORMAL",
                  "paymentKey": "pay_1", "orderId": "order-0001", "status": "ABORTED",
                  "method": "카드", "totalAmount": 100000, "balanceAmount": 100000,
                  "requestedAt": "2026-12-01T10:00:00+09:00", "approvedAt": null,
                  "cancels": null, "card": null,
                  "failure": { "code": "REJECT_CARD_COMPANY", "message": "카드사에서 거절했습니다" }
                }
            """.trimIndent()

            val res = jsonMapper.readValue(json, TossPaymentResponse::class.java)

            assertEquals("ABORTED", res.status)
            assertNull(res.approvedAt)
            assertEquals(TossErrorResponse("REJECT_CARD_COMPANY", "카드사에서 거절했습니다"), res.failure)
            assertFailsWith<IllegalStateException> { res.toSuccess() }
        }

        @Test
        fun `승인된 결제 응답은 승인 시각을 Instant로 바꿔 성공 결과를 만든다`() {
            val json = """
                {
                  "paymentKey": "pay_1", "orderId": "order-0001", "status": "DONE",
                  "method": "카드", "totalAmount": 100000,
                  "approvedAt": "2026-12-01T10:00:00+09:00", "failure": null
                }
            """.trimIndent()

            val success = jsonMapper.readValue(json, TossPaymentResponse::class.java).toSuccess()

            assertEquals(Instant.parse("2026-12-01T01:00:00Z"), success.approvedAt)
            assertEquals(100000, success.totalAmount)
            assertEquals("DONE", success.status)
        }
    }
}
