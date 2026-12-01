package com.shurimp.weet_remake.auth

import com.shurimp.weet_remake.common.DuplicateEmailException
import com.shurimp.weet_remake.domain.Member
import com.shurimp.weet_remake.domain.MemberRole
import com.shurimp.weet_remake.repository.MemberRepository
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.SecureRandom
import java.util.Base64

@Service
class MemberService(
    private val memberRepository: MemberRepository,
    private val passwordEncoder: PasswordEncoder,
) {
    /** 회원가입은 일반 회원만. 트레이너는 시드로 넣는다 (클래스 등록이 MVP 범위 밖) */
    @Transactional
    fun signup(email: String, rawPassword: String, name: String): Long {
        val normalized = normalizeEmail(email)

        // 동시에 같은 이메일로 가입하면 uk_member_email이 막고, 예외 처리기가 409로 바꾼다
        if (memberRepository.existsByEmail(normalized)) throw DuplicateEmailException("email already exists")

        return memberRepository.save(
            Member(
                email = normalized,
                name = name.trim(),
                role = MemberRole.MEMBER,
                password = passwordEncoder.encode(rawPassword)!!,
            )
        ).id!!
    }

    /**
     * 체험하기를 누를 때마다 새 체험 회원을 만든다.
     * 계정 하나를 여럿이 같이 쓰면 쿠폰(회원당 1장)과 수강(클래스당 1건) 제약 때문에 서로 막히기 때문.
     * - 이메일은 실제로 존재할 수 없는 .invalid 도메인 (RFC 2606)
     * - 비밀번호는 아무도 모르는 무작위 값: 로그아웃하면 다시 로그인할 수 없다
     */
    @Transactional
    fun createDemoMember(): LoginMember {
        val member = memberRepository.save(
            Member(
                email = "guest-${randomToken(9)}@demo.invalid",
                name = DEMO_NAME,
                role = MemberRole.MEMBER,
                password = passwordEncoder.encode(randomToken(32))!!,
            )
        )
        return LoginMember.from(member).apply { eraseCredentials() }
    }

    companion object {
        private const val DEMO_NAME = "체험회원"
        private val random = SecureRandom()

        /** URL-safe Base64는 대문자가 섞이므로 이메일 규칙(소문자 비교)에 맞게 소문자로 바꾼다 */
        private fun randomToken(bytes: Int): String {
            val buffer = ByteArray(bytes).also { random.nextBytes(it) }
            return Base64.getUrlEncoder().withoutPadding().encodeToString(buffer).lowercase()
        }
    }
}
