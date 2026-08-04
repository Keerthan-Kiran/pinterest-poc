package com.bloomsocial.pinterest.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Pinterest's {@code POST /v5/oauth/token} response, for both the authorization-code exchange and
 * the refresh.
 *
 * <p>Note the asymmetry on refresh: Pinterest returns a new {@code access_token} but only returns a
 * new {@code refresh_token} when the app is in continuous-refresh mode. When it is absent the
 * existing refresh token stays valid and must be kept.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TokenResponse(
        @JsonProperty("access_token") String accessToken,
        @JsonProperty("refresh_token") String refreshToken,
        @JsonProperty("token_type") String tokenType,
        /** Access-token lifetime in seconds — 30 days at time of writing. */
        @JsonProperty("expires_in") Long expiresIn,
        /** Refresh-token lifetime in seconds — a year. Absent on a non-rotating refresh. */
        @JsonProperty("refresh_token_expires_in") Long refreshTokenExpiresIn,
        /** Space-separated list of what Pinterest actually granted. */
        @JsonProperty("scope") String scope) {
}
