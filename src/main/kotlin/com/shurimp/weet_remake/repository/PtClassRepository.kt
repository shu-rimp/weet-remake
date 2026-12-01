package com.shurimp.weet_remake.repository

import com.shurimp.weet_remake.domain.PtClass
import com.shurimp.weet_remake.service.PtClassDetail
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query

interface PtClassRepository : JpaRepository<PtClass, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PtClass p where p.id = :id")
    fun findByIdForUpdate(id: Long): PtClass?

    @Query("""
        select new com.shurimp.weet_remake.service.PtClassDetail(
            c.id, c.title, c.description, c.type, m.name, t.intro, t.career,
            c.amount, c.capacity, c.reservedCount, c.state, c.startDate, c.endDate, c.count
        )
        from PtClass c
        join c.trainer t
        join t.member m
        where c.id = :id
    """)
    fun findDetail(id: Long): PtClassDetail?
}
