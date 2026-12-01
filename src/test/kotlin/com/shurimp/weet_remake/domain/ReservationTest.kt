package com.shurimp.weet_remake.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import kotlin.test.assertFailsWith

class ReservationTest {

    private val member = Member(
        email = "member@test.com",
        name = "회원",
        role = MemberRole.MEMBER,
        password = "password",
    )

    private val trainer = Trainer(
        member = Member(
            email = "trainer@test.com",
            name = "김철수",
            role = MemberRole.TRAINER,
            password = "password",
        )
    )

    private val start = LocalDate.of(2026, 12, 1)
    private val end = LocalDate.of(2026, 12, 31)

    private fun periodClass() = PtClass(
        trainer = trainer,
        type = PtClassType.PERIOD,
        title = "기간제 PT",
        startDate = start,
        endDate = end,
        amount = 300000,
        capacity = 10,
    )

    private fun countClass(count: Int = 3) = PtClass(
        trainer = trainer,
        type = PtClassType.COUNT,
        title = "횟수제 PT",
        count = count,
        amount = 100000,
        capacity = 10,
    )

    private val orderedAt = Instant.parse("2026-11-15T01:00:00Z")

    private fun pendingOrder(ptClass: PtClass) = Orders(
        orderNo = "order-0001",
        member = member,
        ptClass = ptClass,
        orderedAt = orderedAt,
    )

    private fun paidOrder(ptClass: PtClass) = pendingOrder(ptClass).apply { confirm(orderedAt); pay() }

    private fun reservation(ptClass: PtClass) = Reservation(order = paidOrder(ptClass))

    @Nested
    inner class 생성 {

        @Test
        fun `결제 완료된 주문으로 예약하면 회원과 클래스를 주문에서 가져온다`() {
            val ptClass = countClass()
            val order = paidOrder(ptClass)

            val reservation = Reservation(order = order)

            assertEquals(ReservationState.ACTIVE, reservation.state)
            assertEquals(member, reservation.member)
            assertEquals(ptClass, reservation.ptClass)
        }

        @Test
        fun `기간제 예약은 클래스 기간을 복사하고 횟수가 없다`() {
            val reservation = reservation(periodClass())

            assertEquals(start, reservation.startDate)
            assertEquals(end, reservation.endDate)
            assertNull(reservation.totalCount)
            assertNull(reservation.remainingCount)
        }

        @Test
        fun `횟수제 예약은 클래스 횟수를 복사하고 기간이 없다`() {
            val reservation = reservation(countClass(count = 3))

            assertEquals(3, reservation.totalCount)
            assertEquals(3, reservation.remainingCount)
            assertNull(reservation.startDate)
            assertNull(reservation.endDate)
        }

        @Test
        fun `예약 후 클래스 정보가 바뀌어도 예약 기간은 그대로다`() {
            val ptClass = periodClass()
            val reservation = reservation(ptClass)

            ptClass.updateInfo(
                type = PtClassType.PERIOD,
                title = ptClass.title,
                description = null,
                startDate = start.plusDays(7),
                endDate = end.plusDays(7),
                count = null,
                amount = ptClass.amount,
                capacity = ptClass.capacity,
            )

            assertEquals(start, reservation.startDate)
            assertEquals(end, reservation.endDate)
        }

        @Test
        fun `결제 완료되지 않은 주문으로는 예약할 수 없다`() {
            assertFailsWith<IllegalStateException> { Reservation(order = pendingOrder(countClass())) }
            assertFailsWith<IllegalStateException> {
                Reservation(order = pendingOrder(countClass()).apply { confirm(orderedAt) })
            }
        }

        @Test
        fun `예약을 만들어도 자리는 다시 잡지 않는다`() {
            val ptClass = countClass()
            reservation(ptClass)

            assertEquals(1, ptClass.reservedCount)
        }
    }

    @Nested
    inner class 횟수_사용 {

        @Test
        fun `한 번 사용하면 남은 횟수가 줄어든다`() {
            val reservation = reservation(countClass(count = 3))
            reservation.useCount()

            assertEquals(2, reservation.remainingCount)
            assertEquals(ReservationState.ACTIVE, reservation.state)
        }

        @Test
        fun `마지막 횟수를 사용하면 완료되고 자리를 돌려준다`() {
            val ptClass = countClass(count = 2)
            val reservation = reservation(ptClass)

            reservation.useCount()
            assertEquals(1, ptClass.reservedCount)

            reservation.useCount()
            assertEquals(0, reservation.remainingCount)
            assertEquals(ReservationState.COMPLETED, reservation.state)
            assertEquals(0, ptClass.reservedCount)
        }

        @Test
        fun `완료된 예약은 더 사용할 수 없다`() {
            val reservation = reservation(countClass(count = 1)).apply { useCount() }

            assertFailsWith<IllegalStateException> { reservation.useCount() }
            assertEquals(0, reservation.remainingCount)
        }

        @Test
        fun `기간제 예약은 횟수를 사용할 수 없다`() {
            assertFailsWith<IllegalStateException> { reservation(periodClass()).useCount() }
        }

        @Test
        fun `취소된 예약은 사용할 수 없다`() {
            val reservation = reservation(countClass()).apply { cancel() }

            assertFailsWith<IllegalStateException> { reservation.useCount() }
        }
    }

