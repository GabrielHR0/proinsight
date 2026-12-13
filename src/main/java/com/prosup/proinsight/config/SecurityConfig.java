package com.prosup.proinsight.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prosup.proinsight.infrastructure.persistence.repository.ApiKeyRepository;
import com.prosup.proinsight.service.UserPermissionService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.http.HttpMethod;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.SecurityContextHolderFilter;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtTokenProvider tokenProvider;
    private final ApiKeyRepository apiKeyRepository;
    private final UserPermissionService userPermissionService;

    public SecurityConfig(JwtTokenProvider tokenProvider,
                          ApiKeyRepository apiKeyRepository,
                          UserPermissionService userPermissionService) {
        this.tokenProvider = tokenProvider;
        this.apiKeyRepository = apiKeyRepository;
        this.userPermissionService = userPermissionService;
    }

    @Bean
    public JwtAuthenticationFilter jwtAuthenticationFilter(
            ProblemSecurityExceptionHandler securityExceptionHandler) {
        return new JwtAuthenticationFilter(tokenProvider, userPermissionService, securityExceptionHandler);
    }

    @Bean
    public BackpressureFilter backpressureFilter(BackpressureProperties properties,
                                                 ObjectMapper objectMapper) {
        return new BackpressureFilter(properties, objectMapper);
    }

    @Bean
    public LoginRateLimiterFilter loginRateLimiterFilter(
            @Value("${security.trust-proxy-headers:false}") boolean trustProxyHeaders,
            @Value("${security.auth-rate-limit.max-attempts:10}") int maxAttempts,
            CaptchaProperties captchaProperties,
            com.prosup.proinsight.service.CaptchaService captchaService,
            ObjectMapper objectMapper) {
        return new LoginRateLimiterFilter(
                trustProxyHeaders,
                objectMapper,
                captchaService,
                maxAttempts,
                captchaProperties.getHeader());
    }

    @Bean
    public TenantContextFilter tenantContextFilter(
            ProblemSecurityExceptionHandler securityExceptionHandler) {
        return new TenantContextFilter(securityExceptionHandler);
    }

    @Bean
    public TenantRateLimiterFilter tenantRateLimiterFilter(
            @Value("${security.tenant-rate-limit.max-per-minute:600}") int maxPerMinute,
            @Value("${security.tenant-rate-limit.enabled:true}") boolean enabled,
            ObjectMapper objectMapper) {
        return new TenantRateLimiterFilter(maxPerMinute, enabled, objectMapper);
    }

    @Bean
    public ApiKeyAuthenticationFilter apiKeyAuthenticationFilter(
            @Value("${security.trust-proxy-headers:false}") boolean trustProxyHeaders,
            ProblemSecurityExceptionHandler securityExceptionHandler) {
        return new ApiKeyAuthenticationFilter(apiKeyRepository, trustProxyHeaders, securityExceptionHandler);
    }

    @Bean
    public FilterRegistrationBean<JwtAuthenticationFilter> jwtAuthenticationFilterRegistration(
            JwtAuthenticationFilter filter) {
        FilterRegistrationBean<JwtAuthenticationFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<BackpressureFilter> backpressureFilterRegistration(
            BackpressureFilter filter) {
        FilterRegistrationBean<BackpressureFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<LoginRateLimiterFilter> loginRateLimiterFilterRegistration(
            LoginRateLimiterFilter filter) {
        FilterRegistrationBean<LoginRateLimiterFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<TenantContextFilter> tenantContextFilterRegistration(
            TenantContextFilter filter) {
        FilterRegistrationBean<TenantContextFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<TenantRateLimiterFilter> tenantRateLimiterFilterRegistration(
            TenantRateLimiterFilter filter) {
        FilterRegistrationBean<TenantRateLimiterFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<ApiKeyAuthenticationFilter> apiKeyAuthenticationFilterRegistration(
            ApiKeyAuthenticationFilter filter) {
        FilterRegistrationBean<ApiKeyAuthenticationFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity httpSecurity,
                                                   BackpressureFilter backpressureFilter,
                                                   TenantRateLimiterFilter tenantRateLimiterFilter,
                                                   ApiKeyAuthenticationFilter apiKeyAuthenticationFilter,
                                                   LoginRateLimiterFilter loginRateLimiterFilter,
                                                   JwtAuthenticationFilter jwtAuthenticationFilter,
                                                   TenantContextFilter tenantContextFilter,
                                                   ProblemSecurityExceptionHandler securityExceptionHandler)
            throws Exception
    {
        httpSecurity
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(sm -> sm.sessionCreationPolicy
                        (SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(securityExceptionHandler)
                        .accessDeniedHandler(securityExceptionHandler))
                .headers(headers -> headers
                        .httpStrictTransportSecurity(hsts -> hsts
                                .includeSubDomains(true)
                                .maxAgeInSeconds(31536000))
                        .contentTypeOptions(Customizer.withDefaults())
                        .frameOptions(frame -> frame.deny())
                        .referrerPolicy(policy -> policy.policy(
                                org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                        .crossOriginOpenerPolicy(policy -> policy.policy(
                                org.springframework.security.web.header.writers.CrossOriginOpenerPolicyHeaderWriter.CrossOriginOpenerPolicy.SAME_ORIGIN))
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'self'; frame-ancestors 'none'; base-uri 'self'; form-action 'self'"))
                        .permissionsPolicy(policy -> policy.policy(
                                "camera=(), microphone=(), geolocation=()")))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/v1/auth/login").permitAll()
                        .requestMatchers("/api/v1/auth/register").permitAll()
                        .requestMatchers("/api/v1/auth/refresh").permitAll()
                        .requestMatchers("/api/v1/auth/forgot-password").permitAll()
                        .requestMatchers("/api/v1/auth/reset-password").permitAll()
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers("/actuator/info").permitAll()
                        .requestMatchers("/actuator/prometheus").hasAuthority("SUPER_ADMIN")
                        .requestMatchers("/actuator/metrics", "/actuator/metrics/**").hasAuthority("SUPER_ADMIN")
                        .requestMatchers("/actuator/**").hasAuthority("SUPER_ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/v1/plans", "/api/v1/plans/**", "/plans", "/plans/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/prices", "/api/v1/prices/**", "/prices", "/prices/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/prices/*/calculate", "/prices/*/calculate").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/laudos/verificacao/**", "/laudos/verificacao/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/plans", "/api/v1/plans/**", "/plans", "/plans/**").hasAuthority("SUPER_ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/plans", "/api/v1/plans/**", "/plans", "/plans/**").hasAuthority("SUPER_ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/plans", "/api/v1/plans/**", "/plans", "/plans/**").hasAuthority("SUPER_ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/prices", "/api/v1/prices/**", "/prices", "/prices/**").hasAuthority("SUPER_ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/prices", "/api/v1/prices/**", "/prices", "/prices/**").hasAuthority("SUPER_ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/prices", "/api/v1/prices/**", "/prices", "/prices/**").hasAuthority("SUPER_ADMIN")
                        .requestMatchers("/api/v1/sys-mgmt/**", "/sys-mgmt/**").authenticated()
                        .requestMatchers("/api/v1/admin/**", "/admin/**").hasAuthority("SUPER_ADMIN")
                        .anyRequest().authenticated()
                )
                .addFilterBefore(backpressureFilter, SecurityContextHolderFilter.class)
                .addFilterBefore(apiKeyAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(loginRateLimiterFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(tenantContextFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(tenantRateLimiterFilter, TenantContextFilter.class);

        return httpSecurity.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    public AuthenticationManager authenticationManager(
            AuthenticationConfiguration authConfig) throws  Exception {
        return authConfig.getAuthenticationManager();
    }

}
