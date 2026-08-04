package com.bloomsocial.pinterest.dto;

/** One board from {@code GET /v5/boards}, flattened for the board picker. */
public record PinterestBoardResponse(
        String id,
        String name,
        String description,
        String privacy,
        String imageCoverUrl,
        Integer pinCount) {
}
