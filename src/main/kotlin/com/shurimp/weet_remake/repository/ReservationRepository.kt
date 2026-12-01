package com.shurimp.weet_remake.repository

import com.shurimp.weet_remake.domain.Reservation
import com.shurimp.weet_remake.domain.ReservationState
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query

interface ReservationRepository : JpaRepository<Reservation, Long> {

    fun existsByMemberIdAndPtClassIdAndState(memberId: Long, ptClassId: Long, state: ReservationState): Boolean

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Reservation r where r.order.id = :orderId")
    fun findByOrderIdForUpdate(orderId: Long): Reservation?
}