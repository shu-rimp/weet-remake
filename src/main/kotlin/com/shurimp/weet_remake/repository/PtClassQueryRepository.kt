package com.shurimp.weet_remake.repository

import com.querydsl.core.types.Projections
import com.querydsl.core.types.dsl.BooleanExpression
import com.querydsl.jpa.impl.JPAQueryFactory
import com.shurimp.weet_remake.domain.PtClassState
import com.shurimp.weet_remake.domain.PtClassType
import com.shurimp.weet_remake.domain.QMember
import com.shurimp.weet_remake.domain.QPtClass
import com.shurimp.weet_remake.domain.QTrainer
import com.shurimp.weet_remake.service.PtClassSearchCondition
import com.shurimp.weet_remake.service.PtClassSummary
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.support.PageableExecutionUtils
import org.springframework.stereotype.Repository

@Repository
class PtClassQueryRepository(
    private val queryFactory: JPAQueryFactory,
) {
    private val ptClass = QPtClass.ptClass
    private val member = QMember.member
    private val trainer = QTrainer.trainer

    fun search(
        condition: PtClassSearchCondition,
        pageable: Pageable,
    ): Page<PtClassSummary> {
        val content = queryFactory
            .select(Projections.constructor(
                PtClassSummary::class.java,
                ptClass.id,
                ptClass.title,
                ptClass.type,
                member.name,
                ptClass.amount,
                ptClass.capacity,
                ptClass.reservedCount,
                ptClass.state,
                ptClass.startDate,
                ptClass.endDate,
                ptClass.count,
            ))
            .from(ptClass)
            .join(ptClass.trainer, trainer)
            .join(trainer.member, member)
            .where(typeEq(condition.type), recruitingOnly(condition.recruitingOnly))
            .orderBy(ptClass.createdAt.desc(), ptClass.id.desc())
            .offset(pageable.offset)
            .limit(pageable.pageSize.toLong())
            .fetch()

        val countQuery = queryFactory
            .select(ptClass.count())
            .from(ptClass)
            .where(typeEq(condition.type), recruitingOnly(condition.recruitingOnly))

        return PageableExecutionUtils.getPage(content, pageable) {
            countQuery.fetchOne() ?: 0L
        }
    }

    private fun typeEq(type: PtClassType?): BooleanExpression? =
        type?.let { ptClass.type.eq(it) }

    private fun recruitingOnly(only: Boolean): BooleanExpression? =
        if (only) ptClass.state.eq(PtClassState.RECRUITING)
        else null
}