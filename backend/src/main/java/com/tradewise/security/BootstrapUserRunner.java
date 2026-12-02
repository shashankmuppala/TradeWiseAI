package com.tradewise.security;

import com.tradewise.audit.AuditEntry;
import com.tradewise.audit.AuditService;
import com.tradewise.common.ClockPort;
import java.util.Map;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates the single dashboard user on first start from {@code tradewise.security.bootstrap.*}. There is no
 * default password: without bootstrap credentials and with no existing user, nobody can log in.
 */
@Component
class BootstrapUserRunner implements ApplicationRunner {

    static final int MIN_PASSWORD_LENGTH = 12;

    private static final Logger log = LoggerFactory.getLogger(BootstrapUserRunner.class);
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9._-]{3,64}");

    private final AppUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final SecurityProperties properties;
    private final AuditService audit;
    private final ClockPort clock;

    BootstrapUserRunner(AppUserRepository users, PasswordEncoder passwordEncoder, SecurityProperties properties,
            AuditService audit, ClockPort clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
        this.audit = audit;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        SecurityProperties.Bootstrap bootstrap = properties.bootstrap();
        if (users.count() > 0) {
            if (bootstrap.isConfigured()) {
                log.warn("A user already exists; bootstrap credentials are ignored. Remove "
                        + "TRADEWISE_BOOTSTRAP_USERNAME and TRADEWISE_BOOTSTRAP_PASSWORD from your environment.");
            }
            return;
        }
        if (!bootstrap.isConfigured()) {
            log.warn("No user exists. Set TRADEWISE_BOOTSTRAP_USERNAME and TRADEWISE_BOOTSTRAP_PASSWORD "
                    + "for the first start to create one.");
            return;
        }
        String username = bootstrap.username().strip();
        if (!USERNAME.matcher(username).matches()) {
            throw new IllegalStateException("Bootstrap username must be 3-64 characters of letters, digits, . _ -");
        }
        if (bootstrap.password().length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException(
                    "Bootstrap password must be at least " + MIN_PASSWORD_LENGTH + " characters");
        }
        users.save(new AppUser(username, passwordEncoder.encode(bootstrap.password()), clock.now()));
        audit.record(AuditEntry.system("USER_BOOTSTRAPPED", Map.of("username", username)));
        log.info("Created dashboard user '{}'. Remove the bootstrap credentials from your environment now.",
                username);
    }
}
