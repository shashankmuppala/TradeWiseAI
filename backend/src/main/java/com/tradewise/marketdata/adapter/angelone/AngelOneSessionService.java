package com.tradewise.marketdata.adapter.angelone;

import com.tradewise.common.ClockPort;
import com.tradewise.marketdata.ProviderKey;
import com.tradewise.marketdata.ProviderSessionPort;
import com.tradewise.marketdata.SessionStatus;
import com.tradewise.security.crypto.SecretStore;
import com.tradewise.security.crypto.Totp;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Service;

/**
 * Angel One sessions expire daily. Live login is refused unless {@code allowLogin} is set, so credentials are
 * never sent over a network that intercepts the broker's TLS.
 */
@Service
public class AngelOneSessionService implements ProviderSessionPort {

    static final String TOTP_SECRET = "angelone.totp-secret";
    static final Duration SESSION_LENGTH = Duration.ofHours(12);

    private final AngelOneClient client;
    private final AngelOneProperties properties;
    private final AngelOneMarketDataAdapter adapter;
    private final SecretStore secrets;
    private final ClockPort clock;
    private volatile Instant expiresAt;

    public AngelOneSessionService(AngelOneClient client, AngelOneProperties properties,
            AngelOneMarketDataAdapter adapter, SecretStore secrets, ClockPort clock) {
        this.client = client;
        this.properties = properties;
        this.adapter = adapter;
        this.secrets = secrets;
        this.clock = clock;
    }

    @Override
    public ProviderKey providerKey() {
        return ProviderKey.ANGEL_ONE;
    }

    @Override
    public SessionStatus status() {
        Instant expiry = expiresAt;
        boolean active = expiry != null && clock.now().isBefore(expiry);
        return new SessionStatus(active, active ? expiry : null);
    }

    /**
     * @param totpCode the code the user typed; when null, the stored authenticator secret is used
     */
    public SessionStatus login(String totpCode) {
        if (!properties.allowLogin()) {
            throw new LoginDisabledException(
                    "Angel One login is disabled. Set TRADEWISE_ANGELONE_ALLOW_LOGIN=true only on a network "
                            + "that does not intercept angelone.in.");
        }
        String code = totpCode == null || totpCode.isBlank() ? codeFromStoredSecret() : totpCode;
        AngelOneClient.LoginResult result = client.login(properties.apiKey(), properties.clientCode(),
                properties.pin(), code);
        adapter.useToken(result.jwtToken());
        expiresAt = clock.now().plus(SESSION_LENGTH);
        return status();
    }

    @Override
    public void logout() {
        adapter.useToken(null);
        expiresAt = null;
    }

    private String codeFromStoredSecret() {
        String secret = secrets.get(TOTP_SECRET)
                .orElseThrow(() -> new LoginDisabledException(
                        "No authenticator code was supplied and no TOTP secret is stored"));
        return Totp.code(Totp.decodeBase32(secret), clock.now());
    }

    public static final class LoginDisabledException extends RuntimeException {
        public LoginDisabledException(String message) {
            super(message);
        }
    }
}
