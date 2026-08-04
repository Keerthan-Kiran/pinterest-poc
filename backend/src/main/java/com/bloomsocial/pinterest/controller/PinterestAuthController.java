package com.bloomsocial.pinterest.controller;

import com.bloomsocial.pinterest.dto.AuthUrlResponse;
import com.bloomsocial.pinterest.dto.ConnectionStatusResponse;
import com.bloomsocial.pinterest.service.PinterestOAuthService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.Map;

/**
 * The connect flow's HTTP surface. Path matches the main backend's convention
 * ({@code /api/auth/{provider}/…}) so the frontend calls look the same after merging.
 */
@RestController
@RequestMapping("/api/auth/pinterest")
@Slf4j
public class PinterestAuthController {

    private final PinterestOAuthService oauthService;
    private final String frontendUrl;

    public PinterestAuthController(PinterestOAuthService oauthService,
                                   @Value("${app.frontend-url}") String frontendUrl) {
        this.oauthService = oauthService;
        this.frontendUrl = frontendUrl;
    }

    /** Step 1: the URL to open in the browser. */
    @GetMapping("/login-url")
    public ResponseEntity<AuthUrlResponse> loginUrl() {
        return ResponseEntity.ok(oauthService.createAuthorizationUrl());
    }

    /**
     * Step 2: Pinterest redirects the browser here.
     *
     * <p>Always a 302 back to the frontend, never a JSON body — the user's browser is sitting on
     * this URL, so an error has to arrive somewhere they can read it.
     */
    @GetMapping("/callback")
    public ResponseEntity<Void> callback(
            @RequestParam(value = "code", required = false) String code,
            @RequestParam(value = "state", required = false) String state,
            @RequestParam(value = "error", required = false) String error,
            @RequestParam(value = "error_description", required = false) String errorDescription) {

        if (error != null || code == null || code.isBlank()) {
            // The usual cause is the user clicking "Cancel" on Pinterest's consent screen.
            log.warn("Pinterest OAuth callback returned an error: {} ({})", error, errorDescription);
            String message = errorDescription != null ? errorDescription
                    : (error != null ? error : "Pinterest did not return an authorization code");
            return redirect(UriComponentsBuilder.fromUriString(frontendUrl)
                    .path("/pinterest/callback")
                    .queryParam("status", "failed")
                    .queryParam("message", message)
                    .build().encode().toUriString());
        }

        return redirect(oauthService.handleCallback(code, state));
    }

    /** Whether the app has credentials, whether an account is connected, and which host we hit. */
    @GetMapping("/status")
    public ResponseEntity<ConnectionStatusResponse> status() {
        return ResponseEntity.ok(oauthService.status());
    }

    /** Forgets the stored tokens locally. Pinterest v5 has no revocation endpoint to call. */
    @DeleteMapping("/disconnect")
    public ResponseEntity<Map<String, Object>> disconnect(
            @RequestParam(value = "accountId", required = false) String accountId) {
        boolean removed = oauthService.disconnect(accountId);
        return ResponseEntity.ok(Map.of(
                "disconnected", removed,
                "message", removed
                        ? "Pinterest account disconnected. Remove the app from your Pinterest settings to revoke the grant."
                        : "No Pinterest account was connected."));
    }

    private ResponseEntity<Void> redirect(String location) {
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(location)).build();
    }
}
