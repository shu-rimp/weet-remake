package com.shurimp.weet_remake.auth

import com.shurimp.weet_remake.domain.Member
import com.shurimp.weet_remake.domain.MemberRole
import org.springframework.security.core.CredentialsContainer
import org.springframework.security.core.GrantedAuthority
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.userdetails.UserDetails

/**
 * 세션에 저장되는 로그인 회원 정보.
 * 컨트롤러는 회원 id를 요청 파라미터가 아니라 항상 여기서 꺼낸다 (#4 남의 계정으로 결제)
 */
class LoginMember(
    val id: Long,
    val email: String,
    val displayName: String,
    val role: MemberRole,
    private var passwordHash: String?,
) : UserDetails, CredentialsContainer {

    override fun getAuthorities(): Collection<GrantedAuthority> = listOf(SimpleGrantedAuthority("ROLE_${role.name}"))

    override fun getPassword(): String? = passwordHash

    override fun getUsername(): String = email

    /** 인증이 끝나면 ProviderManager가 호출: 세션에 비밀번호 해시가 남지 않게 한다 */
    override fun eraseCredentials() {
        passwordHash = null
    }

    companion object {
        fun from(member: Member) = LoginMember(
            id = member.id!!,
            email = member.email,
            displayName = member.nickname ?: member.name,
            role = member.role,
            passwordHash = member.password,
        )
    }
}
