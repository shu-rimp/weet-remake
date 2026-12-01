package com.shurimp.weet_remake.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.test.util.ReflectionTestUtils
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertFailsWith

class OrdersTest {

    private fun member(id: Long, email: String) = Member(
        email = email,
        name = "회원$id",
        role = MemberRole.MEMBER,
        password = "password",
    ).also { ReflectionTestUtils.setField(it, "id", id) }

    private val member = member(1L, "member@test.com")
    private val otherMember = member(2L, "other@test.com")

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

    private val today = LocalDate.of(2026, 11, 15)
    private val orderedAt = Instant.parse("2026-11-15T01:00:00Z")

    private val coupon = Coupon(name = "5000원 할인 쿠폰", discountAmount = 5000)

    private fun reservedCoupon(owner: Member = member, coupon: Coupon = this.coupon) =
        MemberCoupon(member = owner, coupon = coupon).apply { reserve(today) }

    private fun order(
        orderNo: String = "order-0001",
        memberCoupon: MemberCoupon? = null,
    ) = Orders(
        orderNo = orderNo,
        member = member,
        ptClass = ptClass,
        memberCoupon = memberCoupon,
        orderedAt = orderedAt,
    )

    private fun couponOrder() = order(memberCoupon = reservedCoupon())

    @Nested
    inner class 생성 {

        @Test
        fun `새 주문은 결제 대기 상태이고 정가는 클래스 금액이다`() {
            val order = order()

            assertEquals(OrdersState.PENDING, order.state)
            assertEquals(100000, order.originalAmount)
            assertNull(order.updatedAt)
            assertNull(order.failReason)
        }

        @Test
        fun `쿠폰 없는 주문은 할인 없이 정가를 결제한다`() {
            val order = order()

            assertEquals(0, order.discountAmount)
            assertEquals(100000, order.totalAmount)
        }

        @Test
        fun `주문 만료 시각은 주문 시각 15분 뒤다`() {
            assertEquals(orderedAt.plus(Duration.ofMinutes(15)), order().expiresAt)
        }
    }

    @Nested
    inner class 주문번호 {

        @Test
        fun `6자와 64자 주문번호를 허용한다`() {
            assertEquals("a".repeat(6), order(orderNo = "a".repeat(6)).orderNo)
            assertEquals("a".repeat(64), order(orderNo = "a".repeat(64)).orderNo)
        }

        @Test
        fun `영문 대소문자 숫자 하이픈 언더스코어를 허용한다`() {
            assertEquals("Ab-1_z", order(orderNo = "Ab-1_z").orderNo)
        }

        @Test
        fun `UUID 문자열을 주문번호로 쓸 수 있다`() {
            val uuid = UUID.randomUUID().toString()

            assertEquals(uuid, order(orderNo = uuid).orderNo)
        }

        @Test
        fun `6자 미만이거나 64자를 넘으면 만들 수 없다`() {
            assertFailsWith<IllegalArgumentException> { order(orderNo = "a".repeat(5)) }
            assertFailsWith<IllegalArgumentException> { order(orderNo = "a".repeat(65)) }
        }

        @Test
        fun `허용되지 않는 문자가 있으면 만들 수 없다`() {
            assertFailsWith<IllegalArgumentException> { order(orderNo = "order 0001") }
            assertFailsWith<IllegalArgumentException> { order(orderNo = "order.0001") }
            assertFailsWith<IllegalArgumentException> { order(orderNo = "주문번호0001") }
        }
    }

    @Nested
    inner class 할인 {

        @Test
        fun `정액 쿠폰을 쓰면 쿠폰 금액만큼 할인된다`() {
            val order = couponOrder()

            assertEquals(5000, order.discountAmount)
            assertEquals(95000, order.totalAmount)
        }

        @Test
        fun `정률 쿠폰을 쓰면 정가에 할인율을 적용한다`() {
            val percentCoupon = Coupon(name = "10% 할인 쿠폰", discountPercent = 10)
            val order = order(memberCoupon = reservedCoupon(coupon = percentCoupon))

            assertEquals(10000, order.discountAmount)
            assertEquals(90000, order.totalAmount)
        }

        @Test
        fun `정률 쿠폰의 최대 할인 금액이 적용된다`() {
            val cappedCoupon = Coupon(name = "10% 최대 3000원", discountPercent = 10, maximumDiscountAmount = 3000)
            val order = order(memberCoupon = reservedCoupon(coupon = cappedCoupon))

            assertEquals(3000, order.discountAmount)
            assertEquals(97000, order.totalAmount)
        }

        @Test
        fun `정가보다 큰 정액 쿠폰은 정가까지만 할인되어 결제 금액이 0원이다`() {
            val bigCoupon = Coupon(name = "20만원 할인 쿠폰", discountAmount = 200000)
            val order = order(memberCoupon = reservedCoupon(coupon = bigCoupon))

            assertEquals(100000, order.discountAmount)
            assertEquals(0, order.totalAmount)
        }

        @Test
        fun `정가가 쿠폰의 최소 주문 금액보다 적으면 주문할 수 없다`() {
            val minCoupon = Coupon(name = "15만원 이상 할인", discountAmount = 5000, minimumOrderAmount = 150000)

            assertFailsWith<IllegalArgumentException> {
                order(memberCoupon = reservedCoupon(coupon = minCoupon))
            }
        }

        @Test
        fun `선점하지 않은 쿠폰으로는 주문할 수 없다`() {
            val unreserved = MemberCoupon(member = member, coupon = coupon)

            assertFailsWith<IllegalStateException> { order(memberCoupon = unreserved) }
        }

        @Test
        fun `다른 회원의 쿠폰으로는 주문할 수 없다`() {
            assertFailsWith<IllegalArgumentException> {
                order(memberCoupon = reservedCoupon(owner = otherMember))
            }
        }
    }

