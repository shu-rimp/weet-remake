package com.shurimp.weet_remake.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.MapsId
import jakarta.persistence.OneToOne
import jakarta.persistence.Table

@Entity
@Table(name = "trainer")
class Trainer(
    member: Member,
    intro: String? = null,
    bizNo: String? = null,
    career: String? = null,
) {
    @Id
    val memberId: Long? = null

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id")
    val member: Member = member

    @Column(length = 1000)
    var intro: String? = intro
        protected set

    @Column(length = 20)
    var bizNo: String? = bizNo
        protected set

    @Column(length = 1000)
    var career: String? = career
        protected set

    init {
        require(member.role == MemberRole.TRAINER) {
            "Only Trainer has right to access trainer profile."
        }
    }

    fun updateProfile(intro: String?, bizNo: String?, career: String?) {
        this.intro = intro
        this.bizNo = bizNo
        this.career = career
    }
}