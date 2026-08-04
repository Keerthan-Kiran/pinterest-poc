package com.bloomsocial.pinterest.client;

import com.bloomsocial.pinterest.config.PinterestProperties;
import com.bloomsocial.pinterest.dto.TokenResponse;
import com.bloomsocial.pinterest.exception.PinterestApiException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import reactor.core.publisher.Mono;
// Spring Boot 4 ships Jackson 3 — runtime classes under tools.jackson.*, annotations unchanged.
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * All Pinterest HTTP traffic stays behind this adapter — same shape as {@code XClient} and
 * {@code ThreadsClient} in the main backend, so it can be dropped in as-is.
 *
 * <p>Two things about Pinterest v5 worth knowing when reading this:
 * <ul>
 *   <li>The token endpoint authenticates with HTTP Basic ({@code client_id:client_secret}), not
 *       with the credentials in the form body.</li>
 *   <li>Sandbox and production differ only by host. {@code api-sandbox.pinterest.com} accepts the
 *       same paths and the same OAuth flow, but its data is entirely separate — a sandbox token
 *       will not work against production and vice versa.</li>
 * </ul>
 */
@Component
@Slf4j
public class PinterestClient {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final WebClient.Builder webClientBuilder;
    private final PinterestProperties properties;
    private final ObjectMapper objectMapper;

    public PinterestClient(WebClient.Builder webClientBuilder, PinterestProperties properties,
                           ObjectMapper objectMapper) {
        this.webClientBuilder = webClientBuilder;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    private WebClient api() {
        return webClientBuilder.baseUrl(properties.getApiBase()).build();
    }

    // ------------------------------------------------------------------
    // OAuth
    // ------------------------------------------------------------------

    /** Exchange the authorization code from the callback for an access + refresh token pair. */
    public TokenResponse exchangeCode(String code) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("redirect_uri", properties.getRedirectUri());
        if (properties.isContinuousRefresh()) {
            form.add("continuous_refresh", "true");
        }
        return postToken(form, "authorization code exchange");
    }

