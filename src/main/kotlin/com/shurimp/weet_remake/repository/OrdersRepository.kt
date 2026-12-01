package com.shurimp.weet_remake.repository

import com.shurimp.weet_remake.domain.Orders
import com.shurimp.weet_remake.domain.OrdersState
import com.shurimp.weet_remake.payment.RecoveryTarget
import com.shurimp.weet_remake.service.ExpirationTarget
import jakarta.persistence.LockModeType
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface OrdersRepository : JpaRepository<Orders, Long> {

    fun existsByMemberIdAndPtClassIdAndStateIn(memberId: Long, ptClassId: Long, states: Collection<OrdersState>): Boolean

    @Query("""
        select new
        com.shurimp.weet_remake.service.ExpirationTarget(o.id, o.ptClass.id, mc.id)
        from Orders o
        left join o.memberCoupon mc
        where o.state = :state and o.expiresAt <= :now
        order by o.expiresAt
    """)
    fun findExpirationTargets(state: OrdersState, now: Instant, pageable: Pageable): List<ExpirationTarget>

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Orders o where o.id = :id")
    fun findByIdForUpdate(id:Long): Orders?

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Orders o where o.orderNo = :orderNo")
    fun findByOrderNoForUpdate(orderNo: String): Orders?

    @Query("""
        select new
        com.shurimp.weet_remake.payment.RecoveryTarget(o.id, o.orderNo, o.ptClass.id, mc.id)
        from Orders o
        left join o.memberCoupon mc
        where o.state = :state
        and o.updatedAt <= :before
        order by o.updatedAt
    """)
    fun findRecoveryTargets(state: OrdersState, before: Instant, pageable: Pageable): List<RecoveryTarget>
}