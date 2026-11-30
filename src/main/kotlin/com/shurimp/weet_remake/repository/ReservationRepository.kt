package com.shurimp.weet_remake.repository

import com.shurimp.weet_remake.domain.Reservation
import com.shurimp.weet_remake.domain.ReservationState
import org.springframework.data.jpa.repository.JpaRepository

interface ReservationRepository : JpaRepository<Reservation, Long> {

    fun existsByMemberIdAndPtClassIdAndState(memberId: Long, ptClassId: Long, state: ReservationState): Boolean
}