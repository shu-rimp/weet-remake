package com.shurimp.weet_remake.payment

import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpHeaders
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.RestClient
import org.springframework.web.client.body
import java.time.Duration
import java.util.Base64

@Component
class HttpTossPaymentsClient(
    builder: RestClient.Builder,
    @Value("\${toss.secret-key}")
    secretKey: String,
) : TossPaymentsClient {
    private val restClient = builder
        .baseUrl("https://api.tosspayments.com")
        .defaultHeader(
            HttpHeaders.AUTHORIZATION, "Basic " + Base64.getEncoder().encodeToString("$secretKey:".toByteArray())
        )
        .requestFactory(
            SimpleClientHttpRequestFactory().apply {
                setConnectTimeout(Duration.ofSeconds(3))
                setReadTimeout(Duration.ofSeconds(30))
            }
        )
        .build()

    override fun confirm(
        paymentKey: String,
        orderNo: String,
        amount: Int
    ): TossConfirmResult =
        try {
            val res = restClient.post()
                .uri("/v1/payments/confirm")
                .body(mapOf("paymentKey" to paymentKey, "orderId" to orderNo, "amount" to amount))
                .retrieve()
                .body<TossPaymentResponse>()!!

            TossConfirmResult.Success(
                paymentKey = res.paymentKey,
                totalAmount = res.totalAmount,
                method = res.method,
                approvedAt = res.approvedAt.toInstant(),
                status = res.status,
            )
        } catch (e: HttpClientErrorException) {
            val error = runCatching { e.getResponseBodyAs(TossErrorResponse::class.java) }.getOrNull()

            TossConfirmResult.Failure(error?.code ?: "UNKNOWN", error?.message ?: e.message.orEmpty())
        } catch (e: Exception) {
            TossConfirmResult.Unknown(e)
        }
}