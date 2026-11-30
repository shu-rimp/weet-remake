package com.shurimp.weet_remake.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.test.assertFailsWith

class CouponTest {

    private fun percentCoupon(
        discountPercent: Int? = 10,
        maximumDiscountAmount: Int? = null,
        minimumOrderAmount: Int? = null,
    ) = Coupon(
        name = "10% 할인 쿠폰",
        discountPercent = discountPercent,
        maximumDiscountAmount = maximumDiscountAmount,
        minimumOrderAmount = minimumOrderAmount,
    )

    private fun amountCoupon(
        discountAmount: Int? = 5000,
        maximumDiscountAmount: Int? = null,
    ) = Coupon(
        name = "5000원 할인 쿠폰",
        discountAmount = discountAmount,
        maximumDiscountAmount = maximumDiscountAmount,
    )

    private fun periodCoupon(
        startDate: LocalDate?,
        endDate: LocalDate?,
    ) = Coupon(
        name = "기간 쿠폰",
        discountAmount = 5000,
        startDate = startDate,
        endDate = endDate,
    )

    @Nested
    inner class 할인_방식 {

        @Test
        fun `정률 쿠폰을 만들 수 있다`() {
            assertEquals(10, percentCoupon().discountPercent)
        }

        @Test
        fun `정액 쿠폰을 만들 수 있다`() {
            assertEquals(5000, amountCoupon().discountAmount)
        }

        @Test
        fun `정률과 정액을 둘 다 지정하면 만들 수 없다`() {
            assertFailsWith<IllegalArgumentException> {
                Coupon(name = "쿠폰", discountPercent = 10, discountAmount = 5000)
            }
        }

        @Test
        fun `정률과 정액을 둘 다 지정하지 않으면 만들 수 없다`() {
            assertFailsWith<IllegalArgumentException> { Coupon(name = "쿠폰") }
        }
    }

    @Nested
    inner class 할인율 {

        @Test
        fun `할인율은 1부터 100까지 허용한다`() {
            assertEquals(1, percentCoupon(discountPercent = 1).discountPercent)
            assertEquals(100, percentCoupon(discountPercent = 100).discountPercent)
        }

        @Test
        fun `할인율이 0 이하이면 만들 수 없다`() {
            assertFailsWith<IllegalArgumentException> { percentCoupon(discountPercent = 0) }
        }

        @Test
        fun `할인율이 100을 넘으면 만들 수 없다`() {
            assertFailsWith<IllegalArgumentException> { percentCoupon(discountPercent = 101) }
        }
    }

    @Nested
    inner class 할인_금액 {

        @Test
        fun `할인 금액은 1원부터 허용한다`() {
            assertEquals(1, amountCoupon(discountAmount = 1).discountAmount)
        }

        @Test
        fun `할인 금액이 0 이하이면 만들 수 없다`() {
            assertFailsWith<IllegalArgumentException> { amountCoupon(discountAmount = 0) }
            assertFailsWith<IllegalArgumentException> { amountCoupon(discountAmount = -1000) }
        }
    }

    @Nested
    inner class 최소_주문_금액 {

        @Test
        fun `최소 주문 금액은 0원을 허용한다`() {
            assertEquals(0, percentCoupon(minimumOrderAmount = 0).minimumOrderAmount)
        }

        @Test
        fun `최소 주문 금액이 음수이면 만들 수 없다`() {
            assertFailsWith<IllegalArgumentException> { percentCoupon(minimumOrderAmount = -1) }
        }
    }

    @Nested
    inner class 최대_할인_금액 {

        @Test
        fun `정률 쿠폰에는 최대 할인 금액을 지정할 수 있다`() {
            assertEquals(3000, percentCoupon(maximumDiscountAmount = 3000).maximumDiscountAmount)
        }

        @Test
        fun `정액 쿠폰에는 최대 할인 금액을 지정할 수 없다`() {
            assertFailsWith<IllegalArgumentException> { amountCoupon(maximumDiscountAmount = 3000) }
        }

        @Test
        fun `최대 할인 금액이 0 이하이면 만들 수 없다`() {
            assertFailsWith<IllegalArgumentException> { percentCoupon(maximumDiscountAmount = 0) }
        }
    }

    @Nested
    inner class 사용_기간 {

        @Test
        fun `기간 없는 쿠폰을 만들 수 있다`() {
            val coupon = periodCoupon(startDate = null, endDate = null)

            assertEquals(null, coupon.startDate)
            assertEquals(null, coupon.endDate)
        }

        @Test
        fun `시작일이나 종료일 중 하나만 지정할 수 있다`() {
            val day = LocalDate.of(2026, 11, 30)

            assertEquals(day, periodCoupon(startDate = day, endDate = null).startDate)
            assertEquals(day, periodCoupon(startDate = null, endDate = day).endDate)
        }

        @Test
        fun `시작일과 종료일이 같은 하루짜리 쿠폰을 만들 수 있다`() {
            val day = LocalDate.of(2026, 11, 30)

            assertEquals(day, periodCoupon(startDate = day, endDate = day).endDate)
        }

        @Test
        fun `종료일이 시작일보다 앞서면 만들 수 없다`() {
            assertFailsWith<IllegalArgumentException> {
                periodCoupon(
                    startDate = LocalDate.of(2026, 11, 30),
                    endDate = LocalDate.of(2026, 11, 3),
                )
            }
        }
    }

