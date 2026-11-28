package com.shurimp.weet_remake.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "member")
class Member(
    email: String,
    name: String,
    nickname: String? = null,
    role: MemberRole,
    password: String,
) {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null

    @Column(nullable = false, unique = true, length = 255)
    var email: String = email
        protected set

    @Column(nullable = false, length = 50)
    var name: String = name
        protected set

    @Column(length = 50)
    var nickname: String? = nickname
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    var role: MemberRole = role
        protected set

    @Column(nullable = false, length = 100)
    var password: String = password
        protected set

    @Column(nullable = false, updatable = false)
    val createdAt: Instant = Instant.now()

    fun changeNickname(nickname: String?) {
        this.nickname = nickname
    }
}