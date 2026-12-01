package com.shurimp.weet_remake.web

import com.shurimp.weet_remake.common.AlreadyEnrolledException
import com.shurimp.weet_remake.common.AlreadyIssuedException
import com.shurimp.weet_remake.common.AmountMismatchException
import com.shurimp.weet_remake.common.BusinessException
import com.shurimp.weet_remake.common.DuplicateEmailException
import com.shurimp.weet_remake.common.NotFoundException
import com.shurimp.weet_remake.common.OrderInProgressException
import com.shurimp.weet_remake.common.PaymentFailedException
import com.shurimp.weet_remake.common.RefundFailedException
import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.security.core.AuthenticationException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/** 모든 API 에러는 { code, message } 모양으로 응답한다. 화면은 code를 보고 문구를 고른다 */
data class ApiError(val code: String, val message: String)

@RestControllerAdvice
class GlobalExceptionHandler {
    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(BusinessException::class)
    fun business(e: BusinessException): ResponseEntity<ApiError> {
        val (status, code) = when (e) {
            is NotFoundException -> HttpStatus.NOT_FOUND to "NOT_FOUND"
            is AlreadyEnrolledException -> HttpStatus.CONFLICT to "ALREADY_ENROLLED"
            is OrderInProgressException -> HttpStatus.CONFLICT to "ORDER_IN_PROGRESS"
            is DuplicateEmailException -> HttpStatus.CONFLICT to "DUPLICATE_EMAIL"
            is AlreadyIssuedException -> HttpStatus.CONFLICT to "ALREADY_ISSUED"
            is AmountMismatchException -> HttpStatus.BAD_REQUEST to "AMOUNT_MISMATCH"
            // 토스의 에러 코드를 그대로 넘긴다 (예: REJECT_CARD_COMPANY)
            is PaymentFailedException -> HttpStatus.BAD_REQUEST to e.code
            is RefundFailedException -> HttpStatus.BAD_REQUEST to e.code
            else -> HttpStatus.BAD_REQUEST to "BUSINESS_ERROR"
        }
        return respond(status, code, e.message)
    }

    /** 도메인 check() 실패: 정원 마감, 기한 지난 주문, 환불할 수 없는 예약 등 */
    @ExceptionHandler(IllegalStateException::class)
    fun illegalState(e: IllegalStateException) = respond(HttpStatus.CONFLICT, "INVALID_STATE", e.message)

    /** 도메인 require() 실패: 잘못된 값 */
    @ExceptionHandler(IllegalArgumentException::class)
    fun illegalArgument(e: IllegalArgumentException) = respond(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", e.message)

    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun validation(e: MethodArgumentNotValidException): ResponseEntity<ApiError> {
        val message = e.bindingResult.fieldErrors.joinToString(", ") { "${it.field}: ${it.defaultMessage}" }
        return respond(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message)
    }

    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun unreadable(e: HttpMessageNotReadableException) =
        respond(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "request body is missing or malformed")

    /** 유니크 제약 등 DB가 막은 경우 (예: 같은 쿠폰 두 번 발급, 같은 이메일 동시 가입) */
    @ExceptionHandler(DataIntegrityViolationException::class)
    fun conflict(e: DataIntegrityViolationException): ResponseEntity<ApiError> {
        log.info("data integrity violation: {}", e.mostSpecificCause.message)
        return respond(HttpStatus.CONFLICT, "CONFLICT", "request conflicts with existing data")
    }

    /** 로그인 실패. 없는 이메일과 틀린 비밀번호를 구분하지 않는다 */
    @ExceptionHandler(AuthenticationException::class)
    fun authentication(e: AuthenticationException) =
        respond(HttpStatus.UNAUTHORIZED, "LOGIN_FAILED", "email or password is incorrect")

    @ExceptionHandler(Exception::class)
    fun unexpected(e: Exception): ResponseEntity<ApiError> {
        // 없는 경로(404), 지원하지 않는 메서드(405) 같은 스프링 MVC 예외는 원래 상태 코드를 유지
        if (e is org.springframework.web.ErrorResponse) {
            val status = HttpStatus.valueOf(e.statusCode.value())
            return respond(status, status.name, e.body.detail)
        }
        log.error("unexpected error", e)
        return respond(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "unexpected error")
    }

    private fun respond(status: HttpStatus, code: String, message: String?) =
        ResponseEntity.status(status).body(ApiError(code, message.orEmpty()))
}
