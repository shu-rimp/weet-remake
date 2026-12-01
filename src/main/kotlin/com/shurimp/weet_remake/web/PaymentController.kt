package com.shurimp.weet_remake.web

import com.shurimp.weet_remake.auth.LoginMember
import com.shurimp.weet_remake.payment.ConfirmPaymentResult
import com.shurimp.weet_remake.payment.PaymentConfirmService
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Positive
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
class PaymentController(
    private val paymentConfirmService: PaymentConfirmService,
    @Value("\${toss.client-key}")
    private val tossClientKey: String,
) {
    /**
     * 토스 결제창이 successUrl로 돌려준 값으로 승인한다.
     * 결과를 모르면 202 CONFIRMING (복구 스케줄러가 토스에 조회해서 마무리)
     */
    @PostMapping("/api/payments/confirm")
    fun confirm(
        @AuthenticationPrincipal me: LoginMember,
        @Valid @RequestBody request: ConfirmPaymentRequest,
    ): ResponseEntity<ConfirmPaymentResponse> {
        val result = paymentConfirmService.confirm(me.id, request.paymentKey, request.orderId, request.amount)
        val status = if (result == ConfirmPaymentResult.PAID) HttpStatus.OK else HttpStatus.ACCEPTED
        return ResponseEntity.status(status).body(ConfirmPaymentResponse(result))
    }

    /** 결제창 SDK에 넣을 클라이언트 키 (공개해도 되는 키. 시크릿 키는 절대 내보내지 않음) */
    @GetMapping("/api/config/toss")
    fun tossConfig() = TossConfigResponse(tossClientKey)
}

/** 토스 결제창 successUrl의 쿼리 파라미터 이름을 그대로 쓴다 (orderId = 우리 orderNo) */
data class ConfirmPaymentRequest(
    @field:NotBlank val paymentKey: String,
    @field:NotBlank val orderId: String,
    @field:Positive val amount: Int,
)

data class ConfirmPaymentResponse(val result: ConfirmPaymentResult)

data class TossConfigResponse(val clientKey: String)
