package com.bloomsocial.pinterest.dto;

import java.time.Instant;

/**
 * A created or fetched Pin.
 *
 * <p>{@code pinUrl} is built by us, not returned by Pinterest — the API gives back an id and the
 * canonical permalink is {@code https://www.pinterest.com/pin/{id}/}. In sandbox that link does not
 * resolve, which is expected.
 */
public record PinResponse(
        String id,
        String title,
        String description,
        String link,
        String altText,
        String boardId,
        String boardSectionId,
        String imageUrl,
        String pinUrl,
        Instant createdAt) {
}
