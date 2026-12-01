package com.shurimp.weet_remake.web

import org.springframework.data.domain.Page

/** Page를 그대로 직렬화하지 않고 필요한 필드만 고정된 모양으로 내보낸다 */
data class PageResponse<T>(
    val content: List<T>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
    val totalPages: Int,
) {
    companion object {
        fun <T : Any> from(page: Page<T>) = PageResponse(
            content = page.content,
            page = page.number,
            size = page.size,
            totalElements = page.totalElements,
            totalPages = page.totalPages,
        )
    }
}
