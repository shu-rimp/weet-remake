package com.shurimp.weet_remake.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToOne
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "payment")
class Payment(
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false, unique = true)
    val order: Orders,

    /** 토스 paymentKey */
    @Column(nullable = false, unique = true, length = 200)
    val paymentKey: String,

    @Column(nullable = false)
    val amount: Int,

    /** 토스 method(결제수단) */
    @Column(length = 50)
    val method: String? = null,

    /** 토스 approvedAt */
    @Column(nullable = false, updatable = false)
    val paidAt: Instant,

    /** 토스 status 값 그대로 */
    state: String,
) {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null

    @Column(nullable = false, length = 30)
    var state: String = state
        protected set

    var canceledAt: Instant? = null
        protected set

    @Column(length = 200)
    var cancelReason: String? = null
        protected set

    init {
        require(paymentKey.isNotBlank()) { "payment key must not be blank" }
        require(amount == order.totalAmount) { "amount must be equal to order.totalAmount: $amount != ${order.totalAmount}" }
        check(order.state == OrdersState.PAID) { "order must be paid before saving payment: ${order.state}" }
        require(state == DONE) { "only DONE payment can be saved: $state" }
    }

    /** 토스 환불 API 응답으로 기록 */
    fun cancel(tossStatus: String, canceledAt: Instant, reason: String) {
        check(this.canceledAt == null) { "payment already canceled" }
        require(!canceledAt.isBefore(paidAt)) { "canceledAt must not be before paidAt: $paidAt" }
        check(order.state == OrdersState.REFUNDING) { "order must be refunding: ${order.state}" }
        require(tossStatus == CANCELED) { "only CANCELED state is allowed: $tossStatus" }
        validateCancelReason(reason)

        this.state = tossStatus
        this.canceledAt = canceledAt
        this.cancelReason = reason
    }

    companion object {
        private const val DONE = "DONE"
        private const val CANCELED = "CANCELED"

        fun validateCancelReason(reason: String) {
            require(reason.isNotBlank()) { "reason must not be blank" }
            require(reason.length <= 200) { "reason must be at most 200 characters: ${reason.length}" }
        }
    }
}