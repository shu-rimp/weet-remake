package com.shurimp.weet_remake.web

import com.shurimp.weet_remake.domain.PtClassType
import com.shurimp.weet_remake.service.PtClassDetail
import com.shurimp.weet_remake.service.PtClassQueryService
import com.shurimp.weet_remake.service.PtClassSearchCondition
import com.shurimp.weet_remake.service.PtClassSummary
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/** 클래스 목록과 상세는 로그인 없이 볼 수 있다 */
@RestController
class PtClassController(
    private val ptClassQueryService: PtClassQueryService,
) {
    @GetMapping("/api/classes")
    fun search(
        @RequestParam(required = false) type: PtClassType?,
        @RequestParam(defaultValue = "false") recruitingOnly: Boolean,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "12") size: Int,
    ): PageResponse<PtClassSummary> =
        PageResponse.from(ptClassQueryService.search(PtClassSearchCondition(type, recruitingOnly), page, size))

    @GetMapping("/api/classes/{id}")
    fun detail(@PathVariable id: Long): PtClassDetail = ptClassQueryService.detail(id)
}
