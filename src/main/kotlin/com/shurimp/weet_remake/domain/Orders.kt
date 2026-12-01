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
import java.time.Duration
import java.time.Instant

@Entity
@Table(name = "orders")
class Orders(
    @Column(nullable = false, length = 64, unique = true)
    val orderNo: String,

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    val member: Member,

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "pt_class_id", nullable = false)
    val ptClass: PtClass,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_coupon_id")
    val memberCoupon: MemberCoupon? = null,

    @Column(nullable = false, updatable = false)
    val orderedAt: Instant = Instant.now(),
) {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null

    /** 정가: 주문 시점의 클래스 금액 */
    @Column(nullable = false)
    val originalAmount: Int = ptClass.amount

    /** 할인 금액: 주문 시점에 쿠폰으로 계산해 저장 */
    @Column(nullable = false)
    val discountAmount: Int = memberCoupon?.coupon?.calculateDiscount(originalAmount) ?: 0

    /** 최종 결제 금액 */
    @Column(nullable = false)
    val totalAmount: Int = originalAmount - discountAmount

    @Column(nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    var state: OrdersState = OrdersState.PENDING
        protected set

    @Column(nullable = false, updatable = false)
    val expiresAt: Instant = orderedAt.plus(EXPIRATION)

    var updatedAt: Instant? = null
        protected set

    @Column(length = 500)
    var failReason: String? = null
        protected set

    init {
        require(ORDER_NO_PATTERN.matches(orderNo)) { "orderNo must be 6~64 chars of [A-Za-z0-9_-]: $orderNo" }

        memberCoupon?.let {
            check(it.state == MemberCouponState.RESERVED) { "coupon must be reserved before ordering: ${it.state}" }
            require(it.member.id == member.id) { "coupon does not belong to the member" }
        }

        ptClass.reserve()
    }

    /** 결제 승인 요청 직전 */
    fun confirm(now: Instant) {
        check(state == OrdersState.PENDING) { "only pending order can be confirmed: $state" }
        check(now.isBefore(expiresAt)) { "order already expired: $expiresAt" }
        
        changeState(OrdersState.CONFIRMING)
    }

    /** 결제 승인 성공 */
    fun pay() {
        check(state == OrdersState.CONFIRMING) { "only confirming order can be paid: $state" }

        memberCoupon?.use()
        changeState(OrdersState.PAID)
    }

    /** 결제 실패 */
    fun fail(reason: String) {
        check(state == OrdersState.PENDING || state == OrdersState.CONFIRMING) { "order cannot fail: $state" }

        memberCoupon?.release()
        ptClass.release()
        failReason = reason

        changeState(OrdersState.FAILED)
    }

    /** 만료 스케줄러 */
    fun expire(now: Instant) {
        check(state == OrdersState.PENDING) { "only pending order can expire: $state" }
        check(!now.isBefore(expiresAt)) { "order is not expired yet: $expiresAt" }

        memberCoupon?.release()
        ptClass.release()

        changeState(OrdersState.EXPIRED)
    }

    /** 환불 */
    fun startRefund() {
        check(state == OrdersState.PAID) { "only paid order can be refunded: $state" }

        changeState(OrdersState.REFUNDING)
    }

    fun refund() {
        check(state == OrdersState.REFUNDING) { "only refunding order can be refunded: $state" }

        memberCoupon?.restore()
        changeState(OrdersState.REFUNDED)
    }

    /** 취소 요청을 거절했을 때 */
    fun cancelRefund() {
        check(state == OrdersState.REFUNDING) { "only refunding order can be reverted: $state" }

        changeState(OrdersState.PAID)
    }

    private fun changeState(nextState: OrdersState) {
        state = nextState
        updatedAt = Instant.now()
    }

    companion object {
        /** 결제창을 닫아 사용자가 취소한 주문의 실패 사유. 결제를 시도하지 않은 주문이라 내역에서 뺀다 */
        const val USER_CANCEL = "USER_CANCEL"

        /** 토스 카드 결제 최소 금액 (BELOW_MINIMUM_AMOUNT: 신용카드는 100원 이상). 쿠폰을 써도 이 아래로는 결제할 수 없다 */
        const val MINIMUM_PAYMENT_AMOUNT = 100

        private val ORDER_NO_PATTERN = Regex("[A-Za-z0-9_-]{6,64}")
        private val EXPIRATION = Duration.ofMinutes(15)
    }
}