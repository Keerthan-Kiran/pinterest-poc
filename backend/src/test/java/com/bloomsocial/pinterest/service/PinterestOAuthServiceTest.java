package com.bloomsocial.pinterest.service;

import com.bloomsocial.pinterest.client.PinterestClient;
import com.bloomsocial.pinterest.config.PinterestProperties;
import com.bloomsocial.pinterest.dto.AuthUrlResponse;
import com.bloomsocial.pinterest.dto.TokenResponse;
import com.bloomsocial.pinterest.exception.PinterestApiException;
import com.bloomsocial.pinterest.model.PinterestAccount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PinterestOAuthServiceTest {

    private static final String FRONTEND = "http://localhost:5174";

    @Mock
    private PinterestClient client;
    @Mock
    private TokenStore tokenStore;

    private PinterestProperties properties;
    private PinterestOAuthService service;

    @BeforeEach
    void setUp() {
        properties = new PinterestProperties();
        properties.setClientId("client-id");
        properties.setClientSecret("client-secret");
        properties.setRedirectUri("http://localhost:8081/api/auth/pinterest/callback");
        properties.setScopes("user_accounts:read,boards:read,pins:read,pins:write");
        service = new PinterestOAuthService(properties, client, tokenStore, FRONTEND);
    }

    // ------------------------------------------------------------------
    // Authorization URL
    // ------------------------------------------------------------------

    @Test
    void authorizationUrlCarriesEverythingPinterestRequires() {
        AuthUrlResponse response = service.createAuthorizationUrl();

        assertThat(response.url()).startsWith("https://www.pinterest.com/oauth/?");
        assertThat(response.url()).contains("client_id=client-id");
        assertThat(response.url()).contains("response_type=code");
        assertThat(response.url()).contains("state=" + response.state());

        // The redirect_uri and scopes must survive encoding intact — a mismatch here is the single
        // most common cause of Pinterest rejecting the authorize request.
        String decoded = URLDecoder.decode(response.url(), StandardCharsets.UTF_8);
        assertThat(decoded).contains("redirect_uri=http://localhost:8081/api/auth/pinterest/callback");
        assertThat(decoded).contains("scope=user_accounts:read,boards:read,pins:read,pins:write");
    }

    @Test
    void refusesToStartTheFlowWithoutCredentials() {
        properties.setClientId("");

        assertThatThrownBy(() -> service.createAuthorizationUrl())
                .isInstanceOf(PinterestApiException.class)
                .hasMessageContaining("not configured");
    }

    // ------------------------------------------------------------------
    // Callback
    // ------------------------------------------------------------------

    @Test
    void aSuccessfulCallbackStoresTheAccountAndRedirectsHome() {
        String state = service.createAuthorizationUrl().state();
        when(client.exchangeCode("the-code")).thenReturn(new TokenResponse(
                "access-token", "refresh-token", "bearer", 2592000L, 31536000L,
                "user_accounts:read boards:read pins:read pins:write"));
        when(client.fetchUserAccount("access-token")).thenReturn(Map.of(
                "id", "acct-9", "username", "bloomsocial", "account_type", "BUSINESS",
                "profile_image", "https://img.example/avatar.png"));

        String redirect = service.handleCallback("the-code", state);

        assertThat(redirect).isEqualTo(FRONTEND + "/pinterest/callback?status=success");

        ArgumentCaptor<PinterestAccount> saved = ArgumentCaptor.forClass(PinterestAccount.class);
        verify(tokenStore).save(saved.capture());
        PinterestAccount account = saved.getValue();
        assertThat(account.getAccountId()).isEqualTo("acct-9");
        assertThat(account.getUsername()).isEqualTo("bloomsocial");
        assertThat(account.getAccessToken()).isEqualTo("access-token");
        assertThat(account.getRefreshToken()).isEqualTo("refresh-token");
        assertThat(account.getExpiresAt()).isAfter(Instant.now().plus(Duration.ofDays(29)));
        assertThat(account.getRefreshTokenExpiresAt()).isAfter(Instant.now().plus(Duration.ofDays(364)));
    }

    @Test
    void aStateIsSingleUseSoAReplayedCallbackCannotConnectTwice() {
        String state = service.createAuthorizationUrl().state();
        when(client.exchangeCode("the-code")).thenReturn(new TokenResponse(
                "access-token", "refresh-token", "bearer", 2592000L, 31536000L, "pins:write"));
        when(client.fetchUserAccount(anyString())).thenReturn(Map.of("id", "acct-9"));

        assertThat(service.handleCallback("the-code", state)).contains("status=success");

        String replay = service.handleCallback("the-code", state);
        assertThat(replay).contains("status=failed");
        assertThat(replay).contains("Unknown");
    }

    @Test
    void anUnknownStateIsRejected() {
        String redirect = service.handleCallback("the-code", "never-issued");

        assertThat(redirect).contains("status=failed");
        verify(tokenStore, never()).save(any());
    }

    @Test
    void anExpiredStateIsRejected() {
        properties.getOauth().setStateTtlMinutes(0);
        String state = service.createAuthorizationUrl().state();

        String redirect = service.handleCallback("the-code", state);

        assertThat(redirect).contains("status=failed");
        verify(tokenStore, never()).save(any());
    }

    @Test
    void aFailedTokenExchangeRedirectsWithTheReasonRatherThanThrowing() {
        String state = service.createAuthorizationUrl().state();
        when(client.exchangeCode("the-code"))
                .thenThrow(PinterestApiException.reconnectRequired("Authentication failed."));

        String redirect = service.handleCallback("the-code", state);

        // The user's browser is sitting on this URL, so the error has to arrive as a page, not a 500.
        assertThat(redirect).startsWith(FRONTEND + "/pinterest/callback?status=failed");
        assertThat(redirect).contains("message=");
        verify(tokenStore, never()).save(any());
    }

    @Test
    void anAccountWithNoIdIsNotStored() {
        String state = service.createAuthorizationUrl().state();
        when(client.exchangeCode("the-code")).thenReturn(new TokenResponse(
                "access-token", "refresh-token", "bearer", 2592000L, 31536000L, "pins:write"));
        when(client.fetchUserAccount(anyString())).thenReturn(Map.of("username", "bloomsocial"));

        assertThat(service.handleCallback("the-code", state)).contains("status=failed");
        verify(tokenStore, never()).save(any());
    }

    // ------------------------------------------------------------------
    // Token refresh
    // ------------------------------------------------------------------

    @Test
    void aLiveTokenIsUsedAsIsWithoutCallingPinterest() {
        PinterestAccount account = account(Instant.now().plus(Duration.ofDays(10)));

        assertThat(service.getValidAccessToken(account)).isEqualTo("access-token");
        verify(client, never()).refreshToken(anyString());
    }

    @Test
    void anExpiredTokenIsRefreshedAndTheNewOneStored() {
        PinterestAccount account = account(Instant.now().minus(Duration.ofMinutes(5)));
        when(client.refreshToken("refresh-token")).thenReturn(new TokenResponse(
                "new-access", "new-refresh", "bearer", 2592000L, 31536000L, "pins:write"));

        assertThat(service.getValidAccessToken(account)).isEqualTo("new-access");
        assertThat(account.getRefreshToken()).isEqualTo("new-refresh");
        assertThat(account.getExpiresAt()).isAfter(Instant.now().plus(Duration.ofDays(29)));
        verify(tokenStore).save(account);
    }

    @Test
    void aTokenAboutToExpireIsRefreshedEarlyRatherThanFailingMidRequest() {
        PinterestAccount account = account(Instant.now().plus(Duration.ofSeconds(20)));
        when(client.refreshToken("refresh-token")).thenReturn(new TokenResponse(
                "new-access", null, "bearer", 2592000L, null, null));

        assertThat(service.getValidAccessToken(account)).isEqualTo("new-access");
    }

    @Test
    void aRefreshThatReturnsNoNewRefreshTokenKeepsTheExistingOne() {
        // Non-rotating refresh: overwriting refreshToken with null here would strand the account.
        PinterestAccount account = account(Instant.now().minus(Duration.ofMinutes(5)));
        Instant originalRefreshExpiry = account.getRefreshTokenExpiresAt();
        when(client.refreshToken("refresh-token")).thenReturn(new TokenResponse(
                "new-access", null, "bearer", 2592000L, null, null));

        service.getValidAccessToken(account);

        assertThat(account.getRefreshToken()).isEqualTo("refresh-token");
        assertThat(account.getRefreshTokenExpiresAt()).isEqualTo(originalRefreshExpiry);
    }

    @Test
    void anExpiredRefreshTokenDemandsAReconnectInsteadOfCallingPinterest() {
        PinterestAccount account = account(Instant.now().minus(Duration.ofMinutes(5)));
        account.setRefreshTokenExpiresAt(Instant.now().minus(Duration.ofDays(1)));

        assertThatThrownBy(() -> service.getValidAccessToken(account))
                .isInstanceOf(PinterestApiException.class)
                .satisfies(ex -> assertThat(((PinterestApiException) ex).isReconnectRequired()).isTrue());
        verify(client, never()).refreshToken(anyString());
    }

    @Test
    void anAccountWithNoRefreshTokenDemandsAReconnect() {
        PinterestAccount account = account(Instant.now().minus(Duration.ofMinutes(5)));
        account.setRefreshToken(null);

        assertThatThrownBy(() -> service.getValidAccessToken(account))
                .isInstanceOf(PinterestApiException.class)
                .satisfies(ex -> assertThat(((PinterestApiException) ex).isReconnectRequired()).isTrue());
    }

    // ------------------------------------------------------------------
    // Account lookup
    // ------------------------------------------------------------------

    @Test
    void theSingleConnectedAccountIsUsedWhenTheCallerNamesNone() {
        PinterestAccount account = account(Instant.now().plus(Duration.ofDays(1)));
        when(tokenStore.findFirst()).thenReturn(Optional.of(account));

        assertThat(service.requireConnectedAccount(null)).isSameAs(account);
    }

    @Test
    void askingForBoardsWithNothingConnectedSaysSoClearly() {
        when(tokenStore.findFirst()).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.requireConnectedAccount(null))
                .isInstanceOf(PinterestApiException.class)
                .hasMessageContaining("No Pinterest account is connected");
    }

    private PinterestAccount account(Instant expiresAt) {
        return PinterestAccount.builder()
                .accountId("acct-9")
                .accessToken("access-token")
                .refreshToken("refresh-token")
                .expiresAt(expiresAt)
                .refreshTokenExpiresAt(Instant.now().plus(Duration.ofDays(300)))
                .build();
    }
}
