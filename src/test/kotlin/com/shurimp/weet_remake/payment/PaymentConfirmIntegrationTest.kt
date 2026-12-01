package com.shurimp.weet_remake.payment

import com.shurimp.weet_remake.TestcontainersConfiguration
import com.shurimp.weet_remake.common.AmountMismatchException
import com.shurimp.weet_remake.common.NotFoundException
import com.shurimp.weet_remake.common.PaymentFailedException
import com.shurimp.weet_remake.domain.Coupon
import com.shurimp.weet_remake.domain.Member
import com.shurimp.weet_remake.domain.MemberCoupon
import com.shurimp.weet_remake.domain.MemberCouponState
import com.shurimp.weet_remake.domain.MemberRole
import com.shurimp.weet_remake.domain.Orders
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
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertFailsWith

@Import(TestcontainersConfiguration::class, FakeTossConfig::class)
@SpringBootTest
class PaymentConfirmIntegrationTest @Autowired constructor(
    private val paymentConfirmService: PaymentConfirmService,
    private val orderService: OrderService,
    private val toss: FakeTossPaymentsClient,
    private val em: EntityManager,
    private val transactionTemplate: TransactionTemplate,
    private val jdbcTemplate: JdbcTemplate,
) {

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

    private fun savePtClass(capacity: Int = 10): Long = tx {
        val trainerMember = Member(
            email = "${UUID.randomUUID()}@test.com", name = "트레이너", role = MemberRole.TRAINER, password = "password",
        ).also { em.persist(it) }
        val trainer = Trainer(member = trainerMember).also { em.persist(it) }
        PtClass(
            trainer = trainer, type = PtClassType.COUNT, title = "횟수제 PT",
            count = 10, amount = 100000, capacity = capacity,
        ).also { em.persist(it) }.id!!
    }

    private fun saveMemberCoupon(memberId: Long): Long = tx {
        val coupon = Coupon(name = "5000원 할인", discountAmount = 5000).also { em.persist(it) }
        MemberCoupon(member = em.find(Member::class.java, memberId), coupon = coupon).also { em.persist(it) }.id!!
    }

    /** 회원, 클래스, 쿠폰을 만들고 결제 대기 주문까지 만든다 */
    private inner class Ordered(withCoupon: Boolean = true) {
        val memberId = saveMember()
        val ptClassId = savePtClass()
        val memberCouponId: Long? = if (withCoupon) saveMemberCoupon(memberId) else null
        val order: CreateOrderResult = orderService.createOrder(memberId, ptClassId, memberCouponId)

        fun confirm(amount: Int = order.amount) =
            paymentConfirmService.confirm(memberId, "pay_${UUID.randomUUID()}", order.orderNo, amount)
    }

    private fun orderState(orderNo: String): OrdersState = OrdersState.valueOf(
        jdbcTemplate.queryForObject("select state from orders where order_no = ?", String::class.java, orderNo)!!
    )

    private fun failReason(orderNo: String): String? =
        jdbcTemplate.queryForObject("select fail_reason from orders where order_no = ?", String::class.java, orderNo)

    private fun paymentCount(orderNo: String): Long = jdbcTemplate.queryForObject(
        "select count(*) from payment p join orders o on o.id = p.order_id where o.order_no = ?",
        Long::class.java, orderNo,
    )!!

    private fun reservationState(orderNo: String): String? = jdbcTemplate.queryForList(
        "select r.state from reservation r join orders o on o.id = r.order_id where o.order_no = ?",
        String::class.java, orderNo,
    ).singleOrNull()

    private fun reservedCount(ptClassId: Long): Int = tx { em.find(PtClass::class.java, ptClassId).reservedCount }

    private fun couponState(memberCouponId: Long): MemberCouponState =
        tx { em.find(MemberCoupon::class.java, memberCouponId).state }

    // ---------------------------------------------------------------- tests

    @Nested
    inner class 승인_결과 {

        @Test
        fun `승인되면 주문 PAID, 쿠폰 USED, 결제와 예약이 저장된다`() {
            val o = Ordered()

            val result = o.confirm()

            assertEquals(ConfirmPaymentResult.PAID, result)
            assertEquals(OrdersState.PAID, orderState(o.order.orderNo))
            assertEquals(MemberCouponState.USED, couponState(o.memberCouponId!!))
            assertEquals(1, paymentCount(o.order.orderNo))
            assertEquals("ACTIVE", reservationState(o.order.orderNo))
            assertEquals(1, reservedCount(o.ptClassId))
        }

        @Test
        fun `거절되면 예외와 함께 주문 FAILED, 쿠폰과 자리가 풀린다`() {
            val o = Ordered()
            toss.next = { _, _, _ -> TossConfirmResult.Failure("REJECT_CARD_COMPANY", "카드사에서 거절했습니다") }

            val e = assertFailsWith<PaymentFailedException> { o.confirm() }

            assertEquals("REJECT_CARD_COMPANY", e.code)
            assertEquals(OrdersState.FAILED, orderState(o.order.orderNo))
            assertEquals("카드사에서 거절했습니다", failReason(o.order.orderNo))
            assertEquals(MemberCouponState.UNUSED, couponState(o.memberCouponId!!))
            assertEquals(0, reservedCount(o.ptClassId))
            assertEquals(0, paymentCount(o.order.orderNo))
        }

        @Test
        fun `결과를 모르면 CONFIRMING으로 두고 아무것도 풀지 않는다`() {
            val o = Ordered()
            toss.next = { _, _, _ -> TossConfirmResult.Unknown(java.net.SocketTimeoutException("read timed out")) }

            val result = o.confirm()

            assertEquals(ConfirmPaymentResult.CONFIRMING, result)
            assertEquals(OrdersState.CONFIRMING, orderState(o.order.orderNo))
            assertEquals(MemberCouponState.RESERVED, couponState(o.memberCouponId!!))
            assertEquals(1, reservedCount(o.ptClassId))
            assertEquals(0, paymentCount(o.order.orderNo))
        }

        @Test
        fun `승인됐지만 저장에 실패하면 500 대신 CONFIRMING을 돌려준다`() {
            val o = Ordered()
            // 토스가 다른 금액으로 승인했다고 응답 → Payment 생성자 검증에서 실패
            toss.next = { key, no, amount -> FakeTossPaymentsClient.approve(key, no, amount + 1) }

            val result = o.confirm()

            assertEquals(ConfirmPaymentResult.CONFIRMING, result)
            assertEquals(OrdersState.CONFIRMING, orderState(o.order.orderNo))
            assertEquals(MemberCouponState.RESERVED, couponState(o.memberCouponId!!))
            assertEquals(0, paymentCount(o.order.orderNo))
            assertNull(reservationState(o.order.orderNo))
        }
    }

    @Nested
    inner class 토스_호출_전_거부 {

        @Test
        fun `금액이 다르면 토스를 부르지 않고 거부한다`() {
            val o = Ordered()

            assertFailsWith<AmountMismatchException> { o.confirm(amount = 1000) }

            assertEquals(0, toss.calls.get())
            assertEquals(OrdersState.PENDING, orderState(o.order.orderNo))
        }

        @Test
        fun `남의 주문이면 없는 주문으로 거부한다`() {
            val o = Ordered()
            val otherMemberId = saveMember()

            assertFailsWith<NotFoundException> {
                paymentConfirmService.confirm(otherMemberId, "pay_x", o.order.orderNo, o.order.amount)
            }

            assertEquals(0, toss.calls.get())
            assertEquals(OrdersState.PENDING, orderState(o.order.orderNo))
        }

        @Test
        fun `없는 주문번호면 거부한다`() {
            assertFailsWith<NotFoundException> {
                paymentConfirmService.confirm(saveMember(), "pay_x", "no-such-order", 100000)
            }
            assertEquals(0, toss.calls.get())
        }

        @Test
        fun `기한이 지난 주문은 스케줄러가 처리하기 전이라도 거부한다`() {
            val memberId = saveMember()
            val ptClassId = savePtClass()
            val orderNo = tx {
                Orders(
                    orderNo = UUID.randomUUID().toString(),
                    member = em.find(Member::class.java, memberId),
                    ptClass = em.find(PtClass::class.java, ptClassId),
                    orderedAt = Instant.now().minus(Duration.ofMinutes(20)),
                ).also { em.persist(it) }.orderNo
            }

            assertFailsWith<IllegalStateException> {
                paymentConfirmService.confirm(memberId, "pay_x", orderNo, 100000)
            }
            assertEquals(0, toss.calls.get())
            assertEquals(OrdersState.PENDING, orderState(orderNo))
        }

        @Test
        fun `이미 결제된 주문을 다시 승인하면 토스를 다시 부르지 않는다`() {
            val o = Ordered()
            o.confirm()

            assertFailsWith<IllegalStateException> { o.confirm() }

            assertEquals(1, toss.calls.get())
            assertEquals(1, paymentCount(o.order.orderNo))
        }
    }

    @Nested
    inner class 락 {

        @Test
        fun `토스 응답을 기다리는 동안 CONFIRMING은 커밋되어 있고 주문 행은 잠겨 있지 않다`() {
            val o = Ordered(withCoupon = false)
            val tossEntered = CountDownLatch(1)
            val releaseToss = CountDownLatch(1)
            toss.next = { key, no, amount ->
                tossEntered.countDown()
                releaseToss.await(10, TimeUnit.SECONDS)
                FakeTossPaymentsClient.approve(key, no, amount)
            }

            val confirming = CompletableFuture.supplyAsync { o.confirm() }
            try {
                tossEntered.await(5, TimeUnit.SECONDS)

                // 1단계가 토스 호출 전에 커밋됐다면 다른 커넥션에서도 CONFIRMING으로 보인다
                assertEquals(OrdersState.CONFIRMING, orderState(o.order.orderNo))

                // 주문 행 락이 풀려 있어야 한다 (잠겨 있으면 NOWAIT가 즉시 예외를 던짐)
                jdbcTemplate.queryForList(
                    "select id from orders where order_no = ? for update nowait", o.order.orderNo,
                )
            } finally {
                releaseToss.countDown()
            }

            assertEquals(ConfirmPaymentResult.PAID, confirming.get(10, TimeUnit.SECONDS))
            assertEquals(OrdersState.PAID, orderState(o.order.orderNo))
        }
    }

    @Nested
    inner class 결제창_취소 {

        private fun Ordered.cancel() = orderService.cancelPending(memberId, order.orderNo)

        @Test
        fun `결제 대기 주문을 취소하면 FAILED가 되고 자리와 쿠폰이 바로 풀린다`() {
            val o = Ordered()

            o.cancel()

            assertEquals(OrdersState.FAILED, orderState(o.order.orderNo))
            assertEquals("USER_CANCEL", failReason(o.order.orderNo))
            assertEquals(0, reservedCount(o.ptClassId))
            assertEquals(MemberCouponState.UNUSED, couponState(o.memberCouponId!!))
        }

        @Test
        fun `취소하면 15분을 기다리지 않고 같은 쿠폰으로 다시 주문할 수 있다`() {
            val o = Ordered()
            o.cancel()

            val again = orderService.createOrder(o.memberId, o.ptClassId, o.memberCouponId)

            assertEquals(95000, again.amount)
            assertEquals(1, reservedCount(o.ptClassId))
            assertEquals(MemberCouponState.RESERVED, couponState(o.memberCouponId!!))
        }

        @Test
        fun `남의 주문이나 없는 주문이면 NotFound이고 주문은 그대로다`() {
            val o = Ordered()

            assertFailsWith<NotFoundException> { orderService.cancelPending(saveMember(), o.order.orderNo) }
            assertFailsWith<NotFoundException> { orderService.cancelPending(o.memberId, "no-such-order") }

            assertEquals(OrdersState.PENDING, orderState(o.order.orderNo))
            assertEquals(1, reservedCount(o.ptClassId))
        }

        @Test
        fun `여러 번 취소해도 자리는 한 번만 풀린다`() {
            val o = Ordered()
            orderService.createOrder(saveMember(), o.ptClassId, null) // 다른 회원이 잡은 자리 1개

            o.cancel()
            o.cancel()

            assertEquals(1, reservedCount(o.ptClassId))
        }

        @Test
        fun `토스 승인을 기다리는 중에 취소가 오면 무시하고 결제가 끝난다`() {
            val o = Ordered()
            val tossEntered = CountDownLatch(1)
            val releaseToss = CountDownLatch(1)
            toss.next = { key, no, amount ->
                tossEntered.countDown()
                releaseToss.await(10, TimeUnit.SECONDS)
                FakeTossPaymentsClient.approve(key, no, amount)
            }

            val confirming = CompletableFuture.supplyAsync { o.confirm() }
            try {
                tossEntered.await(5, TimeUnit.SECONDS)

                o.cancel() // CONFIRMING이므로 아무것도 바꾸지 않아야 한다

                assertEquals(OrdersState.CONFIRMING, orderState(o.order.orderNo))
                assertEquals(1, reservedCount(o.ptClassId))
                assertEquals(MemberCouponState.RESERVED, couponState(o.memberCouponId!!))
            } finally {
                releaseToss.countDown()
            }

            assertEquals(ConfirmPaymentResult.PAID, confirming.get(10, TimeUnit.SECONDS))
            assertEquals(MemberCouponState.USED, couponState(o.memberCouponId!!))
        }

        @Test
        fun `취소된 주문에 승인 요청이 와도 토스를 부르지 않는다`() {
            val o = Ordered()
            o.cancel()

            assertFailsWith<IllegalStateException> { o.confirm() }

            assertEquals(0, toss.calls.get())
            assertEquals(OrdersState.FAILED, orderState(o.order.orderNo))
        }

        @Test
        fun `취소와 승인이 동시에 와도 결제 완료나 취소 중 하나로만 끝난다`() {
            repeat(10) {
                val o = Ordered()
                val callsBefore = toss.calls.get()
                val start = CountDownLatch(1)

                val canceling = CompletableFuture.runAsync { start.await(); o.cancel() }
                val confirming = CompletableFuture.supplyAsync { start.await(); runCatching { o.confirm() } }
                start.countDown()
                canceling.get(10, TimeUnit.SECONDS)
                val confirmed = confirming.get(10, TimeUnit.SECONDS)

                when (orderState(o.order.orderNo)) {
                    OrdersState.PAID -> {
                        assertEquals(ConfirmPaymentResult.PAID, confirmed.getOrNull())
                        assertEquals(MemberCouponState.USED, couponState(o.memberCouponId!!))
                        assertEquals(1, reservedCount(o.ptClassId))
                    }
                    OrdersState.FAILED -> {
                        assertTrue(confirmed.exceptionOrNull() is IllegalStateException)
                        assertEquals(callsBefore, toss.calls.get()) // 취소가 이겼으면 토스는 불리지 않는다
                        assertEquals(MemberCouponState.UNUSED, couponState(o.memberCouponId!!))
                        assertEquals(0, reservedCount(o.ptClassId))
                    }
                    else -> fail("예상하지 못한 상태: ${orderState(o.order.orderNo)}")
                }
            }
        }
    }
}
