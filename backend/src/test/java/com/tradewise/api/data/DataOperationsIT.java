package com.tradewise.api.data;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tradewise.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class DataOperationsIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Test
    void loginStaysDisabledAndABackfillCanBeRequested() throws Exception {
        MockHttpSession session = login();

        mvc.perform(get("/api/v1/data/providers").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].provider").value("ANGEL_ONE"))
                .andExpect(jsonPath("$[0].loginEnabled").value(false));

        mvc.perform(post("/api/v1/data/providers/ANGEL_ONE/session").session(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"totp\":\"123456\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROVIDER_LOGIN_DISABLED"));

        long instrumentId = jdbc.sql("""
                INSERT INTO ref.instrument (symbol, exchange, segment, name)
                VALUES ('APICO', 'NSE', 'EQ', 'API test') RETURNING id""")
                .query(Long.class).single();
        mvc.perform(post("/api/v1/data/backfills").session(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"provider":"ANGEL_ONE","instrumentId":%d,"interval":"1d",
                                 "from":"2024-01-01T00:00:00Z","to":"2024-02-01T00:00:00Z"}"""
                                .formatted(instrumentId)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.provider").value("ANGEL_ONE"));
    }

    private MockHttpSession login() throws Exception {
        var result = mvc.perform(post("/api/v1/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + IntegrationTest.OWNER + "\",\"password\":\""
                                + IntegrationTest.OWNER_PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }
}
