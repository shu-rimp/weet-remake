package com.shurimp.weet_remake.service

import com.shurimp.weet_remake.TestcontainersConfiguration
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
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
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

@Import(TestcontainersConfiguration::class)
@SpringBootTest
class OrderExpirationIntegrationTest @Autowired constructor(
    private val orderService: OrderService,
    private val expirationService: OrderExpirationService,
    private val scheduler: OrderExpirationScheduler,
    private val em: EntityManager,
    private val transactionTemplate: TransactionTemplate,
    private val jdbcTemplate: JdbcTemplate,
) {

    /** createOrder는 실제 현재 시각으로 주문하므로, 만료 판단 시각은 그 기준으로 앞뒤를 잡는다 */
    private val afterExpiry get() = Instant.now().plus(Duration.ofMinutes(16))
    private val beforeExpiry get() = Instant.now().plus(Duration.ofMinutes(14))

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

    private fun orderIdOf(orderNo: String): Long =
        jdbcTemplate.queryForObject("select id from orders where order_no = ?", Long::class.java, orderNo)!!

    private fun orderState(orderId: Long): OrdersState = tx { em.find(Orders::class.java, orderId).state }

    private fun reservedCount(ptClassId: Long): Int = tx { em.find(PtClass::class.java, ptClassId).reservedCount }

    private fun couponState(memberCouponId: Long): MemberCouponState =
        tx { em.find(MemberCoupon::class.java, memberCouponId).state }

    private fun targetOf(orderId: Long, now: Instant = afterExpiry): ExpirationTarget? =
        expirationService.findTargets(now, 100).find { it.orderId == orderId }

    /** 이미 기한이 지난 주문을 직접 만든다 (스케줄러는 실제 현재 시각을 쓰므로) */
    private fun saveOverdueOrder(memberId: Long, ptClassId: Long): Long = tx {
        Orders(
            orderNo = UUID.randomUUID().toString(),
            member = em.find(Member::class.java, memberId),
            ptClass = em.find(PtClass::class.java, ptClassId),
            orderedAt = Instant.now().minus(Duration.ofMinutes(20)),
        ).also { em.persist(it) }.id!!
    }

    // ---------------------------------------------------------------- tests

    @Nested
    inner class 대상_조회 {

        @Test
        fun `기한이 지난 결제 대기 주문은 클래스와 쿠폰 id와 함께 대상이 된다`() {
            val memberId = saveMember()
            val ptClassId = savePtClass()
            val memberCouponId = saveMemberCoupon(memberId)
            val orderId = orderIdOf(orderService.createOrder(memberId, ptClassId, memberCouponId).orderNo)

            val target = targetOf(orderId)

            assertEquals(ExpirationTarget(orderId, ptClassId, memberCouponId), target)
        }

        @Test
        fun `쿠폰 없는 주문도 대상이 된다`() {
            val ptClassId = savePtClass()
            val orderId = orderIdOf(orderService.createOrder(saveMember(), ptClassId, null).orderNo)

            val target = targetOf(orderId)

            assertEquals(ptClassId, target?.ptClassId)
            assertNull(target?.memberCouponId)
        }

        @Test
        fun `기한이 지나지 않은 주문은 대상이 아니다`() {
            val orderId = orderIdOf(orderService.createOrder(saveMember(), savePtClass(), null).orderNo)

            assertNull(targetOf(orderId, now = beforeExpiry))
        }

        @Test
        fun `결제가 시작된 주문은 대상이 아니다`() {
            val orderId = orderIdOf(orderService.createOrder(saveMember(), savePtClass(), null).orderNo)
            tx { em.find(Orders::class.java, orderId).apply { confirm(orderedAt) } }

            assertNull(targetOf(orderId))
        }

        @Test
        fun `한 번에 가져오는 개수를 제한할 수 있다`() {
            val ptClassId = savePtClass()
            repeat(3) { orderService.createOrder(saveMember(), ptClassId, null) }

            assertEquals(2, expirationService.findTargets(afterExpiry, 2).size)
        }
    }

    @Nested
    inner class 만료_처리 {

        @Test
        fun `만료하면 주문이 EXPIRED가 되고 쿠폰과 자리가 풀린다`() {
            val memberId = saveMember()
            val ptClassId = savePtClass()
            val memberCouponId = saveMemberCoupon(memberId)
            val orderId = orderIdOf(orderService.createOrder(memberId, ptClassId, memberCouponId).orderNo)

            val expired = expirationService.expire(targetOf(orderId)!!, afterExpiry)

            assertTrue(expired)
            assertEquals(OrdersState.EXPIRED, orderState(orderId))
            assertEquals(MemberCouponState.UNUSED, couponState(memberCouponId))
            assertEquals(0, reservedCount(ptClassId))
        }

        @Test
        fun `대상 조회 후 결제가 시작되면 건너뛰고 아무것도 바꾸지 않는다`() {
            val memberId = saveMember()
            val ptClassId = savePtClass()
            val memberCouponId = saveMemberCoupon(memberId)
            val orderId = orderIdOf(orderService.createOrder(memberId, ptClassId, memberCouponId).orderNo)
            val target = targetOf(orderId)!!

            tx { em.find(Orders::class.java, orderId).apply { confirm(orderedAt) } }

            assertFalse(expirationService.expire(target, afterExpiry))
            assertEquals(OrdersState.CONFIRMING, orderState(orderId))
            assertEquals(MemberCouponState.RESERVED, couponState(memberCouponId))
            assertEquals(1, reservedCount(ptClassId))
        }

        @Test
        fun `이미 만료된 주문을 다시 만료하면 건너뛴다`() {
            val ptClassId = savePtClass()
            val orderId = orderIdOf(orderService.createOrder(saveMember(), ptClassId, null).orderNo)
            val target = targetOf(orderId)!!
            expirationService.expire(target, afterExpiry)

            assertFalse(expirationService.expire(target, afterExpiry))
            assertEquals(0, reservedCount(ptClassId))
        }

        @Test
        fun `만료로 풀린 자리는 다른 회원이 주문할 수 있다`() {
            val ptClassId = savePtClass(capacity = 1)
            val orderId = orderIdOf(orderService.createOrder(saveMember(), ptClassId, null).orderNo)
            expirationService.expire(targetOf(orderId)!!, afterExpiry)

            orderService.createOrder(saveMember(), ptClassId, null)

            assertEquals(1, reservedCount(ptClassId))
        }
    }

    @Nested
    inner class 스케줄러 {

        @Test
        fun `기한이 지난 주문만 만료시킨다`() {
            val ptClassId = savePtClass()
            val overdueIds = (1..3).map { saveOverdueOrder(saveMember(), ptClassId) }
            val freshId = orderIdOf(orderService.createOrder(saveMember(), ptClassId, null).orderNo)

            scheduler.expireOrders()

            overdueIds.forEach { assertEquals(OrdersState.EXPIRED, orderState(it)) }
            assertEquals(OrdersState.PENDING, orderState(freshId))
            assertEquals(1, reservedCount(ptClassId))
        }
    }
}
