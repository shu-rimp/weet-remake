package com.shurimp.weet_remake.repository

import com.shurimp.weet_remake.TestcontainersConfiguration
import com.shurimp.weet_remake.domain.Member
import com.shurimp.weet_remake.domain.MemberRole
import com.shurimp.weet_remake.domain.PtClass
import com.shurimp.weet_remake.domain.PtClassState
import com.shurimp.weet_remake.domain.PtClassType
import com.shurimp.weet_remake.domain.Trainer
import com.shurimp.weet_remake.service.PtClassSearchCondition
import com.shurimp.weet_remake.service.PtClassSummary
import jakarta.persistence.EntityManager
import jakarta.persistence.EntityManagerFactory
import org.hibernate.SessionFactory
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.data.domain.PageRequest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDate
import java.util.UUID

@Import(TestcontainersConfiguration::class)
@SpringBootTest
class PtClassQueryRepositoryTest @Autowired constructor(
    private val repository: PtClassQueryRepository,
    private val em: EntityManager,
    emf: EntityManagerFactory,
    private val transactionTemplate: TransactionTemplate,
    private val jdbcTemplate: JdbcTemplate,
) {
    private val statistics = emf.unwrap(SessionFactory::class.java).statistics

    /** 빈 DB에서 시작한다: V2 시드 클래스가 목록 결과에 섞이지 않게 테스트 전에도 비운다 */
    @BeforeEach
    @AfterEach
    fun cleanUp() {
        statistics.isStatisticsEnabled = false
        jdbcTemplate.execute(
            "TRUNCATE payment, reservation, orders, member_coupon, coupon, pt_class, trainer, member RESTART IDENTITY CASCADE"
        )
    }

    // ---------------------------------------------------------------- fixtures

    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() }!!

    private fun saveTrainer(name: String): Long = tx {
        val member = Member(
            email = "${UUID.randomUUID()}@test.com",
            name = name,
            role = MemberRole.TRAINER,
            password = "password",
        ).also { em.persist(it) }
        Trainer(member = member).also { em.persist(it) }.memberId!!
    }

    /** 만든 순서대로 id와 createdAt이 커진다 → 목록에서는 나중에 만든 것이 먼저 */
    private fun saveClass(
        trainerId: Long,
        title: String,
        type: PtClassType = PtClassType.COUNT,
        state: PtClassState = PtClassState.RECRUITING,
    ): Long = tx {
        val trainer = em.find(Trainer::class.java, trainerId)
        when (type) {
            PtClassType.COUNT -> PtClass(
                trainer = trainer, type = type, title = title,
                count = 10, amount = 100000, capacity = 5, state = state,
            )
            PtClassType.PERIOD -> PtClass(
                trainer = trainer, type = type, title = title,
                startDate = LocalDate.of(2027, 1, 1), endDate = LocalDate.of(2027, 1, 31),
                amount = 200000, capacity = 8, state = state,
            )
        }.also { em.persist(it) }.id!!
    }

    private fun search(
        type: PtClassType? = null,
        recruitingOnly: Boolean = false,
        page: Int = 0,
        size: Int = 20,
    ) = repository.search(PtClassSearchCondition(type, recruitingOnly), PageRequest.of(page, size))

    private fun countQueries(block: () -> Unit): Long {
        statistics.clear()
        statistics.isStatisticsEnabled = true
        block()
        return statistics.queryExecutionCount
    }

    // ---------------------------------------------------------------- tests

    @Test
    fun `요약 필드가 엔티티 값과 트레이너 이름으로 채워진다`() {
        val trainerId = saveTrainer("김하늘")
        val id = saveClass(trainerId, "기간제 PT", type = PtClassType.PERIOD)

        val summary = search().content.single()

        assertEquals(
            PtClassSummary(
                id = id, title = "기간제 PT", type = PtClassType.PERIOD, trainerName = "김하늘",
                amount = 200000, capacity = 8, reservedCount = 0, state = PtClassState.RECRUITING,
                startDate = LocalDate.of(2027, 1, 1), endDate = LocalDate.of(2027, 1, 31), count = null,
            ),
            summary,
        )
    }

    @Test
    fun `조건이 없으면 전체를 최신순으로`() {
        val t = saveTrainer("트레이너")
        val a = saveClass(t, "A")
        val b = saveClass(t, "B", type = PtClassType.PERIOD)
        val c = saveClass(t, "C", state = PtClassState.CLOSED)

        assertEquals(listOf(c, b, a), search().content.map { it.id })
    }

    @Test
    fun `타입 조건`() {
        val t = saveTrainer("트레이너")
        val count1 = saveClass(t, "횟수1")
        saveClass(t, "기간1", type = PtClassType.PERIOD)
        val count2 = saveClass(t, "횟수2", state = PtClassState.CLOSED)

        val page = search(type = PtClassType.COUNT)

        assertEquals(listOf(count2, count1), page.content.map { it.id })
        assertEquals(2, page.totalElements)
    }

    @Test
    fun `모집 중 조건`() {
        val t = saveTrainer("트레이너")
        val open = saveClass(t, "모집 중")
        saveClass(t, "마감", state = PtClassState.CLOSED)

        assertEquals(listOf(open), search(recruitingOnly = true).content.map { it.id })
    }

    @Test
    fun `두 조건을 함께`() {
        val t = saveTrainer("트레이너")
        saveClass(t, "횟수 모집")
        val target = saveClass(t, "기간 모집", type = PtClassType.PERIOD)
        saveClass(t, "기간 마감", type = PtClassType.PERIOD, state = PtClassState.CLOSED)

        assertEquals(listOf(target), search(type = PtClassType.PERIOD, recruitingOnly = true).content.map { it.id })
    }

    @Test
    fun `페이징 - 페이지마다 이어지고 전체 개수는 조건 기준`() {
        val t = saveTrainer("트레이너")
        val ids = (1..5).map { saveClass(t, "클래스$it") }.reversed()   // 최신순
        saveClass(t, "마감", state = PtClassState.CLOSED)

        val first = search(recruitingOnly = true, page = 0, size = 2)
        val second = search(recruitingOnly = true, page = 1, size = 2)
        val last = search(recruitingOnly = true, page = 2, size = 2)

        assertEquals(ids.subList(0, 2), first.content.map { it.id })
        assertEquals(ids.subList(2, 4), second.content.map { it.id })
        assertEquals(ids.subList(4, 5), last.content.map { it.id })
        listOf(first, second, last).forEach {
            assertEquals(5, it.totalElements)
            assertEquals(3, it.totalPages)
        }
    }

    @Test
    fun `첫 페이지가 다 차지 않으면 count 쿼리를 생략한다`() {
        val t = saveTrainer("트레이너")
        repeat(3) { saveClass(t, "클래스$it") }

        var total = -1L
        val queries = countQueries { total = search(page = 0, size = 10).totalElements }

        assertEquals(1, queries)   // 목록 쿼리만
        assertEquals(3, total)
    }

    @Test
    fun `첫 페이지가 꽉 차면 count 쿼리로 전체 개수를 구한다`() {
        val t = saveTrainer("트레이너")
        repeat(3) { saveClass(t, "클래스$it") }

        var total = -1L
        val queries = countQueries { total = search(page = 0, size = 2).totalElements }

        assertEquals(2, queries)   // 목록 + count
        assertEquals(3, total)
    }
}