    @Nested
    inner class 취소 {

        @Test
        fun `수강 중인 예약을 취소하면 자리를 돌려준다`() {
            val ptClass = countClass()
            val reservation = reservation(ptClass)

            reservation.cancel()

            assertEquals(ReservationState.CANCELED, reservation.state)
            assertEquals(0, ptClass.reservedCount)
        }

        @Test
        fun `모집 마감된 클래스의 예약도 취소할 수 있다`() {
            val ptClass = countClass()
            val reservation = reservation(ptClass)
            ptClass.close()

            reservation.cancel()

            assertEquals(ReservationState.CANCELED, reservation.state)
            assertEquals(0, ptClass.reservedCount)
        }

        @Test
        fun `이미 취소된 예약은 다시 취소할 수 없다`() {
            val ptClass = countClass()
            val reservation = reservation(ptClass).apply { cancel() }

            assertFailsWith<IllegalStateException> { reservation.cancel() }
            assertEquals(0, ptClass.reservedCount)
        }

        @Test
        fun `완료된 예약은 취소할 수 없다`() {
            val reservation = reservation(countClass(count = 1)).apply { useCount() }

            assertFailsWith<IllegalStateException> { reservation.cancel() }
        }
    }

    @Nested
    inner class 환불_흐름 {

        @Test
        fun `환불하면 예약 취소와 주문 환불로 자리가 한 번만 돌아온다`() {
            val ptClass = countClass()
            val order = paidOrder(ptClass)
            val reservation = Reservation(order = order)

            order.startRefund()
            reservation.cancel()
            order.refund()

            assertEquals(0, ptClass.reservedCount)
            assertEquals(OrdersState.REFUNDED, order.state)
        }
    }

    @Nested
    inner class 환불_가능_여부 {

        private val beforeStart = start.minusDays(1)

        @Test
        fun `한 번도 쓰지 않은 횟수제 예약은 환불할 수 있다`() {
            reservation(countClass(count = 3)).checkRefundable(beforeStart)
        }

        @Test
        fun `한 번이라도 쓴 횟수제 예약은 환불할 수 없다`() {
            val reservation = reservation(countClass(count = 3)).apply { useCount() }

            assertFailsWith<IllegalStateException> { reservation.checkRefundable(beforeStart) }
        }

        @Test
        fun `시작일 전의 기간제 예약은 환불할 수 있다`() {
            reservation(periodClass()).checkRefundable(beforeStart)
        }

        @Test
        fun `시작일 당일부터는 기간제 예약을 환불할 수 없다`() {
            val reservation = reservation(periodClass())

            assertFailsWith<IllegalStateException> { reservation.checkRefundable(start) }
            assertFailsWith<IllegalStateException> { reservation.checkRefundable(start.plusDays(1)) }
        }

        @Test
        fun `취소되거나 완료된 예약은 환불할 수 없다`() {
            assertFailsWith<IllegalStateException> {
                reservation(countClass()).apply { cancel() }.checkRefundable(beforeStart)
            }
            assertFailsWith<IllegalStateException> {
                reservation(countClass(count = 1)).apply { useCount() }.checkRefundable(beforeStart)
            }
        }
    }

    @Nested
    inner class 환불_중_사용 {

        @Test
        fun `주문이 환불 중이면 횟수를 사용할 수 없다`() {
            val order = paidOrder(countClass(count = 3))
            val reservation = Reservation(order = order)
            order.startRefund()

            assertFailsWith<IllegalStateException> { reservation.useCount() }
            assertEquals(3, reservation.remainingCount)
        }

        @Test
        fun `환불이 거절되어 되돌려지면 다시 사용할 수 있다`() {
            val order = paidOrder(countClass(count = 3))
            val reservation = Reservation(order = order)
            order.startRefund()
            order.cancelRefund()

            reservation.useCount()

            assertEquals(2, reservation.remainingCount)
        }
    }
}
