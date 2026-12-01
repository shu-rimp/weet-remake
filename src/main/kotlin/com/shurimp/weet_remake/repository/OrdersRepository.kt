package com.shurimp.weet_remake.repository

import com.shurimp.weet_remake.domain.Orders
import com.shurimp.weet_remake.domain.OrdersState
import com.shurimp.weet_remake.payment.RecoveryTarget
import com.shurimp.weet_remake.service.ExpirationTarget
import com.shurimp.weet_remake.service.MyOrderRow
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

    /** 내 결제 내역: 결제를 시도한 주문만. 사용자가 결제창을 닫아 취소한 주문은 뺀다 (ix_orders_member 사용) */
    @Query("""
        select new com.shurimp.weet_remake.service.MyOrderRow(
            o.orderNo, c.title, c.type, o.originalAmount, o.discountAmount, o.totalAmount,
            o.state, o.orderedAt, p.paidAt, p.canceledAt
        )
        from Orders o
        join o.ptClass c
        left join Payment p on p.order = o
        where o.member.id = :memberId and o.state in :states
        and (o.failReason is null or o.failReason <> '${Orders.USER_CANCEL}')
        order by o.orderedAt desc
    """)
    fun findMyOrders(memberId: Long, states: Collection<OrdersState>, pageable: Pageable): List<MyOrderRow>

    @Query("""
        select new com.shurimp.weet_remake.service.ExpirationTarget(o.id, o.ptClass.id, mc.id)
        from Orders o
        left join o.memberCoupon mc
        where o.orderNo = :orderNo
        and o.member.id = :memberId
    """)
    fun findCancelTarget(orderNo: String, memberId: Long): ExpirationTarget?
}