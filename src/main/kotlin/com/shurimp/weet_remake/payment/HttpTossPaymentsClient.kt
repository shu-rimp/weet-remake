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

            res.toSuccess()
        } catch (e: HttpClientErrorException) {
            val error = runCatching { e.getResponseBodyAs(TossErrorResponse::class.java) }.getOrNull()

            TossConfirmResult.Failure(error?.code ?: "UNKNOWN", error?.message ?: e.message.orEmpty())
        } catch (e: Exception) {
            TossConfirmResult.Unknown(e)
        }

    override fun getPayment(orderNo: String): TossLookupResult =
        try {
            val res = restClient.get()
                .uri("/v1/payments/orders/{orderId}", orderNo)
                .retrieve()
                .body<TossPaymentResponse>()!!

            TossLookupResult.Found(res)
        } catch (e: HttpClientErrorException) {
            val code = runCatching {
                e.getResponseBodyAs(TossErrorResponse::class.java)?.code
            }.getOrNull()
            if (code == "NOT_FOUND_PAYMENT") TossLookupResult.NotFound
            else TossLookupResult.Unknown(e)
        } catch (e: Exception) {
            TossLookupResult.Unknown(e)
        }

    override fun cancel(
        paymentKey: String,
        reason: String
    ): TossCancelResult =
        try {
            val res = restClient.post()
                .uri("/v1/payments/{paymentKey}/cancel", paymentKey)
                .body(mapOf("cancelReason" to reason))
                .retrieve()
                .body<TossPaymentResponse>()!!

            TossCancelResult.Success(res)
        } catch (e: HttpClientErrorException) {
            val error = runCatching {
                e.getResponseBodyAs(TossErrorResponse::class.java)
            }.getOrNull()

            when (error?.code) {
                "ALREADY_CANCELED_PAYMENT" -> TossCancelResult.Unknown(e)
                null -> TossCancelResult.Unknown(e)
                else -> TossCancelResult.Failure(error.code, error.message)
            }
        } catch (e: Exception) {
            TossCancelResult.Unknown(e)
        }
}