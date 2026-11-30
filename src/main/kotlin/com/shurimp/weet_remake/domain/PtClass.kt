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
@Table(name = "pt_class")
class PtClass(
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "trainer_id", nullable = false)
    val trainer: Trainer,
    type: PtClassType,
    title: String,
    description: String? = null,
    startDate: LocalDate? = null,
    endDate: LocalDate? = null,
    count: Int? = null,
    amount: Int,
    capacity: Int,
    state: PtClassState = PtClassState.RECRUITING,
) {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var type: PtClassType = type
        protected set

    @Column(nullable = false, length = 100)
    var title: String = title
        protected set

    @Column(length = 2000)
    var description: String? = description
        protected set

    var startDate: LocalDate? = startDate
        protected set

    var endDate: LocalDate? = endDate
        protected set

    var count: Int? = count
        protected set

    @Column(nullable = false)
    var amount: Int = amount
        protected set

    @Column(nullable = false)
    var capacity: Int = capacity
        protected set

    @Column(nullable = false)
    var reservedCount: Int = 0
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var state: PtClassState = state
        protected set

    @Column(nullable = false, updatable = false)
    val createdAt: Instant = Instant.now()

    init {
        validate(type, startDate, endDate, count, amount, capacity)
    }

    fun updateInfo(
        type: PtClassType,
        title: String,
        description: String?,
        startDate: LocalDate?,
        endDate: LocalDate?,
        count: Int?,
        amount: Int,
        capacity: Int,
    ) {
        validate(type, startDate, endDate, count, amount, capacity)

        this.type = type
        this.title = title
        this.description = description
        this.startDate = startDate
        this.endDate = endDate
        this.count = count
        this.amount = amount
        this.capacity = capacity
    }

    fun close() {
        check(state == PtClassState.RECRUITING) { "already closed" }

        this.state = PtClassState.CLOSED
    }

    fun reserve() {
        check(state == PtClassState.RECRUITING) { "only recruiting class can be reserved: $state" }
        check(reservedCount < capacity) { "class is full: $capacity" }

        reservedCount++
    }

    fun release() {
        check(reservedCount > 0) { "no one reserved: $reservedCount" }

        reservedCount--
    }

    private fun validate(
        type: PtClassType,
        startDate: LocalDate?,
        endDate: LocalDate?,
        count: Int?,
        amount: Int,
        capacity: Int,
    ) {
        when (type) {
            PtClassType.PERIOD -> {
                val start = requireNotNull(startDate) { "start date is required" }
                val end = requireNotNull(endDate) { "end date is required" }
                require(!start.isAfter(end)) { "startDate must not be after endDate" }
            }
            PtClassType.COUNT -> {
                require((count ?: 0) > 0) { "count must be > 0" }
            }
        }

        require(amount >= 0) { "amount must be >= 0" }
        require(capacity > 0) { "capacity must be > 0" }
        require(reservedCount in 0..capacity) { "reservedCount must be between 0 and $capacity" }
    }
}