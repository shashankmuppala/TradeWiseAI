package com.tradewise.api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tradewise.IntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

@IntegrationTest
class AuthApiIT {

    private static final Set<String> PUBLIC_ENDPOINTS = Set.of("POST /api/v1/auth/login", "GET /api/v1/auth/csrf");

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping handlerMapping;

    @Test
    void everyNonPublicApiEndpointRequiresAuthentication() throws Exception {
        List<String> checked = new ArrayList<>();
        for (var info : handlerMapping.getHandlerMethods().keySet()) {
            for (String pattern : info.getPatternValues()) {
                if (!pattern.startsWith("/api/")) {
                    continue;
                }
                Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
                for (RequestMethod method : methods.isEmpty() ? Set.of(RequestMethod.GET) : methods) {
                    String endpoint = method + " " + pattern;
                    if (PUBLIC_ENDPOINTS.contains(endpoint)) {
                        continue;
                    }
                    String uri = pattern.replaceAll("\\{[^}]+}", "1");
                    mvc.perform(request(HttpMethod.valueOf(method.name()), uri).with(csrf()))
                            .andExpect(status().isUnauthorized())
                            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
                    checked.add(endpoint);
                }
            }
        }
        assertThat(checked).contains("GET /api/v1/auth/me");
    }

    @Test
    void csrfEndpointIssuesAToken() throws Exception {
        mvc.perform(get("/api/v1/auth/csrf"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.headerName").value("X-CSRF-TOKEN"))
                .andExpect(jsonPath("$.token").isNotEmpty());
    }

    @Test
    void loginWithoutCsrfTokenIsRejected() throws Exception {
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(IntegrationTest.OWNER, IntegrationTest.OWNER_PASSWORD)))
                .andExpect(status().isForbidden());
    }

    @Test
    void loginCreatesASessionAndLogoutEndsIt() throws Exception {
        MockHttpSession session = login(IntegrationTest.OWNER, IntegrationTest.OWNER_PASSWORD);

        mvc.perform(get("/api/v1/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(IntegrationTest.OWNER))
                .andExpect(jsonPath("$.roles[0]").value("ROLE_OWNER"));

        mvc.perform(post("/api/v1/auth/logout").session(session).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/auth/me").session(session))
                .andExpect(status().isUnauthorized());

        Long successes = jdbc.sql("SELECT count(*) FROM ops.audit_event WHERE event_type = 'LOGIN_SUCCEEDED'")
                .query(Long.class).single();
        assertThat(successes).isPositive();
    }

    @Test
    void wrongPasswordIsRejected() throws Exception {
        mvc.perform(loginRequest(IntegrationTest.OWNER, "wrong-password-123"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"));
    }

    @Test
    void repeatedFailuresAreRateLimited() throws Exception {
        String username = "intruder-" + UUID.randomUUID().toString().substring(0, 8);
        for (int attempt = 1; attempt <= 5; attempt++) {
            mvc.perform(loginRequest(username, "guess-" + attempt))
                    .andExpect(status().isUnauthorized());
        }

        mvc.perform(loginRequest(username, "guess-6"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.code").value("LOGIN_RATE_LIMITED"));
    }

    @Test
    void blankCredentialsFailValidation() throws Exception {
        mvc.perform(loginRequest("", ""))
                .andExpect(status().isBadRequest());
    }

    private MockHttpSession login(String username, String password) throws Exception {
        var result = mvc.perform(loginRequest(username, password))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertThat(session).isNotNull();
        return session;
    }

    private static MockHttpServletRequestBuilder loginRequest(String username, String password) {
        return post("/api/v1/auth/login")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(loginJson(username, password));
    }

    private static String loginJson(String username, String password) {
        return "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
    }
}
