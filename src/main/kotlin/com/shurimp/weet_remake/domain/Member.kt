package com.shurimp.weet_remake.domain

import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import java.time.Instant

@Entity
class Member(
    val email: String,
    val name: String,
    val nickname: String? = null,
    @Enumerated(EnumType.STRING)
    val role: MemberRole,
    val password: String,
) {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null
    val createdAt: Instant = Instant.now()
}