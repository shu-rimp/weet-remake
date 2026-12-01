package com.shurimp.weet_remake.service

import com.shurimp.weet_remake.common.NotFoundException
import com.shurimp.weet_remake.repository.PtClassQueryRepository
import com.shurimp.weet_remake.repository.PtClassRepository
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class PtClassQueryService(
    private val ptClassQueryRepository: PtClassQueryRepository,
    private val ptClassRepository: PtClassRepository,
) {
    fun search(condition: PtClassSearchCondition, page: Int, size: Int): Page<PtClassSummary> =
        ptClassQueryRepository.search(condition, PageRequest.of(page.coerceAtLeast(0), size.coerceIn(1, MAX_PAGE_SIZE)))

    fun detail(ptClassId: Long): PtClassDetail =
        ptClassRepository.findDetail(ptClassId) ?: throw NotFoundException("ptClass not found: $ptClassId")

    companion object {
        private const val MAX_PAGE_SIZE = 50
    }
}
