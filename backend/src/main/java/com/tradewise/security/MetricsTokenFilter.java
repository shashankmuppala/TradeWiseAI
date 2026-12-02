package com.tradewise.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Lets Prometheus scrape metrics with a bearer token. Session login still works, and a missing or wrong token leaves
 * the request anonymous, which the security rules reject.
 */
final class MetricsTokenFilter extends OncePerRequestFilter {

    private final String expected;

    MetricsTokenFilter(String expected) {
        this.expected = expected == null ? "" : expected;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if ("/actuator/prometheus".equals(request.getRequestURI()) && matches(request.getHeader(HttpHeaders.AUTHORIZATION))) {
            var authentication = new UsernamePasswordAuthenticationToken("metrics", null,
                    List.of(new SimpleGrantedAuthority("ROLE_OWNER")));
            SecurityContextHolder.getContext().setAuthentication(authentication);
        }
        chain.doFilter(request, response);
    }

    private boolean matches(String header) {
        if (expected.isBlank() || header == null || !header.startsWith("Bearer ")) {
            return false;
        }
        byte[] presented = header.substring("Bearer ".length()).getBytes(StandardCharsets.UTF_8);
        byte[] configured = expected.getBytes(StandardCharsets.UTF_8);
        return presented.length == configured.length && MessageDigest.isEqual(presented, configured);
    }
}
