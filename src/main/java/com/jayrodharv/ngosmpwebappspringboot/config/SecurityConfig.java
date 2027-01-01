package com.jayrodharv.ngosmpwebappspringboot.config;

import com.jayrodharv.ngosmpwebappspringboot.service.UserService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerExceptionResolver;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    // ── Beans ──────────────────────────────────────────────────────────────────

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public DaoAuthenticationProvider authProvider(UserService userService,
                                                   PasswordEncoder encoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userService);
        provider.setPasswordEncoder(encoder);
        return provider;
    }

    // ── HTTP Security ─────────────────────────────────────────────────────────

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, UserService users,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver errors) throws Exception {
        var paths = PathPatternRequestMatcher.withDefaults();
        var api = new org.springframework.security.web.util.matcher.OrRequestMatcher(
                paths.matcher("/api/**"), paths.matcher("/posts/{id}/media/**"));
        var login = new LoginUrlAuthenticationEntryPoint("/auth/login");
        http
            .addFilterBefore(new AccessRefreshFilter(users),
                    org.springframework.security.web.authentication.AnonymousAuthenticationFilter.class)
            .exceptionHandling(handler -> handler
                .authenticationEntryPoint((request, response, ex) -> {
                    if (api.matches(request)) {
                        errors.resolveException(request, response, null,
                                new ResponseStatusException(HttpStatus.UNAUTHORIZED));
                    } else {
                        login.commence(request, response, ex);
                    }
                })
                .accessDeniedHandler((request, response, ex) -> {
                    if (api.matches(request)) {
                        errors.resolveException(request, response, null, ex);
                    } else {
                        response.sendError(HttpStatus.FORBIDDEN.value());
                    }
                }))
            .authorizeHttpRequests(auth -> auth
                // Public pages
                .requestMatchers("/", "/feed", "/timeline", "/media/**", "/auth/**", "/css/**", "/js/**", "/images/**",
                                 "/error").permitAll()
                .requestMatchers(HttpMethod.GET, "/posts/{id:[0-9]+}",
                                 "/players/{id:[0-9]+}", "/players/{id:[0-9]+}/avatar").permitAll()
                .requestMatchers("/builds").permitAll()
                .requestMatchers("/builds/new", "/builds/*/edit",
                                 "/builds/*/images/**").authenticated()

                // Vote listing is public; details/voting requires login
                .requestMatchers("/votes").permitAll()
                .requestMatchers("/votes/**").authenticated()
                .requestMatchers("/admin", "/admin/**").hasAuthority("ADMIN_DASHBOARD")
                .requestMatchers("/roles/**", "/users/**").denyAll()
                // Everything else requires authentication
                .anyRequest().authenticated()
            )
            .formLogin(form -> form
                .loginPage("/auth/login")
                .loginProcessingUrl("/auth/login")
                .defaultSuccessUrl("/", true)
                .failureUrl("/auth/login?error=true")
                .permitAll()
            )
            .logout(logout -> logout
                .logoutUrl("/auth/logout")
                .logoutSuccessUrl("/auth/login?logout=true")
                .invalidateHttpSession(true)
                .deleteCookies("JSESSIONID")
                .permitAll()
            )
            .sessionManagement(session -> session
                .maximumSessions(1)
            );

        return http.build();
    }
}
