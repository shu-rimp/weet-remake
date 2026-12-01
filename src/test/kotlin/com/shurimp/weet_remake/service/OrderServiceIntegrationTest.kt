package com.shurimp.weet_remake.service

import com.shurimp.weet_remake.TestcontainersConfiguration
import com.shurimp.weet_remake.common.AlreadyEnrolledException
import com.shurimp.weet_remake.common.NotFoundException
import com.shurimp.weet_remake.common.OrderInProgressException
import com.shurimp.weet_remake.domain.Coupon
import com.shurimp.weet_remake.domain.Member
import com.shurimp.weet_remake.domain.MemberCoupon
import com.shurimp.weet_remake.domain.MemberCouponState
import com.shurimp.weet_remake.domain.MemberRole
import com.shurimp.weet_remake.domain.Orders
import com.shurimp.weet_remake.domain.OrdersState
import com.shurimp.weet_remake.domain.PtClass
import com.shurimp.weet_remake.domain.PtClassType
import com.shurimp.weet_remake.domain.Reservation
import com.shurimp.weet_remake.domain.Trainer
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertFailsWith

/**
 * 실제 Postgres(Testcontainers) 위에서 주문 생성을 검증한다.
 * 동시성 테스트가 있어서 테스트 클래스에 @Transactional을 걸지 않고, 각 테스트 뒤에 테이블을 비운다.
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
class OrderServiceIntegrationTest @Autowired constructor(
    private val orderService: OrderService,
    private val em: EntityManager,
    private val transactionTemplate: TransactionTemplate,
    private val jdbcTemplate: JdbcTemplate,
) {

    private val today = LocalDate.now(ZoneId.of("Asia/Seoul"))

    @AfterEach
    fun cleanUp() {
        jdbcTemplate.execute(
            "TRUNCATE payment, reservation, orders, member_coupon, coupon, pt_class, trainer, member RESTART IDENTITY CASCADE"
        )
    }

    // ---------------------------------------------------------------- fixtures

    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() }!!

    private fun saveMember(role: MemberRole = MemberRole.MEMBER): Long = tx {
        Member(
            email = "${UUID.randomUUID()}@test.com",
            name = "회원",
            role = role,
            password = "password",
        ).also { em.persist(it) }.id!!
    }

    private fun savePtClass(capacity: Int = 10, count: Int = 10, amount: Int = 100000): Long = tx {
        val trainerMember = Member(
            email = "${UUID.randomUUID()}@test.com",
            name = "트레이너",
            role = MemberRole.TRAINER,
            password = "password",
        ).also { em.persist(it) }
        val trainer = Trainer(member = trainerMember).also { em.persist(it) }

        PtClass(
            trainer = trainer,
            type = PtClassType.COUNT,
            title = "횟수제 PT",
            count = count,
            amount = amount,
            capacity = capacity,
        ).also { em.persist(it) }.id!!
    }

    private fun saveMemberCoupon(memberId: Long, coupon: () -> Coupon): Long = tx {
        val savedCoupon = coupon().also { em.persist(it) }
        MemberCoupon(member = em.find(Member::class.java, memberId), coupon = savedCoupon)
            .also { em.persist(it) }.id!!
    }

    private fun amountCoupon(memberId: Long) =
        saveMemberCoupon(memberId) { Coupon(name = "5000원 할인", discountAmount = 5000) }

    /** 결제까지 끝나 수강 중인 예약을 만든다 (자리도 1개 잡힘) */
    private fun saveActiveReservation(memberId: Long, ptClassId: Long): Long = tx {
        val order = Orders(
            orderNo = UUID.randomUUID().toString(),
            member = em.find(Member::class.java, memberId),
            ptClass = em.find(PtClass::class.java, ptClassId),
        ).also { em.persist(it) }
        order.confirm(order.orderedAt)
        order.pay()
        Reservation(order = order).also { em.persist(it) }.id!!
    }

    private fun reservedCount(ptClassId: Long): Int = tx { em.find(PtClass::class.java, ptClassId).reservedCount }

    private fun couponState(memberCouponId: Long): MemberCouponState =
        tx { em.find(MemberCoupon::class.java, memberCouponId).state }

    private fun orderCount(ptClassId: Long): Long =
        jdbcTemplate.queryForObject("select count(*) from orders where pt_class_id = ?", Long::class.java, ptClassId)!!

    /** 모든 작업을 동시에 출발시키고 각 결과를 모은다 */
    private fun runConcurrently(n: Int, task: (Int) -> Unit): List<Result<Unit>> {
        val pool = Executors.newFixedThreadPool(n)
        val ready = CountDownLatch(n)
        val start = CountDownLatch(1)
        try {
            val futures = (0 until n).map { i ->
                pool.submit<Result<Unit>> {
                    ready.countDown()
                    start.await()
                    runCatching { task(i) }
                }
            }
            ready.await()
            start.countDown()
            return futures.map { it.get(60, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
    }

    // ---------------------------------------------------------------- tests

    @Nested
    inner class 주문_생성 {

        @Test
        fun `주문하면 결제 대기 주문이 생기고 자리를 잡는다`() {
            val memberId = saveMember()
            val ptClassId = savePtClass()

            val result = orderService.createOrder(memberId, ptClassId, null)

            assertEquals("횟수제 PT", result.orderName)
            assertEquals(100000, result.amount)
            assertEquals(1, reservedCount(ptClassId))
            val state = jdbcTemplate.queryForObject(
                "select state from orders where order_no = ?", String::class.java, result.orderNo,
            )
            assertEquals(OrdersState.PENDING.name, state)
        }

        @Test
        fun `주문번호는 주문일과 헷갈리는 글자를 뺀 무작위 8자리로 만든다`() {
            val ptClassId = savePtClass(capacity = 20)
            val orderNos = (1..20).map { orderService.createOrder(saveMember(), ptClassId, null).orderNo }

            val datePart = today.format(java.time.format.DateTimeFormatter.ofPattern("yyMMdd"))
            val pattern = Regex("""$datePart-[0-9A-HJKMNP-TV-Z]{8}""")
            orderNos.forEach { assertTrue(pattern.matches(it)) { "주문번호 형식이 다름: $it" } }
            assertEquals(20, orderNos.toSet().size)
        }

        @Test
        fun `쿠폰을 쓰면 할인된 금액을 돌려주고 쿠폰이 선점된다`() {
            val memberId = saveMember()
            val ptClassId = savePtClass()
            val memberCouponId = amountCoupon(memberId)

            val result = orderService.createOrder(memberId, ptClassId, memberCouponId)

            assertEquals(95000, result.amount)
            assertEquals(MemberCouponState.RESERVED, couponState(memberCouponId))
        }
    }

    @Nested
    inner class 주문_거부 {

        @Test
        fun `없는 회원 클래스 쿠폰이면 NotFound`() {
            val memberId = saveMember()
            val ptClassId = savePtClass()

            assertFailsWith<NotFoundException> { orderService.createOrder(999_999, ptClassId, null) }
            assertFailsWith<NotFoundException> { orderService.createOrder(memberId, 999_999, null) }
            assertFailsWith<NotFoundException> { orderService.createOrder(memberId, ptClassId, 999_999) }
            assertEquals(0, reservedCount(ptClassId))
        }

        @Test
        fun `이미 수강 중인 클래스는 주문할 수 없다`() {
            val memberId = saveMember()
            val ptClassId = savePtClass()
            saveActiveReservation(memberId, ptClassId)

            assertFailsWith<AlreadyEnrolledException> { orderService.createOrder(memberId, ptClassId, null) }
            assertEquals(1, reservedCount(ptClassId))
        }

        @Test
        fun `결제 대기 중인 주문이 있으면 또 주문할 수 없다`() {
            val memberId = saveMember()
            val ptClassId = savePtClass()
            orderService.createOrder(memberId, ptClassId, null)

            assertFailsWith<OrderInProgressException> { orderService.createOrder(memberId, ptClassId, null) }
            assertEquals(1, reservedCount(ptClassId))
            assertEquals(1, orderCount(ptClassId))
        }

        @Test
        fun `횟수를 모두 쓴 뒤에는 같은 클래스를 다시 주문할 수 있다`() {
            val memberId = saveMember()
            val ptClassId = savePtClass(count = 1)
            val reservationId = saveActiveReservation(memberId, ptClassId)
            tx { em.find(Reservation::class.java, reservationId).useCount() }

            val result = orderService.createOrder(memberId, ptClassId, null)

            assertEquals(100000, result.amount)
            assertEquals(1, reservedCount(ptClassId))
        }
    }

    @Nested
    inner class 실패하면_롤백 {

        @Test
        fun `정원이 차서 실패하면 선점했던 쿠폰도 되돌아간다`() {
            val ptClassId = savePtClass(capacity = 1)
            orderService.createOrder(saveMember(), ptClassId, null)

            val memberId = saveMember()
            val memberCouponId = amountCoupon(memberId)

            assertFailsWith<IllegalStateException> { orderService.createOrder(memberId, ptClassId, memberCouponId) }
            assertEquals(MemberCouponState.UNUSED, couponState(memberCouponId))
            assertEquals(1, reservedCount(ptClassId))
            assertEquals(1, orderCount(ptClassId))
        }

        @Test
        fun `최소 주문 금액 미달로 실패하면 쿠폰과 자리가 그대로다`() {
            val memberId = saveMember()
            val ptClassId = savePtClass(amount = 100000)
            val memberCouponId = saveMemberCoupon(memberId) {
                Coupon(name = "15만원 이상", discountAmount = 5000, minimumOrderAmount = 150000)
            }

            assertFailsWith<IllegalArgumentException> { orderService.createOrder(memberId, ptClassId, memberCouponId) }
            assertEquals(MemberCouponState.UNUSED, couponState(memberCouponId))
            assertEquals(0, reservedCount(ptClassId))
            assertEquals(0, orderCount(ptClassId))
        }

        @Test
        fun `할인 후 금액이 최소 결제 금액 100원보다 작으면 주문하지 않고 쿠폰과 자리가 그대로다`() {
            val memberId = saveMember()
            val ptClassId = savePtClass(amount = 100)
            val memberCouponId = amountCoupon(memberId) // 5000원 할인 -> 0원

            assertFailsWith<IllegalArgumentException> { orderService.createOrder(memberId, ptClassId, memberCouponId) }
            assertEquals(MemberCouponState.UNUSED, couponState(memberCouponId))
            assertEquals(0, reservedCount(ptClassId))
            assertEquals(0, orderCount(ptClassId))

            // 쿠폰 없이 100원은 주문할 수 있다
            assertEquals(100, orderService.createOrder(memberId, ptClassId, null).amount)
        }

        @Test
        fun `사용 기간이 지난 쿠폰으로는 주문할 수 없다`() {
            val memberId = saveMember()
            val ptClassId = savePtClass()
            val memberCouponId = saveMemberCoupon(memberId) {
                Coupon(name = "지난 쿠폰", discountAmount = 5000, endDate = today.minusDays(1))
            }

            assertFailsWith<IllegalStateException> { orderService.createOrder(memberId, ptClassId, memberCouponId) }
            assertEquals(MemberCouponState.UNUSED, couponState(memberCouponId))
            assertEquals(0, reservedCount(ptClassId))
        }
    }

    @Nested
    inner class 동시성 {

        @Test
        fun `정원 10명에 20명이 동시에 주문하면 정확히 10명만 성공한다`() {
            val ptClassId = savePtClass(capacity = 10)
            val memberIds = (1..20).map { saveMember() }

            val results = runConcurrently(20) { i -> orderService.createOrder(memberIds[i], ptClassId, null) }

            assertEquals(10, results.count { it.isSuccess })
            assertTrue(results.filter { it.isFailure }.all { it.exceptionOrNull() is IllegalStateException }) {
                "정원 초과가 아닌 실패가 섞여 있음: ${results.mapNotNull { it.exceptionOrNull() }.toSet()}"
            }
            assertEquals(10, reservedCount(ptClassId))
            assertEquals(10, orderCount(ptClassId))
        }

        @Test
        fun `같은 쿠폰으로 서로 다른 클래스를 동시에 주문하면 하나만 성공한다`() {
            val memberId = saveMember()
            val ptClassIds = (1..5).map { savePtClass() }
            val memberCouponId = amountCoupon(memberId)

            val results = runConcurrently(5) { i -> orderService.createOrder(memberId, ptClassIds[i], memberCouponId) }

            assertEquals(1, results.count { it.isSuccess })
            assertTrue(results.filter { it.isFailure }.all { it.exceptionOrNull() is IllegalStateException }) {
                "쿠폰 선점 실패가 아닌 실패가 섞여 있음: ${results.mapNotNull { it.exceptionOrNull() }.toSet()}"
            }
            assertEquals(MemberCouponState.RESERVED, couponState(memberCouponId))
            assertEquals(1, ptClassIds.sumOf { reservedCount(it) })
        }

        @Test
        fun `같은 회원이 같은 클래스를 동시에 여러 번 주문하면 하나만 성공한다`() {
            val memberId = saveMember()
            val ptClassId = savePtClass()

            val results = runConcurrently(5) { orderService.createOrder(memberId, ptClassId, null) }

            assertEquals(1, results.count { it.isSuccess })
            assertTrue(results.filter { it.isFailure }.all { it.exceptionOrNull() is OrderInProgressException }) {
                "진행 중 주문 거부가 아닌 실패가 섞여 있음: ${results.mapNotNull { it.exceptionOrNull() }.toSet()}"
            }
            assertEquals(1, reservedCount(ptClassId))
            assertEquals(1, orderCount(ptClassId))
        }
    }
}
