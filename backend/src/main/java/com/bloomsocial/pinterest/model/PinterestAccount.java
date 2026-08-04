package com.bloomsocial.pinterest.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Duration;
import java.time.Instant;

/**
 * One connected Pinterest account, as persisted by {@link com.bloomsocial.pinterest.service.TokenStore}.
 *
 * <p>Field-for-field this is the subset of BloomSocial's {@code social_accounts} row that Pinterest
 * needs — {@code provider}, {@code accountId}, {@code displayName}, {@code accessToken},
 * {@code refreshToken}, {@code expiresAt} — plus the two Pinterest extras ({@code accountType},
 * {@code profileImage}) that BloomSocial keeps in the row's {@code metadata} column.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class PinterestAccount {

    /** Pinterest's own account id, from {@code GET /v5/user_account}. */
    private String accountId;
    private String username;
    private String accountType;
    private String profileImage;
    private String websiteUrl;

    private String accessToken;
    private String refreshToken;

    /** When {@link #accessToken} stops working. Pinterest access tokens last 30 days. */
    private Instant expiresAt;
    /** When {@link #refreshToken} stops working — a year out, and the point of no return. */
    private Instant refreshTokenExpiresAt;

    /** Space-separated scopes Pinterest actually granted, which can be narrower than requested. */
    private String scopes;

    private Instant connectedAt;
    private Instant updatedAt;

    /**
     * Refresh a minute early rather than let a request fail on a token that expires mid-flight.
     */
    public boolean needsRefresh(Instant now) {
        return expiresAt == null || expiresAt.minus(Duration.ofMinutes(1)).isBefore(now);
    }

    /** Past this point no refresh can save the account and the user has to reconnect. */
    public boolean refreshTokenExpired(Instant now) {
        return refreshTokenExpiresAt != null && refreshTokenExpiresAt.isBefore(now);
    }
}
