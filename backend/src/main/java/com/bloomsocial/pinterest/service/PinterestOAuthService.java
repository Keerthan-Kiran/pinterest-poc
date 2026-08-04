package com.bloomsocial.pinterest.service;

import com.bloomsocial.pinterest.client.PinterestClient;
import com.bloomsocial.pinterest.config.PinterestProperties;
import com.bloomsocial.pinterest.dto.AuthUrlResponse;
import com.bloomsocial.pinterest.dto.ConnectionStatusResponse;
import com.bloomsocial.pinterest.dto.PinterestAccountResponse;
import com.bloomsocial.pinterest.dto.TokenResponse;
import com.bloomsocial.pinterest.exception.PinterestApiException;
import com.bloomsocial.pinterest.model.PinterestAccount;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The connect flow, end to end: build the authorize URL, handle the callback, and keep the stored
 * access token alive afterwards.
 *
 * <p>Mirrors {@code ThreadsOAuthService} / {@code XOAuthService} in the main backend, with two
 * deliberate differences. There is no {@code userId} (nothing to scope accounts by in a POC) and
 * no {@code PlanService} limit check — both come back on merge, and both are additive.
 */
@Service
@Slf4j
public class PinterestOAuthService {

    /** Pinterest's documented access-token lifetime, used only when a response omits expires_in. */
    private static final Duration DEFAULT_ACCESS_TOKEN_LIFETIME = Duration.ofDays(30);
    private static final Duration DEFAULT_REFRESH_TOKEN_LIFETIME = Duration.ofDays(365);

    private final PinterestProperties properties;
    private final PinterestClient client;
    private final TokenStore tokenStore;
    private final String frontendUrl;

    /**
     * In-flight OAuth states. In-memory is right for a POC — a restart mid-flow just means the user
     * clicks Connect again. BloomSocial keeps the same structure, so this ports unchanged.
     */
    private final Map<String, Instant> stateStore = new ConcurrentHashMap<>();

    public PinterestOAuthService(PinterestProperties properties,
                                 PinterestClient client,
                                 TokenStore tokenStore,
                                 @Value("${app.frontend-url}") String frontendUrl) {
        this.properties = properties;
        this.client = client;
        this.tokenStore = tokenStore;
        this.frontendUrl = frontendUrl;
    }

    // ------------------------------------------------------------------
    // Step 1 — send the browser to Pinterest
    // ------------------------------------------------------------------

    public AuthUrlResponse createAuthorizationUrl() {
        requireConfigured();
        pruneExpiredStates();

        String state = UUID.randomUUID().toString();
        stateStore.put(state, Instant.now());

        // Built by hand rather than with UriComponentsBuilder query params because Pinterest's
        // authorize page is strict about the redirect_uri matching byte-for-byte what is registered
        // in the app dashboard, and encoding it ourselves keeps that under our control.
        String url = properties.getAuthBase() + "/oauth/"
                + "?client_id=" + encode(properties.getClientId())
                + "&redirect_uri=" + encode(properties.getRedirectUri())
                + "&response_type=code"
                + "&scope=" + encode(properties.getScopes())
                + "&state=" + encode(state);

        log.info("Created Pinterest authorization URL (state={}, sandbox={})", state, isSandbox());
        return new AuthUrlResponse(url, state);
    }

    // ------------------------------------------------------------------
    // Step 2 — handle the redirect back from Pinterest
    // ------------------------------------------------------------------