    @Nested
    inner class 결제 {

        @Test
        fun `대기 중인 주문을 승인 요청 상태로 바꿀 수 있다`() {
            val order = order()
            order.confirm(orderedAt)

            assertEquals(OrdersState.CONFIRMING, order.state)
            assertNotNull(order.updatedAt)
        }

        @Test
        fun `승인 요청 중인 주문을 결제 완료하면 쿠폰이 사용 처리된다`() {
            val order = couponOrder().apply { confirm(orderedAt) }
            order.pay()

            assertEquals(OrdersState.PAID, order.state)
            assertEquals(MemberCouponState.USED, order.memberCoupon?.state)
        }

        @Test
        fun `쿠폰 없는 주문도 결제 완료할 수 있다`() {
            val order = order().apply { confirm(orderedAt) }
            order.pay()

            assertEquals(OrdersState.PAID, order.state)
        }

        @Test
        fun `승인 요청 없이 바로 결제 완료할 수 없다`() {
            assertFailsWith<IllegalStateException> { order().pay() }
        }

        @Test
        fun `이미 승인 요청 중인 주문은 다시 승인 요청할 수 없다`() {
            assertFailsWith<IllegalStateException> { order().apply { confirm(orderedAt) }.confirm(orderedAt) }
        }

        @Test
        fun `만료 시각 직전까지는 승인 요청할 수 있다`() {
            val order = order()
            order.confirm(order.expiresAt.minusMillis(1))

            assertEquals(OrdersState.CONFIRMING, order.state)
        }

        @Test
        fun `만료 시각이 지나면 스케줄러가 처리하기 전이라도 승인 요청할 수 없다`() {
            val order = order()

            assertFailsWith<IllegalStateException> { order.confirm(order.expiresAt) }
            assertEquals(OrdersState.PENDING, order.state)
        }
    }

    @Nested
    inner class 실패 {

        @Test
        fun `대기 중인 주문이 실패하면 사유가 남고 쿠폰 선점이 풀린다`() {
            val order = couponOrder()
            order.fail("카드 한도 초과")

            assertEquals(OrdersState.FAILED, order.state)
            assertEquals("카드 한도 초과", order.failReason)
            assertEquals(MemberCouponState.UNUSED, order.memberCoupon?.state)
        }

        @Test
        fun `승인 요청 중인 주문도 실패할 수 있다`() {
            val order = couponOrder().apply { confirm(orderedAt) }
            order.fail("승인 거절")

            assertEquals(OrdersState.FAILED, order.state)
            assertEquals(MemberCouponState.UNUSED, order.memberCoupon?.state)
        }

        @Test
        fun `결제 완료된 주문은 실패 처리할 수 없다`() {
            val order = couponOrder().apply { confirm(orderedAt); pay() }

            assertFailsWith<IllegalStateException> { order.fail("승인 거절") }
            assertEquals(MemberCouponState.USED, order.memberCoupon?.state)
        }
    }

    @Nested
    inner class 만료 {

        private val expiresAt = orderedAt.plus(Duration.ofMinutes(15))

        @Test
        fun `만료 시각이 되면 만료되고 쿠폰 선점이 풀린다`() {
            val order = couponOrder()
            order.expire(expiresAt)

            assertEquals(OrdersState.EXPIRED, order.state)
            assertEquals(MemberCouponState.UNUSED, order.memberCoupon?.state)
        }

        @Test
        fun `만료 시각 전에는 만료할 수 없다`() {
            val order = couponOrder()

            assertFailsWith<IllegalStateException> { order.expire(expiresAt.minusMillis(1)) }
            assertEquals(OrdersState.PENDING, order.state)
            assertEquals(MemberCouponState.RESERVED, order.memberCoupon?.state)
        }

        @Test
        fun `승인 요청 중인 주문은 만료할 수 없다`() {
            val order = couponOrder().apply { confirm(orderedAt) }

            assertFailsWith<IllegalStateException> { order.expire(expiresAt) }
        }
    }

