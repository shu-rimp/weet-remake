package com.shurimp.weet_remake.auth

import com.shurimp.weet_remake.repository.MemberRepository
import org.springframework.security.core.userdetails.UserDetails
import org.springframework.security.core.userdetails.UserDetailsService
import org.springframework.security.core.userdetails.UsernameNotFoundException
import org.springframework.stereotype.Service

@Service
class MemberUserDetailsService(
    private val memberRepository: MemberRepository,
) : UserDetailsService {

    override fun loadUserByUsername(username: String): UserDetails {
        val member = memberRepository.findByEmail(normalizeEmail(username))
            ?: throw UsernameNotFoundException("member not found")

        return LoginMember.from(member)
    }
}

/** 가입과 로그인에서 같은 규칙으로 이메일을 비교한다 */
fun normalizeEmail(email: String): String = email.trim().lowercase()
