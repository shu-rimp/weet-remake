package com.shurimp.weet_remake.web

import com.shurimp.weet_remake.auth.LoginMember
import com.shurimp.weet_remake.auth.MemberService
import com.shurimp.weet_remake.domain.MemberRole
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import jakarta.validation.Valid
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import org.springframework.http.HttpStatus
import org.springframework.security.authentication.AuthenticationManager
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.Authentication
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.context.SecurityContextRepository
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/auth")
class AuthController(
    private val memberService: MemberService,
    private val authenticationManager: AuthenticationManager,
    private val securityContextRepository: SecurityContextRepository,
) {
    private val securityContextHolderStrategy = SecurityContextHolder.getContextHolderStrategy()

    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    fun signup(@Valid @RequestBody request: SignupRequest): SignupResponse =
        SignupResponse(memberService.signup(request.email, request.password, request.name))

    @PostMapping("/login")
    fun login(
        @Valid @RequestBody request: LoginRequest,
        httpRequest: HttpServletRequest,
        httpResponse: HttpServletResponse,
    ): MeResponse {
        // 실패하면 BadCredentialsException -> 예외 처리기가 401로 바꿈 (없는 이메일도 같은 응답)
        val authentication = authenticationManager.authenticate(
            UsernamePasswordAuthenticationToken.unauthenticated(request.email, request.password)
        )

        startSession(authentication, httpRequest, httpResponse)
        return MeResponse.from(authentication.principal as LoginMember)
    }

    /** 체험하기: 방문자마다 새 체험 회원을 만들고 바로 로그인시킨다 */
    @PostMapping("/demo")
    @ResponseStatus(HttpStatus.CREATED)
    fun demo(httpRequest: HttpServletRequest, httpResponse: HttpServletResponse): MeResponse {
        val member = memberService.createDemoMember()
        val authentication = UsernamePasswordAuthenticationToken.authenticated(member, null, member.authorities)

        startSession(authentication, httpRequest, httpResponse)
        return MeResponse.from(member)
    }

    private fun startSession(authentication: Authentication, httpRequest: HttpServletRequest, httpResponse: HttpServletResponse) {
        // 세션 고정 공격 방지: 로그인 전에 쓰던 세션 id를 바꾼다
        httpRequest.getSession(false)?.let { httpRequest.changeSessionId() }

        val context = securityContextHolderStrategy.createEmptyContext().apply { this.authentication = authentication }
        securityContextHolderStrategy.context = context
        securityContextRepository.saveContext(context, httpRequest, httpResponse)
    }

    @GetMapping("/me")
    fun me(@AuthenticationPrincipal me: LoginMember): MeResponse = MeResponse.from(me)
}

data class SignupRequest(
    @field:NotBlank @field:Email @field:Size(max = 255)
    val email: String,
    @field:NotBlank @field:Size(min = 8, max = 64)
    val password: String,
    @field:NotBlank @field:Size(max = 50)
    val name: String,
)

data class SignupResponse(val memberId: Long)

data class LoginRequest(
    @field:NotBlank val email: String,
    @field:NotBlank val password: String,
)

data class MeResponse(
    val id: Long,
    val email: String,
    val name: String,
    val role: MemberRole,
) {
    companion object {
        fun from(me: LoginMember) = MeResponse(me.id, me.email, me.displayName, me.role)
    }
}
