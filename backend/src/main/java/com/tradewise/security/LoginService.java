package com.tradewise.security;

import com.tradewise.audit.AuditEntry;
import com.tradewise.audit.AuditService;
import com.tradewise.common.ClockPort;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LoginService {

    private final AuthenticationManager authenticationManager;
    private final LoginAttemptLimiter limiter;
    private final AppUserRepository users;
    private final AuditService audit;
    private final ClockPort clock;

    LoginService(AuthenticationManager authenticationManager, LoginAttemptLimiter limiter, AppUserRepository users,
            AuditService audit, ClockPort clock) {
        this.authenticationManager = authenticationManager;
        this.limiter = limiter;
        this.users = users;
        this.audit = audit;
        this.clock = clock;
    }

    public sealed interface LoginResult {
    }

    public record Succeeded(Authentication authentication) implements LoginResult {
    }

    public record Rejected() implements LoginResult {
    }

    public record Blocked(Duration retryAfter) implements LoginResult {
    }

    @Transactional
    public LoginResult login(String username, String password) {
        String attempted = truncate(username);
        Optional<Duration> wait = limiter.retryAfter(attempted);
        if (wait.isPresent()) {
            audit.record(AuditEntry.user(attempted, "LOGIN_BLOCKED", Map.of()));
            return new Blocked(wait.get());
        }
        try {
            Authentication authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(attempted, password));
            limiter.recordSuccess(attempted);
            users.findByUsername(authentication.getName()).ifPresent(user -> user.recordLogin(clock.now()));
            audit.record(AuditEntry.user(authentication.getName(), "LOGIN_SUCCEEDED", Map.of()));
            return new Succeeded(authentication);
        } catch (AuthenticationException e) {
            limiter.recordFailure(attempted);
            audit.record(AuditEntry.user(attempted, "LOGIN_FAILED", Map.of("reason", e.getClass().getSimpleName())));
            return new Rejected();
        }
    }

    private static String truncate(String username) {
        String stripped = username.strip();
        return stripped.length() > 64 ? stripped.substring(0, 64) : stripped;
    }
}
