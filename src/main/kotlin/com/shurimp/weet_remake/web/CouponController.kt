package com.shurimp.weet_remake.web

import com.shurimp.weet_remake.auth.LoginMember
import com.shurimp.weet_remake.service.CouponQueryService
import com.shurimp.weet_remake.service.CouponRow
import com.shurimp.weet_remake.service.CouponService
import com.shurimp.weet_remake.service.MyCouponRow
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
class CouponController(
    private val couponService: CouponService,
    private val couponQueryService: CouponQueryService,
) {
    @GetMapping("/api/coupons")
    fun issuable(@AuthenticationPrincipal me: LoginMember): List<CouponRow> = couponQueryService.findIssuable(me.id)

    @PostMapping("/api/coupons/{couponId}/issue")
    @ResponseStatus(HttpStatus.CREATED)
    fun issue(@AuthenticationPrincipal me: LoginMember, @PathVariable couponId: Long) =
        IssueCouponResponse(couponService.issue(me.id, couponId))

    /** ptClassId를 주면 각 쿠폰의 예상 할인 금액이 함께 온다 (주문 화면의 쿠폰 선택용) */
    @GetMapping("/api/me/coupons")
    fun mine(
        @AuthenticationPrincipal me: LoginMember,
        @RequestParam(required = false) ptClassId: Long?,
    ): List<MyCouponRow> = couponQueryService.findMine(me.id, ptClassId)
}

data class IssueCouponResponse(val memberCouponId: Long)
