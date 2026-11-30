package com.shurimp.weet_remake.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import java.time.Instant
import java.time.LocalDate

@Entity
@Table(name = "member_coupon")
class MemberCoupon(
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", nullable = false)
    val member: Member,

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "coupon_id", nullable = false)
    val coupon: Coupon,
) {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null

    @Column(nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    var state: MemberCouponState = MemberCouponState.UNUSED
        protected set

    @Column(nullable = false, updatable = false)
    val createdAt: Instant = Instant.now()

    var usedAt: Instant? = null
        protected set

    fun reserve(today: LocalDate) {
        check(state == MemberCouponState.UNUSED) { "only unused coupon can be reserved: $state" }
        check(coupon.isUsable(today)) { "coupon is not usable on $today" }

        state = MemberCouponState.RESERVED
    }

    fun use() {
        check(state == MemberCouponState.RESERVED) { "only reserved coupon can be used: $state" }

        state = MemberCouponState.USED
        usedAt = Instant.now()
    }

    /** 주문 실패, 만료 시 선점 해제 */
    fun release() {
        check(state == MemberCouponState.RESERVED) { "only reserved coupon can be released: $state" }

        state = MemberCouponState.UNUSED
    }

    /** 환불 */
    fun restore() {
        check(state == MemberCouponState.USED) { "only used coupon can be restored: $state" }

        state = MemberCouponState.UNUSED
        usedAt = null
    }
}