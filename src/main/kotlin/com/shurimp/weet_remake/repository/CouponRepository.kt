package com.shurimp.weet_remake.repository

import com.shurimp.weet_remake.domain.Coupon
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import java.time.LocalDate

interface CouponRepository : JpaRepository<Coupon, Long> {

    /** 쿠폰 받기 목록: 사용 기간이 끝나지 않은 쿠폰 (시작 전 쿠폰은 받을 수 없지만 예고로 보여준다) */
    @Query("select c from Coupon c where c.endDate is null or c.endDate >= :today order by c.id")
    fun findNotEnded(today: LocalDate): List<Coupon>
}
