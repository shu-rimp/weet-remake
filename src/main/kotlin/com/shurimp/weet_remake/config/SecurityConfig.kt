package com.shurimp.weet_remake.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.security.authentication.AuthenticationManager
import org.springframework.security.authentication.ProviderManager
import org.springframework.security.authentication.dao.DaoAuthenticationProvider
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.invoke
import org.springframework.security.core.userdetails.UserDetailsService
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.HttpStatusEntryPoint
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler
import org.springframework.security.web.context.HttpSessionSecurityContextRepository
import org.springframework.security.web.context.SecurityContextRepository

/**
 * 세션 기반 인증. 화면과 API가 같은 도메인이라 쿠키 세션으로 충분하다.
 *
 * CSRF 토큰은 끈다. 대신
 *  - 세션 쿠키 SameSite=Lax (application.properties): 다른 사이트에서 보낸 POST에는 쿠키가 실리지 않음
 *  - API는 JSON 본문만 받음: 다른 사이트의 form은 application/json을 보낼 수 없고, fetch는 CORS 사전 요청에서 막힘
 */
@Configuration
class SecurityConfig {

    @Bean
    fun passwordEncoder(): PasswordEncoder = BCryptPasswordEncoder()

    @Bean
    fun securityContextRepository(): SecurityContextRepository = HttpSessionSecurityContextRepository()

    /** 로그인 API(AuthController)에서 직접 호출한다 */
    @Bean
    fun authenticationManager(userDetailsService: UserDetailsService, passwordEncoder: PasswordEncoder): AuthenticationManager =
        ProviderManager(DaoAuthenticationProvider(userDetailsService).apply { setPasswordEncoder(passwordEncoder) })

    @Bean
    fun securityFilterChain(http: HttpSecurity, securityContextRepository: SecurityContextRepository): SecurityFilterChain {
        http {
            csrf { disable() }
            formLogin { disable() }
            httpBasic { disable() }
            securityContext { this.securityContextRepository = securityContextRepository }
            authorizeHttpRequests {
                authorize(HttpMethod.POST, "/api/auth/signup", permitAll)
                authorize(HttpMethod.POST, "/api/auth/login", permitAll)
                authorize(HttpMethod.POST, "/api/auth/demo", permitAll)
                authorize(HttpMethod.GET, "/api/classes/**", permitAll)
                authorize(HttpMethod.GET, "/api/config/**", permitAll)
                authorize("/api/**", authenticated)
                authorize(anyRequest, permitAll) // 정적 화면
            }
            // 로그인 페이지로 리다이렉트하지 않고 401만 돌려줌 (화면의 JS가 처리)
            exceptionHandling { authenticationEntryPoint = HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED) }
            logout {
                logoutUrl = "/api/auth/logout"
                logoutSuccessHandler = HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)
            }
        }
        return http.build()
    }
}
