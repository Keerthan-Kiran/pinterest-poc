package com.bloomsocial.pinterest.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * A Pin to create. Pinterest requires a board and exactly one image source; everything else is
 * optional.
 *
 * <p>Two image paths are supported because both matter in practice: {@code imageUrl} is what
 * BloomSocial will use once media lives in object storage, and {@code imageBase64} is what makes
 * the POC testable from a laptop with no public URL to hand.
 *
 * <p>Length caps mirror Pinterest's documented limits, checked here so an over-long title comes
 * back as a 400 with a clear field name rather than an opaque Pinterest error.
 */
public record CreatePinRequest(
        @NotBlank(message = "boardId is required")
        String boardId,

        String boardSectionId,

        @Size(max = 100, message = "must be 100 characters or fewer")
        String title,

        @Size(max = 800, message = "must be 800 characters or fewer")
        String description,

        /** Destination URL opened when someone clicks the Pin. */
        String link,

        @Size(max = 500, message = "must be 500 characters or fewer")
        String altText,

        /** Publicly reachable image URL — Pinterest fetches it server-side. */
        String imageUrl,

        /** Raw base64 image bytes, no {@code data:} prefix. Used when there is no public URL. */
        String imageBase64,

        /** MIME type for {@link #imageBase64}; Pinterest accepts image/jpeg, image/png, image/gif. */
        String imageContentType) {

    public boolean hasImageUrl() {
        return imageUrl != null && !imageUrl.isBlank();
    }

    public boolean hasImageBase64() {
        return imageBase64 != null && !imageBase64.isBlank();
    }
}
