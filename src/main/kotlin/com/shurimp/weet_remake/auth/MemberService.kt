package com.shurimp.weet_remake.auth

import com.shurimp.weet_remake.common.DuplicateEmailException
import com.shurimp.weet_remake.domain.Member
import com.shurimp.weet_remake.domain.MemberRole
import com.shurimp.weet_remake.repository.MemberRepository
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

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
}
