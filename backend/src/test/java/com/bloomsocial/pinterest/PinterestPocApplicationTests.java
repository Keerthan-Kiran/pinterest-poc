package com.bloomsocial.pinterest;

import com.bloomsocial.pinterest.config.PinterestProperties;
import com.bloomsocial.pinterest.service.TokenStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Boot smoke test. Its real job is catching wiring mistakes that unit tests cannot see —
 * a missing bean, a bad {@code @ConfigurationProperties} binding, a broken security chain.
 *
 * <p>Runs with no Pinterest credentials on purpose: the app must start and serve
 * {@code /api/auth/pinterest/status} even when unconfigured, so the UI can say "not configured"
 * rather than failing to load.
 */
@SpringBootTest
@TestPropertySource(properties = {
        "pinterest.client-id=",
        "pinterest.client-secret=",
        "app.token-store-path=${java.io.tmpdir}/pinterest-poc-test-accounts.json"
})
class PinterestPocApplicationTests {

    @Autowired
    private PinterestProperties properties;

    @Autowired
    private TokenStore tokenStore;

    @Test
    void contextLoadsWithoutCredentials() {
        assertThat(properties.isConfigured()).isFalse();
        assertThat(tokenStore).isNotNull();
    }

    /**
     * Sandbox is the default because Pinterest refuses Pin creation in production for apps with
     * Trial access ("Apps with Trial access may not create Pins in production… use API Sandbox
     * instead"). For a connect-and-post POC that makes sandbox the only environment where the whole
     * flow runs.
     *
     * <p>This flipped to production mid-development, on the reasoning that sandbox's empty account
     * made a working integration look broken. That was treating the symptom: the real problem was
     * that sandbox could not be bootstrapped, which board creation now solves.
     */
    @Test
    void defaultsPointAtSandboxBecauseTrialAccessCannotPostToProduction() {
        assertThat(properties.getApiBase()).isEqualTo("https://api-sandbox.pinterest.com");
        // The authorize page has no sandbox variant — it is always www.pinterest.com.
        assertThat(properties.getAuthBase()).isEqualTo("https://www.pinterest.com");
    }

    /**
     * {@code boards:write} was originally left out as deliberate under-scoping — the POC never
     * creates or edits a board. That reasoning was wrong: Pinterest treats {@code POST /v5/pins} as
     * a write to the destination board and rejects it with 401
     * {@code Missing: ['boards:write']}, even with {@code pins:write} granted.
     */
    @Test
    void everyScopeNeededToCreateAPinIsRequested() {
        assertThat(properties.getScopes())
                .contains("user_accounts:read", "boards:read", "boards:write", "pins:read", "pins:write");
    }
}