    @Nested
    inner class 사용_가능_여부 {

        private val start = LocalDate.of(2026, 11, 3)
        private val end = LocalDate.of(2026, 11, 30)
        private val coupon = periodCoupon(startDate = start, endDate = end)

        @Test
        fun `시작일과 종료일 당일에는 사용할 수 있다`() {
            assertTrue(coupon.isUsable(start))
            assertTrue(coupon.isUsable(end))
        }

        @Test
        fun `시작일 전날에는 사용할 수 없다`() {
            assertFalse(coupon.isUsable(start.minusDays(1)))
        }

        @Test
        fun `종료일 다음날에는 사용할 수 없다`() {
            assertFalse(coupon.isUsable(end.plusDays(1)))
        }

        @Test
        fun `기간 없는 쿠폰은 언제든 사용할 수 있다`() {
            val coupon = periodCoupon(startDate = null, endDate = null)

            assertTrue(coupon.isUsable(LocalDate.MIN))
            assertTrue(coupon.isUsable(LocalDate.MAX))
        }

        @Test
        fun `시작일만 있으면 시작일부터 계속 사용할 수 있다`() {
            val coupon = periodCoupon(startDate = start, endDate = null)

            assertFalse(coupon.isUsable(start.minusDays(1)))
            assertTrue(coupon.isUsable(start))
            assertTrue(coupon.isUsable(LocalDate.MAX))
        }

        @Test
        fun `종료일만 있으면 종료일까지 사용할 수 있다`() {
            val coupon = periodCoupon(startDate = null, endDate = end)

            assertTrue(coupon.isUsable(LocalDate.MIN))
            assertTrue(coupon.isUsable(end))
            assertFalse(coupon.isUsable(end.plusDays(1)))
        }
    }

    @Nested
    inner class 할인_계산 {

        @Test
        fun `정률 쿠폰은 주문 금액에 할인율을 곱한다`() {
            assertEquals(10000, percentCoupon(discountPercent = 10).calculateDiscount(100000))
        }

        @Test
        fun `정률 할인은 원 미만을 버린다`() {
            assertEquals(3333, percentCoupon(discountPercent = 10).calculateDiscount(33339))
        }

        @Test
        fun `정률 할인은 최대 할인 금액을 넘지 않는다`() {
            val coupon = percentCoupon(discountPercent = 10, maximumDiscountAmount = 3000)

            assertEquals(3000, coupon.calculateDiscount(100000))
            assertEquals(2000, coupon.calculateDiscount(20000))
        }

        @Test
        fun `100퍼센트 정률 쿠폰은 주문 금액 전체를 할인한다`() {
            assertEquals(100000, percentCoupon(discountPercent = 100).calculateDiscount(100000))
        }

        @Test
        fun `정액 쿠폰은 할인 금액만큼 할인한다`() {
            assertEquals(5000, amountCoupon(discountAmount = 5000).calculateDiscount(100000))
        }

        @Test
        fun `정액 할인은 주문 금액을 넘지 않는다`() {
            assertEquals(3000, amountCoupon(discountAmount = 5000).calculateDiscount(3000))
        }

        @Test
        fun `0원 주문에는 할인이 0원이다`() {
            assertEquals(0, percentCoupon().calculateDiscount(0))
            assertEquals(0, amountCoupon().calculateDiscount(0))
        }

        @Test
        fun `주문 금액이 최소 주문 금액과 같으면 적용할 수 있다`() {
            assertEquals(1000, percentCoupon(minimumOrderAmount = 10000).calculateDiscount(10000))
        }

        @Test
        fun `주문 금액이 최소 주문 금액보다 적으면 적용할 수 없다`() {
            assertFailsWith<IllegalArgumentException> {
                percentCoupon(minimumOrderAmount = 10000).calculateDiscount(9999)
            }
        }

        @Test
        fun `주문 금액이 음수이면 계산할 수 없다`() {
            assertFailsWith<IllegalArgumentException> { percentCoupon().calculateDiscount(-1) }
        }

        @Test
        fun `큰 주문 금액에서도 넘치지 않는다`() {
            assertEquals(Int.MAX_VALUE / 2, percentCoupon(discountPercent = 50).calculateDiscount(Int.MAX_VALUE))
        }
    }
}
