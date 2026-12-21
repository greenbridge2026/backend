package com.globalisor.backend.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import java.util.Arrays;

@Configuration
@EnableMethodSecurity
public class WebSecurityConfig {
    @Autowired
    UserDetailsServiceImpl userDetailsService;

    @Autowired
    private AuthEntryPointJwt unauthorizedHandler;

    @Autowired
    private ApiKeyValidator apiKeyValidator;

    @Autowired
    private RateLimitService rateLimitService;

    @Value("${globalisor.app.allowedOrigins:https://www.smartcosec.com,https://smartcosec.com,https://www.globalisor.com,https://globalisor.com,http://localhost:5173,http://localhost:3000,http://127.0.0.1:5173}")
    private String allowedOriginsCsv;

    @Bean
    public AuthTokenFilter authenticationJwtTokenFilter() {
        return new AuthTokenFilter();
    }

    @Bean
    public ApiFirewallFilter apiFirewallFilter() {
        return new ApiFirewallFilter(apiKeyValidator, rateLimitService);
    }

    @Bean
    public DaoAuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider authProvider = new DaoAuthenticationProvider(userDetailsService);

        authProvider.setPasswordEncoder(passwordEncoder());

        return authProvider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration authConfig) throws Exception {
        return authConfig.getAuthenticationManager();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        java.util.List<String> origins = Arrays.stream(allowedOriginsCsv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        configuration.setAllowedOrigins(origins);
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(Arrays.asList("authorization", "content-type", "x-auth-token", "x-api-key", "x-tenant-id"));
        configuration.setExposedHeaders(Arrays.asList("x-auth-token", "retry-after"));
        configuration.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .headers(headers -> headers
                        .frameOptions(frame -> frame.sameOrigin())
                        .contentTypeOptions(Customizer.withDefaults())
                        .referrerPolicy(ref -> ref.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                        .httpStrictTransportSecurity(hsts -> hsts.includeSubDomains(true).maxAgeInSeconds(31536000))
                        .addHeaderWriter(new StaticHeadersWriter("Permissions-Policy", "camera=(), microphone=(), geolocation=()"))
                )
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint(unauthorizedHandler)
                        .accessDeniedHandler((request, response, accessDeniedException) -> {
                            response.setStatus(403);
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            response.getWriter().write("{\"success\":false,\"error\":\"Forbidden: Insufficient role permissions\"}");
                        })
                )
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth ->
                    // 1. Download-token issuance requires valid session JWT (MUST precede /api/auth/**)
                    auth.requestMatchers("/api/auth/download-token").authenticated()
                        // Public auth / WebSocket / verify / error
                        .requestMatchers("/api/auth", "/api/auth/**", "/api/ws/**", "/api/staff/verify/**", "/error").permitAll()
                        // 2. Public read-only GET catalog / content
                        .requestMatchers(HttpMethod.GET,
                                "/api/blogs", "/api/blogs/**",
                                "/api/packages", "/api/packages/**",
                                "/api/countries", "/api/countries/**",
                                "/api/ssic-activities", "/api/ssic-activities/**",
                                "/api/static-content", "/api/static-content/**",
                                "/api/catalog", "/api/catalog/**",
                                "/api/prereg-sections", "/api/prereg-sections/**",
                                "/api/services", "/api/services/**",
                                "/api/onboarding-config/published"
                        ).permitAll()
                        // 3. Public intake / external partner API (enforced by ApiFirewallFilter requiring valid X-API-Key or JWT)
                        .requestMatchers(
                                "/api/name-check", "/api/name-check/**",
                                "/api/requirements/public/**",
                                "/api/onboarding/ocr-extract",
                                "/api/utils/postal-lookup"
                        ).permitAll()
                        // 4. Client-accessible /api/admin/** exceptions (MUST precede /api/admin/**)
                        .requestMatchers(
                                "/api/admin/applications/*/payment-confirm",
                                "/api/admin/intelligence/ask",
                                "/api/admin/intelligence/submit-address-change",
                                "/api/admin/intelligence/document/*/download"
                        ).hasAnyRole("CLIENT", "USER", "STAFF", "ADMIN", "SUPER_ADMIN")
                        // 6. Strict ADMIN/SUPER_ADMIN-only client admin mutations (MUST precede GET /api/admin/clients/**)
                        .requestMatchers(
                                "/api/admin/clients/batch-generate",
                                "/api/admin/clients/batch-generate-passwords",
                                "/api/admin/clients/bulk-import"
                        ).hasAnyRole("ADMIN", "SUPER_ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/admin/clients/**").hasAnyRole("ADMIN", "SUPER_ADMIN")
                        // 7. Staff + Admin operational /api/admin/** routes (MUST precede broad /api/admin/**)
                        .requestMatchers(
                                "/api/admin/aml/**",
                                "/api/admin/applications/**",
                                "/api/admin/draft-documents/**"
                        ).hasAnyRole("STAFF", "ADMIN", "SUPER_ADMIN")
                        .requestMatchers(HttpMethod.GET,
                                "/api/admin/clients", "/api/admin/clients/**",
                                "/api/admin/staff", "/api/admin/staff-list"
                        ).hasAnyRole("STAFF", "ADMIN", "SUPER_ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/admin/clients").hasAnyRole("STAFF", "ADMIN", "SUPER_ADMIN")
                        // 8. Strict ADMIN/SUPER_ADMIN ONLY routes
                        .requestMatchers(
                                "/api/admin", "/api/admin/**",
                                "/api/migration/**",
                                "/api/reports", "/api/reports/**",
                                "/api/mas/**",
                                "/api/documents/clear-all"
                        ).hasAnyRole("ADMIN", "SUPER_ADMIN")
                        .requestMatchers(HttpMethod.POST,
                                "/api/blogs/**", "/api/countries/**", "/api/ssic-activities/**",
                                "/api/static-content/**", "/api/prereg-sections/**",
                                "/api/onboarding-config/**", "/api/packages/**"
                        ).hasAnyRole("ADMIN", "SUPER_ADMIN")
                        .requestMatchers(HttpMethod.PUT,
                                "/api/blogs/**", "/api/countries/**", "/api/ssic-activities/**",
                                "/api/static-content/**", "/api/prereg-sections/**",
                                "/api/onboarding-config/**", "/api/packages/**"
                        ).hasAnyRole("ADMIN", "SUPER_ADMIN")
                        .requestMatchers(HttpMethod.PATCH,
                                "/api/blogs/**", "/api/countries/**", "/api/ssic-activities/**",
                                "/api/static-content/**", "/api/prereg-sections/**",
                                "/api/onboarding-config/**", "/api/packages/**"
                        ).hasAnyRole("ADMIN", "SUPER_ADMIN")
                        .requestMatchers(HttpMethod.DELETE,
                                "/api/blogs/**", "/api/countries/**", "/api/ssic-activities/**",
                                "/api/static-content/**", "/api/prereg-sections/**",
                                "/api/onboarding-config/**", "/api/packages/**"
                        ).hasAnyRole("ADMIN", "SUPER_ADMIN")
                        // 9. Staff + Admin operational routes (blocks CLIENT/USER)
                        .requestMatchers(
                                "/api/staff", "/api/staff/**",
                                "/api/hr/**",
                                "/api/integrations/**",
                                "/api/ocr/**",
                                "/api/dashboard", "/api/dashboard/**",
                                "/api/applications/all",
                                "/api/applications/counts",
                                "/api/invoices/clients",
                                "/api/mailbox/clients"
                        ).hasAnyRole("STAFF", "ADMIN", "SUPER_ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/invoices", "/api/invoices/**", "/api/mailbox", "/api/mailbox/**")
                        .hasAnyRole("STAFF", "ADMIN", "SUPER_ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/invoices", "/api/invoices/**", "/api/mailbox", "/api/mailbox/**")
                        .hasAnyRole("STAFF", "ADMIN", "SUPER_ADMIN")
                        .requestMatchers(HttpMethod.PATCH, "/api/invoices", "/api/invoices/**", "/api/mailbox", "/api/mailbox/**")
                        .hasAnyRole("STAFF", "ADMIN", "SUPER_ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/invoices", "/api/invoices/**", "/api/mailbox", "/api/mailbox/**")
                        .hasAnyRole("STAFF", "ADMIN", "SUPER_ADMIN")
                        // 10. All remaining authenticated endpoints
                        .anyRequest().authenticated()
                );

        http.authenticationProvider(authenticationProvider());

        http.addFilterBefore(authenticationJwtTokenFilter(), UsernamePasswordAuthenticationFilter.class);
        http.addFilterAfter(apiFirewallFilter(), AuthTokenFilter.class);

        return http.build();
    }
}
