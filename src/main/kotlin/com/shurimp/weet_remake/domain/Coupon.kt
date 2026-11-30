package com.shurimp.weet_remake.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.LocalDate

@Entity
@Table(name = "coupon")
class Coupon(
    @Column(nullable = false, length = 100)
    val name: String,
    @Column(length = 1000)
    val description: String? = null,
    val discountPercent: Int? = null,
    val discountAmount: Int? = null,
    val minimumOrderAmount: Int? = null,
    val maximumDiscountAmount: Int? = null,
    val startDate: LocalDate? = null,
    val endDate: LocalDate? = null,
) {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null

    init {
        require((discountPercent == null) != (discountAmount == null)) { "exactly one of discountPercent or discountAmount must be set" }
        require(maximumDiscountAmount == null || discountPercent != null) { "maximumDiscountAmount is only allowed for percent coupon" }

        discountPercent?.let { require(it in 1..100) { "discountPercent must be in range 1..100" } }
        discountAmount?.let { require(it > 0) { "discountAmount must be greater than 0" } }
        minimumOrderAmount?.let { require(it >= 0) { "minimumOrderAmount must be greater than or equal to 0" } }
        maximumDiscountAmount?.let { require(it > 0) { "maximumDiscountAmount must be greater than 0" } }

        val start = startDate
        val end = endDate
        if (start != null && end != null) {
            require(!start.isAfter(end)) { "startDate must not be after endDate" }
        }
    }

    /** date는 kst 기준 */
    fun isUsable(date: LocalDate): Boolean {
        val start = startDate
        val end = endDate

        return (start == null || !date.isBefore(start)) && (end == null || !date.isAfter(end))
    }

    /**
     * 주문 금액에 이 쿠폰을 적용했을 때의 할인 금액.
     * - 정률: 원 미만 버림, maximumDiscountAmount가 있으면 그 금액까지
     * - 정액: 주문 금액을 넘지 않음
     * - 주문 금액이 minimumOrderAmount 미만이면 적용할 수 없음
     */
    fun calculateDiscount(orderAmount: Int): Int {
        require(orderAmount >= 0) { "orderAmount must be greater than or equal to 0: $orderAmount" }
        minimumOrderAmount?.let {
            require(orderAmount >= it) { "orderAmount must be at least $it: $orderAmount" }
        }

        val percent = discountPercent
        val amount = discountAmount
        val discount = when {
            percent != null -> {
                val byPercent = (orderAmount.toLong() * percent / 100).toInt()
                maximumDiscountAmount?.let { minOf(byPercent, it) } ?: byPercent
            }
            amount != null -> amount
            else -> error("coupon has neither discountPercent nor discountAmount")
        }

        return minOf(discount, orderAmount)
    }
}