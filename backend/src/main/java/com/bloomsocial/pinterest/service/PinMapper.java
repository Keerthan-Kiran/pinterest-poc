package com.bloomsocial.pinterest.service;

import com.bloomsocial.pinterest.dto.PinResponse;
import com.bloomsocial.pinterest.exception.PinterestApiException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;

/**
 * Turns Pinterest's raw Pin JSON into a {@link PinResponse}.
 *
 * <p>Shared by the write path ({@link PinterestPostingService}, mapping a newly created Pin) and the
 * read path ({@link PinterestContentService}, mapping a listed one) — the payload is the same shape
 * in both cases, and having one mapper means a fix to it cannot land on only half the app.
 */
@Slf4j
final class PinMapper {

    private PinMapper() {
    }

    static PinResponse toPin(Map<String, Object> pin) {
        if (pin == null || pin.isEmpty()) {
            throw new PinterestApiException(HttpStatus.BAD_GATEWAY, null, "Pinterest returned an empty Pin");
        }
        String id = text(pin, "id");
        return new PinResponse(
                id,
                text(pin, "title"),
                text(pin, "description"),
                text(pin, "link"),
                text(pin, "alt_text"),
                text(pin, "board_id"),
                text(pin, "board_section_id"),
                imageUrl(pin),
                // Built by us — Pinterest returns an id, and the canonical permalink is derived.
                id == null ? null : "https://www.pinterest.com/pin/" + id + "/",
                createdAt(pin));
    }

    /**
     * Pinterest nests the rendered image under {@code media.images}, keyed by size ("150x150",
     * "600x", "1200x", "originals" — the set varies). Take the widest available.
     */
    static String imageUrl(Map<String, Object> pin) {
        if (!(pin.get("media") instanceof Map<?, ?> media)) {
            return null;
        }
        if (!(media.get("images") instanceof Map<?, ?> images)) {
            return null;
        }
        for (String preferred : List.of("originals", "1200x", "600x", "400x300", "150x150")) {
            if (images.get(preferred) instanceof Map<?, ?> image && image.get("url") != null) {
                return image.get("url").toString();
            }
        }
        // Unknown size key — any image beats none.
        for (Object value : images.values()) {
            if (value instanceof Map<?, ?> image && image.get("url") != null) {
                return image.get("url").toString();
            }
        }
        return null;
    }

    static Instant createdAt(Map<String, Object> pin) {
        String raw = text(pin, "created_at");
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(raw);
        } catch (DateTimeParseException ex) {
            // Pinterest has historically returned a couple of timestamp shapes here; a missing
            // created_at is not worth failing an otherwise successful call over.
            log.debug("Could not parse Pinterest created_at '{}'", raw);
            return null;
        }
    }

    static String text(Map<String, Object> source, String key) {
        Object value = source == null ? null : source.get(key);
        return value == null ? null : value.toString();
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> items(Map<String, Object> response) {
        Object items = response == null ? null : response.get("items");
        return items instanceof List<?> list ? (List<Map<String, Object>>) list : List.of();
    }
}
