package com.shurimp.weet_remake.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.test.assertFailsWith

class MemberCouponTest {

    private val member = Member(
        email = "example@test.com",
        name = "김철수",
        role = MemberRole.MEMBER,
        password = "password",
    )

    private val start = LocalDate.of(2026, 11, 3)
    private val end = LocalDate.of(2026, 11, 30)
    private val today = LocalDate.of(2026, 11, 15)

    private val coupon = Coupon(
        name = "5000원 할인 쿠폰",
        discountAmount = 5000,
        startDate = start,
        endDate = end,
    )

    private fun unusedCoupon() = MemberCoupon(member = member, coupon = coupon)

    private fun reservedCoupon() = unusedCoupon().apply { reserve(today) }

    private fun usedCoupon() = reservedCoupon().apply { use() }

    @Nested
    inner class 발급 {

        @Test
        fun `발급된 쿠폰은 미사용 상태이고 사용 시각이 없다`() {
            val memberCoupon = unusedCoupon()

            assertEquals(MemberCouponState.UNUSED, memberCoupon.state)
            assertNull(memberCoupon.usedAt)
        }
    }

    @Nested
    inner class 선점 {

        @Test
        fun `미사용 쿠폰을 선점할 수 있다`() {
            val memberCoupon = unusedCoupon()
            memberCoupon.reserve(today)

            assertEquals(MemberCouponState.RESERVED, memberCoupon.state)
        }

        @Test
        fun `쿠폰 시작일과 종료일 당일에 선점할 수 있다`() {
            assertEquals(MemberCouponState.RESERVED, unusedCoupon().apply { reserve(start) }.state)
            assertEquals(MemberCouponState.RESERVED, unusedCoupon().apply { reserve(end) }.state)
        }

        @Test
        fun `쿠폰 사용 기간이 아니면 선점할 수 없다`() {
            assertFailsWith<IllegalStateException> { unusedCoupon().reserve(start.minusDays(1)) }
            assertFailsWith<IllegalStateException> { unusedCoupon().reserve(end.plusDays(1)) }
        }

        @Test
        fun `사용 기간이 아니어서 실패하면 상태가 바뀌지 않는다`() {
            val memberCoupon = unusedCoupon()

            assertFailsWith<IllegalStateException> { memberCoupon.reserve(end.plusDays(1)) }

            assertEquals(MemberCouponState.UNUSED, memberCoupon.state)
        }

        @Test
        fun `이미 선점된 쿠폰은 다시 선점할 수 없다`() {
            assertFailsWith<IllegalStateException> { reservedCoupon().reserve(today) }
        }

        @Test
        fun `사용된 쿠폰은 선점할 수 없다`() {
            assertFailsWith<IllegalStateException> { usedCoupon().reserve(today) }
        }
    }

    @Nested
    inner class 사용 {

        @Test
        fun `선점된 쿠폰을 사용하면 사용 시각이 기록된다`() {
            val memberCoupon = reservedCoupon()
            memberCoupon.use()

            assertEquals(MemberCouponState.USED, memberCoupon.state)
            assertNotNull(memberCoupon.usedAt)
        }

        @Test
        fun `선점하지 않은 쿠폰은 바로 사용할 수 없다`() {
            assertFailsWith<IllegalStateException> { unusedCoupon().use() }
        }

        @Test
        fun `이미 사용된 쿠폰은 다시 사용할 수 없다`() {
            assertFailsWith<IllegalStateException> { usedCoupon().use() }
        }
    }

    @Nested
    inner class 선점_해제 {

        @Test
        fun `선점된 쿠폰을 해제하면 미사용 상태로 돌아간다`() {
            val memberCoupon = reservedCoupon()
            memberCoupon.release()

            assertEquals(MemberCouponState.UNUSED, memberCoupon.state)
            assertNull(memberCoupon.usedAt)
        }

        @Test
        fun `해제된 쿠폰은 다시 선점할 수 있다`() {
            val memberCoupon = reservedCoupon().apply { release() }
            memberCoupon.reserve(today)

            assertEquals(MemberCouponState.RESERVED, memberCoupon.state)
        }

        @Test
        fun `미사용 쿠폰은 해제할 수 없다`() {
            assertFailsWith<IllegalStateException> { unusedCoupon().release() }
        }

        @Test
        fun `사용된 쿠폰은 해제할 수 없다`() {
            assertFailsWith<IllegalStateException> { usedCoupon().release() }
        }
    }

    @Nested
    inner class 환불_복구 {

        @Test
        fun `사용된 쿠폰을 복구하면 미사용 상태가 되고 사용 시각이 지워진다`() {
            val memberCoupon = usedCoupon()
            memberCoupon.restore()

            assertEquals(MemberCouponState.UNUSED, memberCoupon.state)
            assertNull(memberCoupon.usedAt)
        }

        @Test
        fun `복구된 쿠폰은 다시 선점할 수 있다`() {
            val memberCoupon = usedCoupon().apply { restore() }
            memberCoupon.reserve(today)

            assertEquals(MemberCouponState.RESERVED, memberCoupon.state)
        }

        @Test
        fun `복구된 쿠폰이라도 사용 기간이 지났으면 선점할 수 없다`() {
            val memberCoupon = usedCoupon().apply { restore() }

            assertFailsWith<IllegalStateException> { memberCoupon.reserve(end.plusDays(1)) }
        }

        @Test
        fun `미사용 쿠폰은 복구할 수 없다`() {
            assertFailsWith<IllegalStateException> { unusedCoupon().restore() }
        }

        @Test
        fun `선점된 쿠폰은 복구할 수 없다`() {
            assertFailsWith<IllegalStateException> { reservedCoupon().restore() }
        }
    }
}
