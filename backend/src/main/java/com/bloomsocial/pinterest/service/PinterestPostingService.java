package com.bloomsocial.pinterest.service;

import com.bloomsocial.pinterest.client.PinterestClient;
import com.bloomsocial.pinterest.dto.CreatePinRequest;
import com.bloomsocial.pinterest.dto.PinResponse;
import com.bloomsocial.pinterest.model.PinterestAccount;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Creates Pins — the write half of the POC, and the part that has to be right before this is worth
 * merging. Reads live in {@link PinterestContentService}.
 *
 * <p>Validation happens here rather than in the client because "which image source did the caller
 * give us" is a product decision, not a transport one.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PinterestPostingService {

    /** What Pinterest accepts for a base64 Pin. Anything else is rejected before the round trip. */
    private static final Set<String> SUPPORTED_CONTENT_TYPES =
            Set.of("image/jpeg", "image/png", "image/gif");

    private final PinterestClient client;
    private final PinterestOAuthService oauthService;

    public PinResponse createPin(String accountId, CreatePinRequest request) {
        PinterestAccount account = oauthService.requireConnectedAccount(accountId);
        String accessToken = oauthService.getValidAccessToken(account);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("board_id", request.boardId());
        putIfPresent(body, "board_section_id", request.boardSectionId());
        putIfPresent(body, "title", request.title());
        putIfPresent(body, "description", request.description());
        putIfPresent(body, "link", request.link());
        putIfPresent(body, "alt_text", request.altText());
        body.put("media_source", mediaSource(request));

        Map<String, Object> created = client.createPin(accessToken, body);
        log.info("Created Pinterest Pin {} on board {} for account {}",
                PinMapper.text(created, "id"), request.boardId(), account.getAccountId());

        return PinMapper.toPin(created);
    }

    /**
     * Builds Pinterest's tagged-union media descriptor.
     *
     * <p>Exactly one source must be given. Accepting both and picking one silently is the kind of
     * thing that makes a Pin post the wrong image and nobody notice for a week.
     */
    private Map<String, Object> mediaSource(CreatePinRequest request) {
        if (request.hasImageUrl() && request.hasImageBase64()) {
            throw new IllegalArgumentException(
                    "Provide either imageUrl or imageBase64, not both");
        }
        if (request.hasImageUrl()) {
            String url = request.imageUrl().trim();
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                throw new IllegalArgumentException("imageUrl must be an http(s) URL Pinterest can fetch");
            }
            return Map.of("source_type", "image_url", "url", url);
        }
        if (request.hasImageBase64()) {
            String contentType = request.imageContentType() == null
                    ? "image/jpeg"
                    : request.imageContentType().trim().toLowerCase();
            if (!SUPPORTED_CONTENT_TYPES.contains(contentType)) {
                throw new IllegalArgumentException(
                        "imageContentType must be one of " + SUPPORTED_CONTENT_TYPES + ", got " + contentType);
            }
            return Map.of(
                    "source_type", "image_base64",
                    "content_type", contentType,
                    // Browsers hand over "data:image/png;base64,AAAA…"; Pinterest wants only the tail.
                    "data", stripDataUriPrefix(request.imageBase64()));
        }
        throw new IllegalArgumentException("A Pin needs an image: set either imageUrl or imageBase64");
    }

    private static String stripDataUriPrefix(String base64) {
        String trimmed = base64.trim();
        int comma = trimmed.indexOf(',');
        if (trimmed.startsWith("data:") && comma > 0) {
            return trimmed.substring(comma + 1);
        }
        return trimmed;
    }

    private static void putIfPresent(Map<String, Object> body, String key, String value) {
        if (value != null && !value.isBlank()) {
            body.put(key, value.trim());
        }
    }
}
