package com.bloomsocial.pinterest.dto;

import com.bloomsocial.pinterest.model.PinterestAccount;

import java.time.Instant;

/**
 * The connected account as the UI sees it. Deliberately carries no token field — the access and
 * refresh tokens never leave the backend.
 */
public record PinterestAccountResponse(
        String accountId,
        String username,
        String accountType,
        String profileImage,
        String websiteUrl,
        String scopes,
        Instant connectedAt,
        Instant expiresAt,
        boolean accessTokenExpired,
        boolean reconnectRequired) {

    public static PinterestAccountResponse from(PinterestAccount account) {
        Instant now = Instant.now();
        return new PinterestAccountResponse(
                account.getAccountId(),
                account.getUsername(),
                account.getAccountType(),
                account.getProfileImage(),
                account.getWebsiteUrl(),
                account.getScopes(),
                account.getConnectedAt(),
                account.getExpiresAt(),
                account.needsRefresh(now),
                // An expired access token is routine — it gets refreshed on the next call. Only a
                // dead refresh token actually forces the user back through the connect flow.
                account.refreshTokenExpired(now));
    }
}