    @Nested
    inner class 정원 {

        @Test
        fun `주문하면 클래스 자리를 잡는다`() {
            order()

            assertEquals(1, ptClass.reservedCount)
        }

        @Test
        fun `정원이 찬 클래스는 주문할 수 없다`() {
            val smallClass = PtClass(
                trainer = trainer,
                type = PtClassType.COUNT,
                title = "1:1 PT",
                count = 10,
                amount = 100000,
                capacity = 1,
            )
            Orders(orderNo = "order-0001", member = member, ptClass = smallClass, orderedAt = orderedAt)

            assertFailsWith<IllegalStateException> {
                Orders(orderNo = "order-0002", member = otherMember, ptClass = smallClass, orderedAt = orderedAt)
            }
            assertEquals(1, smallClass.reservedCount)
        }

        @Test
        fun `검증에 실패한 주문은 자리를 잡지 않는다`() {
            assertFailsWith<IllegalArgumentException> { order(orderNo = "bad") }

            assertEquals(0, ptClass.reservedCount)
        }

        @Test
        fun `결제 실패하면 자리를 돌려준다`() {
            order().fail("승인 거절")

            assertEquals(0, ptClass.reservedCount)
        }

        @Test
        fun `만료되면 자리를 돌려준다`() {
            order().expire(orderedAt.plus(Duration.ofMinutes(15)))

            assertEquals(0, ptClass.reservedCount)
        }

        @Test
        fun `결제 완료와 환불은 자리를 바꾸지 않는다`() {
            val order = order().apply { confirm(orderedAt); pay() }
            assertEquals(1, ptClass.reservedCount)

            order.startRefund()
            order.refund()
            assertEquals(1, ptClass.reservedCount)
        }
    }

    @Nested
    inner class 환불 {

        private fun paid(order: Orders = order()) = order.apply { confirm(orderedAt); pay() }

        @Test
        fun `환불을 시작하면 REFUNDING이 되고 쿠폰은 아직 사용 상태다`() {
            val order = paid(couponOrder())
            order.startRefund()

            assertEquals(OrdersState.REFUNDING, order.state)
            assertEquals(MemberCouponState.USED, order.memberCoupon?.state)
        }

        @Test
        fun `결제 완료된 주문만 환불을 시작할 수 있다`() {
            assertFailsWith<IllegalStateException> { order().startRefund() }
            assertFailsWith<IllegalStateException> { order().apply { confirm(orderedAt) }.startRefund() }
            assertFailsWith<IllegalStateException> { paid().apply { startRefund() }.startRefund() }
        }

        @Test
        fun `환불을 완료하면 REFUNDED가 되고 쿠폰이 복구된다`() {
            val order = paid(couponOrder()).apply { startRefund() }
            order.refund()

            assertEquals(OrdersState.REFUNDED, order.state)
            assertEquals(MemberCouponState.UNUSED, order.memberCoupon?.state)
            assertNull(order.memberCoupon?.usedAt)
        }

        @Test
        fun `환불을 시작하지 않은 주문은 환불을 완료할 수 없다`() {
            assertFailsWith<IllegalStateException> { order().refund() }
            assertFailsWith<IllegalStateException> { paid().refund() }
        }

        @Test
        fun `이미 환불된 주문은 다시 환불할 수 없다`() {
            val order = paid().apply { startRefund(); refund() }

            assertFailsWith<IllegalStateException> { order.startRefund() }
            assertFailsWith<IllegalStateException> { order.refund() }
        }

        @Test
        fun `토스가 취소를 거절하면 PAID로 되돌리고 쿠폰은 그대로 사용 상태다`() {
            val order = paid(couponOrder()).apply { startRefund() }
            order.cancelRefund()

            assertEquals(OrdersState.PAID, order.state)
            assertEquals(MemberCouponState.USED, order.memberCoupon?.state)
        }

        @Test
        fun `되돌린 주문은 다시 환불을 시작할 수 있다`() {
            val order = paid().apply { startRefund(); cancelRefund() }
            order.startRefund()

            assertEquals(OrdersState.REFUNDING, order.state)
        }

        @Test
        fun `환불 중이 아닌 주문은 되돌릴 수 없다`() {
            assertFailsWith<IllegalStateException> { paid().cancelRefund() }
            assertFailsWith<IllegalStateException> { paid().apply { startRefund(); refund() }.cancelRefund() }
        }
    }
}
