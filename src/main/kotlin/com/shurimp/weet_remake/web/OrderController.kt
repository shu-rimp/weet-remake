package com.shurimp.weet_remake.web

import com.shurimp.weet_remake.auth.LoginMember
import com.shurimp.weet_remake.payment.RefundResult
import com.shurimp.weet_remake.payment.RefundService
import com.shurimp.weet_remake.service.CreateOrderResult
import com.shurimp.weet_remake.service.MyOrderQueryService
import com.shurimp.weet_remake.service.MyOrderRow
import com.shurimp.weet_remake.service.OrderService
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

/** 회원 id는 요청 본문에서 받지 않고 항상 로그인 세션에서 꺼낸다 (#4) */
@RestController
class OrderController(
    private val orderService: OrderService,
    private val refundService: RefundService,
    private val myOrderQueryService: MyOrderQueryService,
) {
    /** 주문 생성: 금액은 서버가 계산하고, 자리와 쿠폰을 선점한다. 응답 값으로 토스 결제창을 연다 */
    @PostMapping("/api/orders")
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @AuthenticationPrincipal me: LoginMember,
        @Valid @RequestBody request: CreateOrderRequest,
    ): CreateOrderResult = orderService.createOrder(me.id, request.ptClassId, request.memberCouponId)

    /** 환불: 토스 응답을 모르면 202 REFUNDING (복구 스케줄러가 마무리) */
    @PostMapping("/api/orders/{orderNo}/refund")
    fun refund(
        @AuthenticationPrincipal me: LoginMember,
        @PathVariable orderNo: String,
        @Valid @RequestBody request: RefundRequest,
    ): ResponseEntity<RefundResponse> {
        val result = refundService.refund(me.id, orderNo, request.reason)
        val status = if (result == RefundResult.REFUNDED) HttpStatus.OK else HttpStatus.ACCEPTED
        return ResponseEntity.status(status).body(RefundResponse(result))
    }

    /** 주문 취소: 결제창에서 결제하지 않고 닫았을 때 PENDING 상태의 주문을 만료까지 기다리지 않고 바로 취소 */
    @PostMapping("/api/orders/{orderNo}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun cancel(
        @AuthenticationPrincipal me: LoginMember,
        @PathVariable orderNo: String,
    ) = orderService.cancelPending(me.id, orderNo)

    @GetMapping("/api/me/orders")
    fun myOrders(@AuthenticationPrincipal me: LoginMember): List<MyOrderRow> = myOrderQueryService.findMyOrders(me.id)
}

data class CreateOrderRequest(
    val ptClassId: Long,
    val memberCouponId: Long? = null,
)

data class RefundRequest(
    @field:NotBlank @field:Size(max = 200)
    val reason: String,
)

data class RefundResponse(val result: RefundResult)
