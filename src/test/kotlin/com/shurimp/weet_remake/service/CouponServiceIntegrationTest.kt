package com.shurimp.weet_remake.service

import com.shurimp.weet_remake.TestcontainersConfiguration
import com.shurimp.weet_remake.common.AlreadyIssuedException
import com.shurimp.weet_remake.common.NotFoundException
import com.shurimp.weet_remake.domain.Coupon
import com.shurimp.weet_remake.domain.Member
import com.shurimp.weet_remake.domain.MemberCouponState
import com.shurimp.weet_remake.domain.MemberRole
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertFailsWith

@Import(TestcontainersConfiguration::class)
@SpringBootTest
class CouponServiceIntegrationTest @Autowired constructor(
    private val couponService: CouponService,
    private val em: EntityManager,
    private val transactionTemplate: TransactionTemplate,
    private val jdbcTemplate: JdbcTemplate,
) {

    private val today = LocalDate.now(ZoneId.of("Asia/Seoul"))

    @AfterEach
    fun cleanUp() {
        jdbcTemplate.execute(
            "TRUNCATE payment, reservation, orders, member_coupon, coupon, pt_class, trainer, member RESTART IDENTITY CASCADE"
        )
    }

    // ---------------------------------------------------------------- fixtures

    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() }!!

    private fun saveMember(): Long = tx {
        Member(
            email = "${UUID.randomUUID()}@test.com",
            name = "회원",
            role = MemberRole.MEMBER,
            password = "password",
        ).also { em.persist(it) }.id!!
    }

    private fun saveCoupon(startDate: LocalDate? = null, endDate: LocalDate? = null): Long = tx {
        Coupon(name = "5000원 할인", discountAmount = 5000, startDate = startDate, endDate = endDate)
            .also { em.persist(it) }.id!!
    }

    private fun issuedCount(memberId: Long, couponId: Long): Int =
        jdbcTemplate.queryForObject(
            "select count(*) from member_coupon where member_id = ? and coupon_id = ?",
            Int::class.java, memberId, couponId,
        )!!

    private fun runConcurrently(n: Int, task: (Int) -> Unit): List<Result<Unit>> {
        val pool = Executors.newFixedThreadPool(n)
        val ready = CountDownLatch(n)
        val start = CountDownLatch(1)
        try {
            val futures = (0 until n).map { i ->
                pool.submit<Result<Unit>> {
                    ready.countDown()
                    start.await()
                    runCatching { task(i) }
                }
            }
            ready.await()
            start.countDown()
            return futures.map { it.get(60, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
    }

    // ---------------------------------------------------------------- tests

    @Test
    fun `발급하면 미사용 상태의 회원 쿠폰이 생긴다`() {
        val memberId = saveMember()
        val couponId = saveCoupon()

        val memberCouponId = couponService.issue(memberId, couponId)

        val (state, owner) = jdbcTemplate.queryForMap(
            "select state, member_id from member_coupon where id = ?", memberCouponId,
        ).let { it["state"] as String to (it["member_id"] as Number).toLong() }
        assertEquals(MemberCouponState.UNUSED.name, state)
        assertEquals(memberId, owner)
    }

    @Test
    fun `사용 기간 마지막 날까지는 발급할 수 있다`() {
        val memberId = saveMember()
        val couponId = saveCoupon(startDate = today, endDate = today)

        couponService.issue(memberId, couponId)

        assertEquals(1, issuedCount(memberId, couponId))
    }

    @Test
    fun `같은 쿠폰을 두 번 받을 수 없다`() {
        val memberId = saveMember()
        val couponId = saveCoupon()
        couponService.issue(memberId, couponId)

        assertFailsWith<AlreadyIssuedException> { couponService.issue(memberId, couponId) }
        assertEquals(1, issuedCount(memberId, couponId))
    }

    @Test
    fun `다른 회원은 같은 쿠폰을 각자 받을 수 있다`() {
        val couponId = saveCoupon()
        val a = saveMember()
        val b = saveMember()

        couponService.issue(a, couponId)
        couponService.issue(b, couponId)

        assertEquals(1, issuedCount(a, couponId))
        assertEquals(1, issuedCount(b, couponId))
    }

    @Test
    fun `기간이 지난 쿠폰은 발급하지 않는다`() {
        val memberId = saveMember()
        val couponId = saveCoupon(endDate = today.minusDays(1))

        assertFailsWith<IllegalStateException> { couponService.issue(memberId, couponId) }
        assertEquals(0, issuedCount(memberId, couponId))
    }

    @Test
    fun `아직 시작하지 않은 쿠폰은 발급하지 않는다`() {
        val memberId = saveMember()
        val couponId = saveCoupon(startDate = today.plusDays(1))

        assertFailsWith<IllegalStateException> { couponService.issue(memberId, couponId) }
        assertEquals(0, issuedCount(memberId, couponId))
    }

    @Test
    fun `없는 쿠폰이나 회원이면 NotFound`() {
        val memberId = saveMember()
        val couponId = saveCoupon()

        assertFailsWith<NotFoundException> { couponService.issue(memberId, 9999L) }
        assertFailsWith<NotFoundException> { couponService.issue(9999L, couponId) }
    }

    @Test
    fun `같은 회원이 동시에 여러 번 요청해도 한 장만 발급된다`() {
        val memberId = saveMember()
        val couponId = saveCoupon()

        val results = runConcurrently(10) { couponService.issue(memberId, couponId) }

        assertEquals(1, results.count { it.isSuccess })
        // exists 확인에서 걸리거나, 둘 다 통과했으면 uk_member_coupon에서 걸린다
        assertTrue(results.filter { it.isFailure }.all {
            val e = it.exceptionOrNull()
            e is AlreadyIssuedException || e is DataIntegrityViolationException
        })
        assertEquals(1, issuedCount(memberId, couponId))
    }
}