    /**
     * Trade a refresh token for a fresh access token.
     *
     * <p>Sending {@code scope} is not optional in practice: omit it and Pinterest can return a
     * token narrower than the one being replaced, which then fails on the next {@code pins:write}.
     */
    public TokenResponse refreshToken(String refreshToken) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "refresh_token");
        form.add("refresh_token", refreshToken);
        form.add("scope", properties.getScopes());
        if (properties.isContinuousRefresh()) {
            form.add("continuous_refresh", "true");
        }
        return postToken(form, "token refresh");
    }

    private TokenResponse postToken(MultiValueMap<String, String> form, String operation) {
        String basic = Base64.getEncoder().encodeToString(
                (properties.getClientId() + ":" + properties.getClientSecret())
                        .getBytes(StandardCharsets.UTF_8));

        TokenResponse response = api().post()
                .uri("/v5/oauth/token")
                .header("Authorization", "Basic " + basic)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(BodyInserters.fromFormData(form))
                .retrieve()
                .onStatus(HttpStatusCode::isError, r -> error(r.statusCode(), r.bodyToMono(String.class), operation))
                .bodyToMono(TokenResponse.class)
                .timeout(TIMEOUT)
                .onErrorMap(PinterestClient::isConnectionFailure, PinterestClient::unreachable)
                .block();

        if (response == null || response.accessToken() == null || response.accessToken().isBlank()) {
            throw new PinterestApiException(HttpStatus.BAD_GATEWAY, null,
                    "Pinterest " + operation + " returned no access token");
        }
        return response;
    }

    // ------------------------------------------------------------------
    // Reads
    // ------------------------------------------------------------------

    /** {@code GET /v5/user_account} — the connected account's own profile. */
    public Map<String, Object> fetchUserAccount(String accessToken) {
        return get(accessToken, uri -> uri.path("/v5/user_account").build(), "user account fetch");
    }

    /**
     * {@code GET /v5/boards} — one page of the user's boards.
     *
     * @param bookmark opaque cursor from the previous page, or null for the first page
     */
    public Map<String, Object> fetchBoards(String accessToken, String bookmark, int pageSize) {
        return get(accessToken, uri -> {
            var builder = uri.path("/v5/boards")
                    .queryParam("page_size", clampPageSize(pageSize))
                    // Sent explicitly rather than relying on the server-side default: a secret or
                    // protected board is still a valid Pin destination, and a board picker that
                    // silently omits private boards looks like "the API cannot see my board".
                    // Pinterest's accepted values are lowercase:
                    // all, protected, public, public_and_secret, secret.
                    .queryParam("privacy", "all");
            if (hasText(bookmark)) {
                builder.queryParam("bookmark", bookmark);
            }
            return builder.build();
        }, "boards fetch");
    }

    /** {@code GET /v5/boards/{id}/sections} — sections of one board, for the optional section picker. */
    public Map<String, Object> fetchBoardSections(String accessToken, String boardId, int pageSize) {
        return get(accessToken, uri -> uri.path("/v5/boards/{boardId}/sections")
                .queryParam("page_size", clampPageSize(pageSize))
                .build(boardId), "board sections fetch");
    }

    /**
     * {@code GET /v5/pins} — every Pin the connected account owns, across all boards.
     *
     * <p>{@code include_protected_pins} is not optional in practice: without it, Pins that live on a
     * secret board are silently absent from the feed, which reads as "the POC lost my Pins".
     */
    public Map<String, Object> fetchPins(String accessToken, String bookmark, int pageSize) {
        return get(accessToken, uri -> {
            var builder = uri.path("/v5/pins")
                    .queryParam("page_size", clampPageSize(pageSize))
                    .queryParam("include_protected_pins", true);
            if (hasText(bookmark)) {
                builder.queryParam("bookmark", bookmark);
            }
            return builder.build();
        }, "pins fetch");
    }

    /** {@code GET /v5/boards/{id}/pins} — Pins on one board, for the board filter. */
    public Map<String, Object> fetchBoardPins(String accessToken, String boardId, String bookmark, int pageSize) {
        return get(accessToken, uri -> {
            var builder = uri.path("/v5/boards/{boardId}/pins")
                    .queryParam("page_size", clampPageSize(pageSize));
            if (hasText(bookmark)) {
                builder.queryParam("bookmark", bookmark);
            }
            return builder.build(boardId);
        }, "board pins fetch");
    }

    /** {@code GET /v5/pins/{id}} — used to read back a Pin right after creating it. */
    public Map<String, Object> fetchPin(String accessToken, String pinId) {
        return get(accessToken, uri -> uri.path("/v5/pins/{pinId}").build(pinId), "pin fetch");
    }

    /** Pinterest caps {@code page_size} at 250 and rejects anything larger outright. */
    private static int clampPageSize(int pageSize) {
        return Math.max(1, Math.min(250, pageSize));
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    // ------------------------------------------------------------------
    // Writes
    // ------------------------------------------------------------------

    /**
     * {@code POST /v5/boards} — create a board.
     *
     * <p>Exists so the sandbox account is usable at all: sandbox starts with no boards, and a Pin
     * needs one to live on. Requires {@code boards:write}, which the POC already holds because
     * Pin creation needs it too.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> createBoard(String accessToken, Map<String, Object> body) {
        Map<String, Object> response = api().post()
                .uri("/v5/boards")
                .header("Authorization", "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .retrieve()
                .onStatus(HttpStatusCode::isError, r -> error(r.statusCode(), r.bodyToMono(String.class), "board creation"))
                .bodyToMono(Map.class)
                .timeout(TIMEOUT)
                .onErrorMap(PinterestClient::isConnectionFailure, PinterestClient::unreachable)
                .block();

        if (response == null || response.get("id") == null) {
            throw new PinterestApiException(HttpStatus.BAD_GATEWAY, null,
                    "Pinterest accepted the request but returned no board id");
        }
        return response;
    }

    /**
     * {@code POST /v5/pins} — create a Pin.
     *
     * <p>{@code mediaSource} is Pinterest's tagged union: {@code {"source_type": "image_url",
     * "url": ...}} or {@code {"source_type": "image_base64", "content_type": ..., "data": ...}}.
     * Building it is the caller's job because the choice belongs to the posting service, not here.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> createPin(String accessToken, Map<String, Object> body) {
        Map<String, Object> response = api().post()
                .uri("/v5/pins")
                .header("Authorization", "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .retrieve()
                .onStatus(HttpStatusCode::isError, r -> error(r.statusCode(), r.bodyToMono(String.class), "pin creation"))
                .bodyToMono(Map.class)
                .timeout(TIMEOUT)
                .onErrorMap(PinterestClient::isConnectionFailure, PinterestClient::unreachable)
                .block();

        if (response == null || response.get("id") == null) {
            throw new PinterestApiException(HttpStatus.BAD_GATEWAY, null,
                    "Pinterest accepted the request but returned no Pin id");
        }
        return response;
    }

    // ------------------------------------------------------------------
    // Plumbing
    // ------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private Map<String, Object> get(String accessToken,
                                    java.util.function.Function<org.springframework.web.util.UriBuilder, java.net.URI> uriFn,
                                    String operation) {
        Map<String, Object> response = api().get()
                .uri(uriFn::apply)
                .header("Authorization", "Bearer " + accessToken)
                .retrieve()
                .onStatus(HttpStatusCode::isError, r -> error(r.statusCode(), r.bodyToMono(String.class), operation))
                .bodyToMono(Map.class)
                .timeout(TIMEOUT)
                .onErrorMap(PinterestClient::isConnectionFailure, PinterestClient::unreachable)
                .block();
        return response == null ? Map.of() : response;
    }

    /**
     * Turn a Pinterest error body into a {@link PinterestApiException} the UI can act on.
     *
     * <p>A 401 always means the token is dead — Pinterest does not distinguish "expired" from
     * "revoked" here, and the caller's response to either is the same: refresh, then reconnect.
     */
    private Mono<? extends Throwable> error(HttpStatusCode status, Mono<String> bodyMono, String operation) {
        return bodyMono.defaultIfEmpty("").map(body -> {
            Integer pinterestCode = null;
            String message = null;
            try {
                Map<String, Object> parsed = objectMapper.readValue(
                        body.isBlank() ? "{}" : body, new TypeReference<LinkedHashMap<String, Object>>() {});
                if (parsed.get("code") instanceof Number code) {
                    pinterestCode = code.intValue();
                }
                if (parsed.get("message") != null) {
                    message = parsed.get("message").toString();
                }
            } catch (Exception ignored) {
                // Not every Pinterest error is JSON — gateway HTML shows up on 502/504.
            }
            if (message == null || message.isBlank()) {
                message = body.isBlank() ? status.toString() : body;
            }

            HttpStatus resolved = HttpStatus.resolve(status.value());
            if (resolved == null) {
                resolved = HttpStatus.BAD_GATEWAY;
            }

            log.warn("Pinterest {} failed: {} code={} body={}", operation, status, pinterestCode, body);

            if (status.value() == 401) {
                return PinterestApiException.reconnectRequired(
                        "Pinterest rejected the stored token (" + message + "). Reconnect the account.");
            }
            if (status.value() == 429) {
                return new PinterestApiException(HttpStatus.TOO_MANY_REQUESTS, pinterestCode,
                        "Pinterest rate limit hit during " + operation + ". Try again shortly.");
            }
            return new PinterestApiException(resolved, pinterestCode,
                    "Pinterest " + operation + " failed: " + message);
        });
    }

    /** DNS failure, refused connection, or a read timeout — i.e. we never got an HTTP response. */
    private static boolean isConnectionFailure(Throwable throwable) {
        return throwable instanceof WebClientRequestException
                || throwable instanceof java.util.concurrent.TimeoutException;
    }

    private static Throwable unreachable(Throwable cause) {
        return new PinterestApiException(HttpStatus.SERVICE_UNAVAILABLE, null,
                "Could not reach Pinterest: " + cause.getMessage());
    }
}
