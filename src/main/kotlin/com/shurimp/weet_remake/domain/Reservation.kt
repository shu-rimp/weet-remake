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
import jakarta.persistence.OneToOne
import jakarta.persistence.Table
import java.time.LocalDate

@Entity
@Table(name = "reservation")
class Reservation(
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false, unique = true)
    val order: Orders,
) {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    val member: Member = order.member

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "pt_class_id", nullable = false)
    val ptClass: PtClass = order.ptClass

    val startDate: LocalDate? = ptClass.startDate

    val endDate: LocalDate? = ptClass.endDate

    val totalCount: Int? = ptClass.count

    var remainingCount: Int? = totalCount
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    var state: ReservationState = ReservationState.ACTIVE
        protected set

    init {
        check(order.state == OrdersState.PAID) { "order must be paid before reservation: ${order.state}" }
    }

    fun useCount() {
        check(order.state == OrdersState.PAID) { "order is not paid: ${order.state}" }
        check(state == ReservationState.ACTIVE) { "only active reservation can be used: $state" }
        val remaining = checkNotNull(remainingCount) { "only count type reservation allowed" }
        check(remaining > 0) { "no remaining count" }

        remainingCount = remaining - 1

        if (remainingCount == 0) {
            state = ReservationState.COMPLETED
            ptClass.release()
        }
    }

    fun cancel() {
        check(state == ReservationState.ACTIVE) { "only active reservation can be canceled: $state" }
        state = ReservationState.CANCELED
        ptClass.release()
    }

    fun checkRefundable(today: LocalDate) {
        check(state == ReservationState.ACTIVE) { "only active reservation can be refunded: $state" }
        totalCount?.let {
            check(remainingCount == it) { "used reservation cannot be refunded" }
        }
        startDate?.let {
            check(today.isBefore(it)) { "started reservation cannot be refunded: $it" }
        }
    }
}