package com.tradewise;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

/** Full application context against Testcontainers; all integration tests share one cached context. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = {
        "tradewise.security.bootstrap.username=" + IntegrationTest.OWNER,
        "tradewise.security.bootstrap.password=" + IntegrationTest.OWNER_PASSWORD
})
public @interface IntegrationTest {

    String OWNER = "owner";
    String OWNER_PASSWORD = "correct-horse-battery-staple";
}
