package com.trax.eco.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.password.NoOpPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import com.trax.eco.security.jwt.AuthEntryPointJwt;
import com.trax.eco.security.jwt.AuthTokenFilter;
import com.trax.eco.security.services.UserDetailsServiceImpl;

import java.util.Arrays;

@Configuration
@EnableMethodSecurity
public class WebSecurityConfig {
    @Autowired
    UserDetailsServiceImpl userDetailsService;

    @Autowired
    private AuthEntryPointJwt unauthorizedHandler;

    @Bean
    public AuthTokenFilter authenticationJwtTokenFilter() {
        return new AuthTokenFilter();
    }

    @Bean
    public DaoAuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider authProvider = new DaoAuthenticationProvider();
       
        authProvider.setUserDetailsService(userDetailsService);
        // Note: For legacy tables where passwords might be plain text, NoOpPasswordEncoder is used.
        // It's highly recommended to hash passwords using BCrypt.
        authProvider.setPasswordEncoder(passwordEncoder());
   
        return authProvider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration authConfig) throws Exception {
        return authConfig.getAuthenticationManager();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return NoOpPasswordEncoder.getInstance();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        // Cấu hình cho phép TẤT CẢ các nguồn để gỡ lỗi triệt để
        configuration.setAllowedOriginPatterns(Arrays.asList("*"));
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(Arrays.asList("*")); // Cho phép tất cả header
        configuration.setExposedHeaders(Arrays.asList("authorization"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http.csrf(csrf -> csrf.disable())
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .exceptionHandling(exception -> exception.authenticationEntryPoint(unauthorizedHandler))
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            // Security Headers — chống XSS, clickjacking, MIME sniffing
            .headers(headers -> headers
                .contentTypeOptions(cto -> {})           // X-Content-Type-Options: nosniff
                .frameOptions(fo -> fo.deny())           // X-Frame-Options: DENY
                .xssProtection(xss -> xss.headerValue(org.springframework.security.web.header.writers.XXssProtectionHeaderWriter.HeaderValue.ENABLED_MODE_BLOCK))
                .httpStrictTransportSecurity(hsts -> hsts
                    .includeSubDomains(true)
                    .maxAgeInSeconds(31536000))           // HSTS 1 năm
                .cacheControl(cc -> {})                  // Cache-Control: no-cache, no-store
            )
            .authorizeHttpRequests(auth -> 
                auth.requestMatchers("/api/auth/**").permitAll()
                    .requestMatchers("/api/test/**").permitAll()
                    .requestMatchers("/api/customers/**").permitAll()
                    .requestMatchers("/api/coo/import/**").permitAll()
                    .requestMatchers("/api/coo/erp-materials").permitAll()
                    .requestMatchers("/api/files/**").permitAll()
                    .requestMatchers("/api/insw/**").permitAll()
                    .requestMatchers("/api/master-data/**").permitAll()
                    .requestMatchers("/api/dashboard/**").permitAll()
                    .requestMatchers("/api/pending-po/**").permitAll()
                    .requestMatchers("/api/total-tv/**").permitAll()
                    .requestMatchers("/api/f2s/dashboard/**").permitAll()
                    .requestMatchers("/api/app-update/**").permitAll()
                    .requestMatchers("/api/logs/**").permitAll()
                    // Actuator & Admin Client
                    .requestMatchers("/actuator/**").permitAll()
                    .requestMatchers("/api/internal/**").permitAll()
                    // Root path for redirect
                    .requestMatchers("/").permitAll()
                    // Public APIs (no auth needed)
                    .requestMatchers("/api/fabric-wh/check-result").permitAll()
                    .requestMatchers("/api/accessory-wh/check-result").permitAll()
                    .requestMatchers("/api/tcc/config/test-email").permitAll()
                    .requestMatchers("/api/telegram/**").permitAll()
                    // Swagger / OpenAPI docs
                    .requestMatchers("/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**").permitAll()
                    // Mở cổng Public cho Trình duyệt load ảnh bằng thẻ <img> (không có JWT token)
                    .requestMatchers("/api/f2s-delivery/auto/partition-image/**").permitAll()
                    .requestMatchers("/api/rd-items/images/**").permitAll()
                    .requestMatchers("/api/rd-items/options").permitAll()
                    .requestMatchers("/api/clinic/medicine-public").permitAll()
                    // QC Inspection APIs & WebSockets
                    // /api/qc/** (Stack B - QC Mockup cũ) KHÔNG còn permitAll: có endpoint ghi/xoá dữ liệu kiểm vải → bắt buộc JWT
                    .requestMatchers("/api/qc-accessory/**").permitAll()
                    .requestMatchers("/ws-qc/**").permitAll()
                    // QC Dashboard Public APIs
                    .requestMatchers("/api/qcfb/daily-report").permitAll()
                    .requestMatchers("/api/qcfb/report-defect").permitAll()
                    .requestMatchers("/api/qcfb/status-update/**").permitAll()
                    .requestMatchers("/api/qcfb/packing-list/**").permitAll()
                    // Kardex PowerPick Report APIs (authenticated via X-API-KEY in KardexController)
                    .requestMatchers("/api/kardex/**").permitAll()
                    .anyRequest().authenticated()
            );

        http.authenticationProvider(authenticationProvider());
        http.addFilterBefore(authenticationJwtTokenFilter(), UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }
}
