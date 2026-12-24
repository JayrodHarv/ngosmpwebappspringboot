package com.jayrodharv.ngosmpwebappspringboot.config;

import com.jayrodharv.ngosmpwebappspringboot.service.UserService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.filter.OncePerRequestFilter;

/** Apply permission changes even to sessions opened before a staff action. */
@RequiredArgsConstructor
final class AccessRefreshFilter extends OncePerRequestFilter {
    private final UserService users;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath();
        return path.startsWith("/css/") || path.startsWith("/js/") || path.startsWith("/images/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof CustomUserDetails previous) {
            try {
                var player = users.refresh(previous);
                var current = UsernamePasswordAuthenticationToken.authenticated(player, null, player.getAuthorities());
                current.setDetails(auth.getDetails());
                // Avoid mutating the context shared with concurrent requests.
                var context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(current);
                SecurityContextHolder.setContext(context);
            } catch (LockedException ex) {
                new SecurityContextLogoutHandler().logout(request, response, auth);
            }
        }
        chain.doFilter(request, response);
    }
}
