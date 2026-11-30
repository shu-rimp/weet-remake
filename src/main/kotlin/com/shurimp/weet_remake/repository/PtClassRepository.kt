package com.shurimp.weet_remake.repository

import com.shurimp.weet_remake.domain.PtClass
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query

interface PtClassRepository : JpaRepository<PtClass, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PtClass p where p.id = :id")
    fun findByIdForUpdate(id: Long): PtClass?
}