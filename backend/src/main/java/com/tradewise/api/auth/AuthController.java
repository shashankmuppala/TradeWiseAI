package com.tradewise.api.auth;

import com.tradewise.security.LoginService;
import com.tradewise.security.LoginService.Blocked;
import com.tradewise.security.LoginService.Rejected;
import com.tradewise.security.LoginService.Succeeded;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

    private final LoginService loginService;
    private final SecurityContextRepository contextRepository;
    private final SecurityContextHolderStrategy contextHolder = SecurityContextHolder.getContextHolderStrategy();

    AuthController(LoginService loginService, SecurityContextRepository contextRepository) {
        this.loginService = loginService;
        this.contextRepository = contextRepository;
    }

    @GetMapping("/csrf")
    CsrfTokenResponse csrf(CsrfToken token) {
        return new CsrfTokenResponse(token.getHeaderName(), token.getToken());
    }

    @PostMapping("/login")
    ResponseEntity<?> login(@Valid @RequestBody LoginRequest login, HttpServletRequest request,
            HttpServletResponse response) {
        return switch (loginService.login(login.username(), login.password())) {
            case Succeeded(Authentication authentication) -> {
                if (request.getSession(false) != null) {
                    request.changeSessionId();
                }
                SecurityContext context = contextHolder.createEmptyContext();
                context.setAuthentication(authentication);
                contextHolder.setContext(context);
                contextRepository.saveContext(context, request, response);
                yield ResponseEntity.ok(CurrentUserResponse.from(authentication));
            }
            case Rejected() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(problem(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS", "Invalid username or password."));
            case Blocked(var retryAfter) -> ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header(HttpHeaders.RETRY_AFTER, Long.toString(Math.max(1, retryAfter.toSeconds())))
                    .body(problem(HttpStatus.TOO_MANY_REQUESTS, "LOGIN_RATE_LIMITED",
                            "Too many failed login attempts. Try again later."));
        };
    }

    @GetMapping("/me")
    CurrentUserResponse me(Authentication authentication) {
        return CurrentUserResponse.from(authentication);
    }

    private static ProblemDetail problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return problem;
    }

    record CsrfTokenResponse(String headerName, String token) {
    }

    record CurrentUserResponse(String username, List<String> roles) {

        static CurrentUserResponse from(Authentication authentication) {
            return new CurrentUserResponse(authentication.getName(),
                    authentication.getAuthorities().stream()
                            .map(GrantedAuthority::getAuthority)
                            .filter(authority -> authority.startsWith("ROLE_"))
                            .sorted()
                            .toList());
        }
    }
}