    /**
     * Exchanges the code, reads the account profile, and stores the result.
     *
     * @return the frontend URL to redirect the browser to, carrying the outcome as a query param
     */
    public String handleCallback(String code, String state) {
        try {
            validateState(state);

            TokenResponse token = client.exchangeCode(code);
            Map<String, Object> profile = client.fetchUserAccount(token.accessToken());

            Instant now = Instant.now();
            PinterestAccount account = PinterestAccount.builder()
                    .accountId(text(profile, "id"))
                    .username(text(profile, "username"))
                    .accountType(text(profile, "account_type"))
                    .profileImage(text(profile, "profile_image"))
                    .websiteUrl(text(profile, "website_url"))
                    .accessToken(token.accessToken())
                    .refreshToken(token.refreshToken())
                    .expiresAt(now.plus(lifetime(token.expiresIn(), DEFAULT_ACCESS_TOKEN_LIFETIME)))
                    .refreshTokenExpiresAt(now.plus(lifetime(
                            token.refreshTokenExpiresIn(), DEFAULT_REFRESH_TOKEN_LIFETIME)))
                    .scopes(token.scope() != null ? token.scope() : properties.getScopes())
                    .connectedAt(now)
                    .build();

            if (account.getAccountId() == null || account.getAccountId().isBlank()) {
                // Pinterest's user_account response has always carried an id; if it ever does not,
                // storing the account would give us a row we can never look up again.
                log.error("Pinterest user_account returned no id: {}", profile);
                return callbackRedirect("failed", "Pinterest did not return an account id");
            }

            tokenStore.save(account);
            log.info("Connected Pinterest account {} (@{}), scopes={}",
                    account.getAccountId(), account.getUsername(), account.getScopes());

            warnOnMissingScopes(account);
            return callbackRedirect("success", null);

        } catch (PinterestApiException ex) {
            log.error("Pinterest OAuth callback failed: {}", ex.getMessage());
            return callbackRedirect("failed", ex.getMessage());
        } catch (Exception ex) {
            log.error("Pinterest OAuth callback failed unexpectedly: {}", ex.getMessage(), ex);
            return callbackRedirect("failed", ex.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // Step 3 — keep the stored token usable
    // ------------------------------------------------------------------

    /**
     * The single entry point every Pinterest read or write goes through.
     *
     * <p>Refreshes in place when the access token is at or near expiry, so callers never have to
     * think about token lifetime. Throws with {@code reconnectRequired} set when nothing short of
     * running the connect flow again will help.
     */
    public String getValidAccessToken(PinterestAccount account) {
        Instant now = Instant.now();
        if (!account.needsRefresh(now)) {
            return account.getAccessToken();
        }
        if (account.getRefreshToken() == null || account.getRefreshToken().isBlank()) {
            throw PinterestApiException.reconnectRequired(
                    "The stored Pinterest token has expired and there is no refresh token. Reconnect the account.");
        }
        if (account.refreshTokenExpired(now)) {
            throw PinterestApiException.reconnectRequired(
                    "The Pinterest refresh token has expired. Reconnect the account.");
        }

        log.info("Refreshing Pinterest access token for account {}", account.getAccountId());
        TokenResponse token = client.refreshToken(account.getRefreshToken());

        account.setAccessToken(token.accessToken());
        account.setExpiresAt(now.plus(lifetime(token.expiresIn(), DEFAULT_ACCESS_TOKEN_LIFETIME)));
        // Only rotate the refresh token when Pinterest actually sends a new one. Overwriting it
        // with null on a non-rotating refresh would strand the account.
        if (token.refreshToken() != null && !token.refreshToken().isBlank()) {
            account.setRefreshToken(token.refreshToken());
            account.setRefreshTokenExpiresAt(now.plus(lifetime(
                    token.refreshTokenExpiresIn(), DEFAULT_REFRESH_TOKEN_LIFETIME)));
        }
        if (token.scope() != null && !token.scope().isBlank()) {
            account.setScopes(token.scope());
        }
        tokenStore.save(account);
        return account.getAccessToken();
    }

    /** The account acted on when the caller does not name one. */
    public PinterestAccount requireConnectedAccount(String accountId) {
        Optional<PinterestAccount> account = (accountId == null || accountId.isBlank())
                ? tokenStore.findFirst()
                : tokenStore.findByAccountId(accountId);
        return account.orElseThrow(() -> new PinterestApiException(HttpStatus.NOT_FOUND, null,
                "No Pinterest account is connected. Run the connect flow first."));
    }

    // ------------------------------------------------------------------
    // Status / disconnect
    // ------------------------------------------------------------------

    public ConnectionStatusResponse status() {
        Optional<PinterestAccount> account = tokenStore.findFirst();
        return new ConnectionStatusResponse(
                properties.isConfigured(),
                account.isPresent(),
                isSandbox(),
                properties.getApiBase(),
                properties.getScopes(),
                tokenStore.getStorePath().toString(),
                account.map(PinterestAccountResponse::from).orElse(null));
    }

    /**
     * Forgets the stored tokens.
     *
     * <p>Pinterest v5 exposes no token-revocation endpoint, so this is local only — the grant stays
     * live on Pinterest's side until the user removes the app from their account settings.
     */
    public boolean disconnect(String accountId) {
        PinterestAccount account = requireConnectedAccount(accountId);
        return tokenStore.delete(account.getAccountId());
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private void requireConfigured() {
        if (!properties.isConfigured()) {
            throw new PinterestApiException(HttpStatus.SERVICE_UNAVAILABLE, null,
                    "Pinterest is not configured. Set PINTEREST_CLIENT_ID and PINTEREST_CLIENT_SECRET.");
        }
    }

    private void validateState(String state) {
        if (state == null || state.isBlank()) {
            throw new IllegalArgumentException("Missing Pinterest OAuth state");
        }
        // Single-use: removing it here means a replayed callback cannot mint a second account.
        Instant created = stateStore.remove(state);
        if (created == null) {
            throw new IllegalArgumentException("Unknown Pinterest OAuth state");
        }
        if (created.plus(Duration.ofMinutes(properties.getOauth().getStateTtlMinutes())).isBefore(Instant.now())) {
            throw new IllegalArgumentException("Pinterest OAuth state expired — start the connect flow again");
        }
    }

    /** Abandoned flows would otherwise accumulate for the lifetime of the process. */
    private void pruneExpiredStates() {
        Instant cutoff = Instant.now().minus(Duration.ofMinutes(properties.getOauth().getStateTtlMinutes()));
        stateStore.values().removeIf(created -> created.isBefore(cutoff));
    }

    /**
     * Pinterest grants only the scopes the user's account is eligible for, which can be fewer than
     * requested. Posting then fails much later with a confusing error, so say so at connect time.
     */
    private void warnOnMissingScopes(PinterestAccount account) {
        String granted = account.getScopes() == null ? "" : account.getScopes();
        for (String requested : properties.getScopes().split("[,\\s]+")) {
            if (!requested.isBlank() && !granted.contains(requested)) {
                log.warn("Pinterest did not grant scope '{}' to account {} — granted: {}",
                        requested, account.getAccountId(), granted);
            }
        }
    }

    private String callbackRedirect(String status, String message) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(frontendUrl)
                .path("/pinterest/callback")
                .queryParam("status", status);
        if (message != null && !message.isBlank()) {
            builder.queryParam("message", message);
        }
        return builder.build().encode().toUriString();
    }

    private boolean isSandbox() {
        return properties.getApiBase() != null && properties.getApiBase().contains("sandbox");
    }

    private static Duration lifetime(Long seconds, Duration fallback) {
        return seconds != null && seconds > 0 ? Duration.ofSeconds(seconds) : fallback;
    }

    private static String text(Map<String, Object> source, String key) {
        Object value = source == null ? null : source.get(key);
        return value == null ? null : value.toString();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }
}
