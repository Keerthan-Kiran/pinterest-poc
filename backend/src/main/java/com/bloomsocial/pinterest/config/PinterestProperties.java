package com.bloomsocial.pinterest.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Mirrors the shape of BloomSocial's per-provider properties classes
 * ({@code ThreadsProperties}, {@code XProperties}, …): one {@code @ConfigurationProperties}
 * bean per provider, defaults inline, secrets injected from the environment.
 *
 * <p>This class is merge-ready as-is — it is the one file that needs no change when the POC
 * moves into the main backend.
 */
@Configuration
@ConfigurationProperties(prefix = "pinterest")
@Getter
@Setter
public class PinterestProperties {

    private String clientId;
    private String clientSecret;
    private String redirectUri;
    /**
     * {@code boards:write} is required even though the POC never creates or edits a board:
     * Pinterest treats {@code POST /v5/pins} as a write to the destination board, and rejects it
     * with {@code Missing: ['boards:write']} otherwise.
     */
    private String scopes = "user_accounts:read,boards:read,boards:write,pins:read,pins:write";

    /**
     * Sandbox by default: an app with Pinterest <em>Trial</em> access may not create Pins in
     * production, so sandbox is the only environment where connect-and-post runs end to end.
     *
     * <p>Sandbox has its own initially-empty account — real boards and Pins are not visible there,
     * and a board must be created first. Tokens are not portable between environments, so switching
     * requires a reconnect. Move to {@code https://api.pinterest.com} once the app has Standard
     * access.
     */
    private String apiBase = "https://api-sandbox.pinterest.com";

    /** Always {@code www.pinterest.com}; the authorize page has no sandbox variant. */
    private String authBase = "https://www.pinterest.com";

    private boolean continuousRefresh = true;

    private OAuth oauth = new OAuth();

    @Getter
    @Setter
    public static class OAuth {
        private int stateTtlMinutes = 10;
    }

    /** True once both halves of the client credential are present. */
    public boolean isConfigured() {
        return clientId != null && !clientId.isBlank()
                && clientSecret != null && !clientSecret.isBlank();
    }
}
