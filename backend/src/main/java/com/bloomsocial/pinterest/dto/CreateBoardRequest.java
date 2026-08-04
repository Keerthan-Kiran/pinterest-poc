package com.bloomsocial.pinterest.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * A board to create.
 *
 * <p>Board creation exists for one reason: a fresh sandbox account has no boards, and a Pin needs a
 * board to live on. Without this the sandbox environment — the only place an app with Pinterest
 * Trial access may create Pins — cannot be used at all.
 *
 * <p>{@code privacy} is uppercase here ({@code PUBLIC}/{@code PROTECTED}/{@code SECRET}), matching
 * the board resource. Note the asymmetry with the {@code privacy} *filter* on
 * {@code GET /v5/boards}, which Pinterest wants lowercase.
 */
public record CreateBoardRequest(
        @NotBlank(message = "name is required")
        @Size(max = 180, message = "must be 180 characters or fewer")
        String name,

        @Size(max = 500, message = "must be 500 characters or fewer")
        String description,

        /** PUBLIC, PROTECTED or SECRET. Defaults to PUBLIC when omitted. */
        String privacy) {
}
