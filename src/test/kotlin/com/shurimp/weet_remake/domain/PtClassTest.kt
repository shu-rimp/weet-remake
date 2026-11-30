package com.shurimp.weet_remake.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.test.assertFailsWith

class PtClassTest {

    private val trainer = Trainer(
        member = Member(
            email = "example@test.com",
            name = "김철수",
            role = MemberRole.TRAINER,
            password = "password",
        )
    )

    private fun periodClass(
        startDate: LocalDate? = LocalDate.of(2026, 11, 3),
        endDate: LocalDate? = LocalDate.of(2026, 11, 30),
        amount: Int = 100000,
        capacity: Int = 10,
    ) = PtClass(
        trainer = trainer,
        type = PtClassType.PERIOD,
        title = "기간제 PT",
        startDate = startDate,
        endDate = endDate,
        amount = amount,
        capacity = capacity,
    )

    private fun countClass(
        count: Int? = 10,
    ) = PtClass(
        trainer = trainer,
        type = PtClassType.COUNT,
        title = "횟수제 PT",
        count = count,
        amount = 100000,
        capacity = 10,
    )

    @Nested
    inner class 생성 {

        @Test
        fun `시작일과 종료일이 같은 하루짜리 기간제 클래스를 만들 수 있다`() {
            val day = LocalDate.of(2026, 11, 30)

            val ptClass = periodClass(startDate = day, endDate = day)

            assertEquals(day, ptClass.endDate)
        }

        @Test
        fun `기간제 클래스는 종료일이 시작일보다 앞서면 만들 수 없다`() {
            assertFailsWith<IllegalArgumentException> {
                periodClass(
                    startDate = LocalDate.of(2026, 11, 30),
                    endDate = LocalDate.of(2026, 11, 3),
                )
            }
        }

        @Test
        fun `기간제 클래스는 시작일이 없으면 만들 수 없다`() {
            assertFailsWith<IllegalArgumentException> { periodClass(startDate = null) }
        }

        @Test
        fun `횟수제 클래스는 count가 없거나 0 이하면 만들 수 없다`() {
            assertFailsWith<IllegalArgumentException> { countClass(count = null) }
            assertFailsWith<IllegalArgumentException> { countClass(count = 0) }
        }

        @Test
        fun `무료 클래스를 만들 수 있다`() {
            assertEquals(0, periodClass(amount = 0).amount)
        }

        @Test
        fun `새 클래스는 모집 중이고 예약 인원은 0이다`() {
            val ptClass = periodClass()

            assertEquals(PtClassState.RECRUITING, ptClass.state)
            assertEquals(0, ptClass.reservedCount)
        }
    }

    @Nested
    inner class 수정 {

        @Test
        fun `검증에 실패하면 아무 값도 바뀌지 않는다`() {
            val ptClass = periodClass()

            assertFailsWith<IllegalArgumentException> {
                ptClass.updateInfo(
                    type = PtClassType.PERIOD,
                    title = "제목 수정",
                    description = null,
                    startDate = ptClass.startDate,
                    endDate = ptClass.endDate,
                    count = null,
                    amount = 50000,
                    capacity = 0,
                )
            }

            assertEquals("기간제 PT", ptClass.title)
            assertEquals(10, ptClass.capacity)
        }
    }

    @Nested
    inner class 마감 {

        @Test
        fun `모집 중인 클래스를 마감할 수 있다`() {
            val ptClass = periodClass()
            ptClass.close()

            assertEquals(PtClassState.CLOSED, ptClass.state)
        }

        @Test
        fun `이미 마감된 클래스는 다시 마감할 수 없다`() {
            val ptClass = periodClass().apply { close() }

            assertFailsWith<IllegalStateException> { ptClass.close() }
        }
    }

    @Nested
    inner class 정원 {

        private fun fullClass() = periodClass(capacity = 2).apply { reserve(); reserve() }

        @Test
        fun `자리를 잡으면 예약 인원이 늘어난다`() {
            val ptClass = periodClass()
            ptClass.reserve()

            assertEquals(1, ptClass.reservedCount)
        }

        @Test
        fun `정원까지 자리를 잡을 수 있다`() {
            assertEquals(2, fullClass().reservedCount)
        }

        @Test
        fun `정원이 차면 자리를 잡을 수 없다`() {
            val ptClass = fullClass()

            assertFailsWith<IllegalStateException> { ptClass.reserve() }
            assertEquals(2, ptClass.reservedCount)
        }

        @Test
        fun `마감된 클래스는 자리를 잡을 수 없다`() {
            val ptClass = periodClass().apply { close() }

            assertFailsWith<IllegalStateException> { ptClass.reserve() }
        }

        @Test
        fun `자리를 돌려주면 예약 인원이 줄어든다`() {
            val ptClass = fullClass()
            ptClass.release()

            assertEquals(1, ptClass.reservedCount)
        }

        @Test
        fun `마감된 클래스도 자리를 돌려줄 수 있다`() {
            val ptClass = fullClass().apply { close() }
            ptClass.release()

            assertEquals(1, ptClass.reservedCount)
        }

        @Test
        fun `예약 인원이 0이면 자리를 돌려줄 수 없다`() {
            val ptClass = periodClass()

            assertFailsWith<IllegalStateException> { ptClass.release() }
            assertEquals(0, ptClass.reservedCount)
        }
    }
}