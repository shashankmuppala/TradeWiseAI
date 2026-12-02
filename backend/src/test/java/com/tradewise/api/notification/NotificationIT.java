package com.tradewise.api.notification;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tradewise.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class NotificationIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    NotificationService notifications;

    @Test
    void aNoTradeIsDroppedADuplicateIsSentOnceAndFailureStaysVisible() throws Exception {
        org.assertj.core.api.Assertions.assertThat(notifications.enqueue("SCAN", "idea-1", "no", "NO_TRADE")).isZero();
        org.assertj.core.api.Assertions.assertThat(notifications.enqueue("SCAN", "idea-1", "Reliance swing", "BUY")).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThat(notifications.enqueue("SCAN", "idea-1", "Reliance swing", "BUY")).isZero();
        notifications.dispatch(false);
        notifications.dispatch(false);
        notifications.dispatch(false);
        mvc.perform(get("/api/v1/notifications").with(user(IntegrationTest.OWNER).roles("OWNER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("FAILED"))
                .andExpect(jsonPath("$[0].attempts").value(3));
    }
}
