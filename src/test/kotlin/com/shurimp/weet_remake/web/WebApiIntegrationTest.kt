package com.shurimp.weet_remake.web

import com.shurimp.weet_remake.TestcontainersConfiguration
import com.shurimp.weet_remake.domain.Member
import com.shurimp.weet_remake.domain.MemberRole
import com.shurimp.weet_remake.domain.PtClass
import com.shurimp.weet_remake.domain.PtClassType
import com.shurimp.weet_remake.domain.Trainer
import com.shurimp.weet_remake.payment.FakeTossConfig
import com.shurimp.weet_remake.payment.FakeTossPaymentsClient
import com.shurimp.weet_remake.payment.TossConfirmResult
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.util.UUID

@Import(TestcontainersConfiguration::class, FakeTossConfig::class)
@SpringBootTest
@AutoConfigureMockMvc
class WebApiIntegrationTest @Autowired constructor(
    private val mockMvc: MockMvc,
    private val jsonMapper: JsonMapper,
    private val toss: FakeTossPaymentsClient,
    private val em: EntityManager,
    private val transactionTemplate: TransactionTemplate,
    private val jdbcTemplate: JdbcTemplate,
) {

    @BeforeEach
    fun resetToss() = toss.reset()

    @AfterEach
    fun cleanUp() {
        jdbcTemplate.execute(
            "TRUNCATE payment, reservation, orders, member_coupon, coupon, pt_class, trainer, member RESTART IDENTITY CASCADE"
        )
    }

    // ---------------------------------------------------------------- fixtures

    private data class LoggedIn(val memberId: Long, val session: MockHttpSession)

    private fun json(vararg pairs: Pair<String, Any?>): String = jsonMapper.writeValueAsString(mapOf(*pairs))

    private fun ResultActionsDsl.body(): JsonNode =
        jsonMapper.readTree(andReturn().response.getContentAsString(StandardCharsets.UTF_8))

    private fun postJson(url: String, body: String, session: MockHttpSession? = null) = mockMvc.post(url) {
        contentType = MediaType.APPLICATION_JSON
        content = body
        session?.let { this.session = it }
    }

    private fun getWith(url: String, session: MockHttpSession? = null) = mockMvc.get(url) {
        session?.let { this.session = it }
    }

    private fun signup(email: String, password: String = "password123") =
        postJson("/api/auth/signup", json("email" to email, "password" to password, "name" to "회원"))

    private fun login(email: String, password: String = "password123", session: MockHttpSession? = null) =
        postJson("/api/auth/login", json("email" to email, "password" to password), session)

    private fun signupAndLogin(): LoggedIn {
        val email = "${UUID.randomUUID()}@test.com"
        signup(email).andExpect { status { isCreated() } }
        val result = login(email).andExpect { status { isOk() } }.andReturn()
        val id = jsonMapper.readTree(result.response.contentAsString)["id"].asLong()
        return LoggedIn(id, result.request.getSession(false) as MockHttpSession)
    }

    private fun savePtClass(capacity: Int = 10): Long = transactionTemplate.execute {
        val trainerMember = Member(
            email = "${UUID.randomUUID()}@test.com", name = "트레이너", role = MemberRole.TRAINER, password = "x",
        ).also { em.persist(it) }
        val trainer = Trainer(member = trainerMember).also { em.persist(it) }
        PtClass(
            trainer = trainer, type = PtClassType.COUNT, title = "횟수제 PT",
            count = 10, amount = 100000, capacity = capacity,
        ).also { em.persist(it) }.id!!
    }!!

    private fun createOrder(user: LoggedIn, ptClassId: Long): JsonNode =
        postJson("/api/orders", json("ptClassId" to ptClassId), user.session)
            .andExpect { status { isCreated() } }.body()

    private fun confirm(user: LoggedIn, orderNo: String, amount: Int) =
        postJson(
            "/api/payments/confirm",
            json("paymentKey" to "pay_${UUID.randomUUID()}", "orderId" to orderNo, "amount" to amount),
            user.session,
        )

    private fun orderMemberId(orderNo: String): Long =
        jdbcTemplate.queryForObject("select member_id from orders where order_no = ?", Long::class.java, orderNo)!!

    // ---------------------------------------------------------------- tests

    @Nested
    inner class 인증 {

        @Test
        fun `가입하고 로그인하면 세션으로 내 정보를 볼 수 있고, 이메일은 소문자로 저장된다`() {
            signup("New.User@Test.com").andExpect { status { isCreated() } }
            val session = login("new.user@test.com").andExpect { status { isOk() } }
                .andReturn().request.getSession(false) as MockHttpSession

            getWith("/api/auth/me", session).andExpect {
                status { isOk() }
                jsonPath("$.email") { value("new.user@test.com") }
                jsonPath("$.role") { value("MEMBER") }
            }
        }

        @Test
        fun `같은 이메일로 다시 가입하면 대소문자가 달라도 409`() {
            signup("dup@test.com").andExpect { status { isCreated() } }

            signup("DUP@test.com").andExpect {
                status { isConflict() }
                jsonPath("$.code") { value("DUPLICATE_EMAIL") }
            }
        }

        @Test
        fun `비밀번호가 틀려도, 없는 이메일이어도 같은 401을 준다`() {
            signup("user@test.com").andExpect { status { isCreated() } }

            login("user@test.com", password = "wrong-password").andExpect {
                status { isUnauthorized() }
                jsonPath("$.code") { value("LOGIN_FAILED") }
            }
            login("nobody@test.com").andExpect {
                status { isUnauthorized() }
                jsonPath("$.code") { value("LOGIN_FAILED") }
            }
        }

        @Test
        fun `형식이 잘못된 가입 요청은 400`() {
            signup("not-an-email").andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("VALIDATION_FAILED") }
            }
            signup("short@test.com", password = "1234").andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("VALIDATION_FAILED") }
            }
        }

        @Test
        fun `로그인하지 않으면 회원 API는 401이고, 공개 API는 열려 있다`() {
            getWith("/api/auth/me").andExpect { status { isUnauthorized() } }
            getWith("/api/me/orders").andExpect { status { isUnauthorized() } }
            postJson("/api/orders", json("ptClassId" to 1)).andExpect { status { isUnauthorized() } }

            getWith("/api/config/toss").andExpect {
                status { isOk() }
                jsonPath("$.clientKey") { value("test_ck_dummy") }
            }
        }

        @Test
        fun `로그인하면 세션 id가 바뀐다 (세션 고정 공격 방지)`() {
            signup("fixation@test.com").andExpect { status { isCreated() } }
            val session = MockHttpSession()
            val before = session.id

            login("fixation@test.com", session = session).andExpect { status { isOk() } }

            assertNotEquals(before, session.id)
        }

        @Test
        fun `로그아웃하면 세션이 무효가 된다`() {
            val user = signupAndLogin()

            mockMvc.post("/api/auth/logout") { session = user.session }.andExpect { status { isNoContent() } }

            getWith("/api/auth/me", user.session).andExpect { status { isUnauthorized() } }
        }
    }

    @Nested
    inner class 주문과_결제 {

        @Test
        fun `주문은 본문에 memberId를 넣어도 무시하고 로그인한 회원으로 만든다`() {
            val me = signupAndLogin()
            val other = signupAndLogin()

            val order = postJson(
                "/api/orders",
                json("ptClassId" to savePtClass(), "memberId" to other.memberId),
                me.session,
            ).andExpect { status { isCreated() } }.body()

            assertEquals(me.memberId, orderMemberId(order["orderNo"].asString()))
            assertEquals(100000, order["amount"].asInt())
        }

        @Test
        fun `남의 주문을 승인하려 하면 404이고 토스를 부르지 않는다`() {
            val owner = signupAndLogin()
            val order = createOrder(owner, savePtClass())

            confirm(signupAndLogin(), order["orderNo"].asString(), order["amount"].asInt()).andExpect {
                status { isNotFound() }
                jsonPath("$.code") { value("NOT_FOUND") }
            }
            assertEquals(0, toss.calls.get())
        }

        @Test
        fun `금액을 바꿔서 승인하면 400이고 토스를 부르지 않는다`() {
            val me = signupAndLogin()
            val order = createOrder(me, savePtClass())

            confirm(me, order["orderNo"].asString(), 100).andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("AMOUNT_MISMATCH") }
            }
            assertEquals(0, toss.calls.get())
        }

        @Test
        fun `주문, 승인, 내역, 환불이 끝까지 이어진다`() {
            val me = signupAndLogin()
            val order = createOrder(me, savePtClass())
            val orderNo = order["orderNo"].asString()

            confirm(me, orderNo, order["amount"].asInt()).andExpect {
                status { isOk() }
                jsonPath("$.result") { value("PAID") }
            }
            getWith("/api/me/orders", me.session).andExpect {
                status { isOk() }
                jsonPath("$[0].orderNo") { value(orderNo) }
                jsonPath("$[0].classTitle") { value("횟수제 PT") }
                jsonPath("$[0].state") { value("PAID") }
            }

            postJson("/api/orders/$orderNo/refund", json("reason" to "일정이 맞지 않아요"), me.session).andExpect {
                status { isOk() }
                jsonPath("$.result") { value("REFUNDED") }
            }
            getWith("/api/me/orders", me.session).andExpect {
                jsonPath("$[0].state") { value("REFUNDED") }
                jsonPath("$[0].canceledAt") { exists() }
            }
        }

        @Test
        fun `결제창만 열고 끝난 주문은 내역에 보이지 않는다`() {
            val me = signupAndLogin()
            createOrder(me, savePtClass())

            getWith("/api/me/orders", me.session).andExpect {
                status { isOk() }
                jsonPath("$.length()") { value(0) }
            }
        }

        @Test
        fun `정원이 찬 클래스를 주문하면 409`() {
            val ptClassId = savePtClass(capacity = 1)
            createOrder(signupAndLogin(), ptClassId)

            postJson("/api/orders", json("ptClassId" to ptClassId), signupAndLogin().session).andExpect {
                status { isConflict() }
                jsonPath("$.code") { value("INVALID_STATE") }
            }
        }

        @Test
        fun `토스가 거절하면 400과 토스의 에러 코드를 준다`() {
            val me = signupAndLogin()
            val order = createOrder(me, savePtClass())
            toss.next = { _, _, _ -> TossConfirmResult.Failure("REJECT_CARD_COMPANY", "카드사에서 거절했습니다") }

            confirm(me, order["orderNo"].asString(), order["amount"].asInt()).andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("REJECT_CARD_COMPANY") }
            }
        }

        @Test
        fun `토스 응답을 모르면 202 CONFIRMING을 준다`() {
            val me = signupAndLogin()
            val order = createOrder(me, savePtClass())
            toss.next = { _, _, _ -> TossConfirmResult.Unknown(SocketTimeoutException("read timed out")) }

            confirm(me, order["orderNo"].asString(), order["amount"].asInt()).andExpect {
                status { isAccepted() }
                jsonPath("$.result") { value("CONFIRMING") }
            }
        }
    }
}
