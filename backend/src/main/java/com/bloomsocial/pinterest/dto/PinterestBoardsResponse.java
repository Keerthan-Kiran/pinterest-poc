package com.bloomsocial.pinterest.dto;

import java.util.List;

/**
 * A page of boards. Pinterest paginates with an opaque {@code bookmark} rather than an offset;
 * a null bookmark means this was the last page.
 */
public record PinterestBoardsResponse(List<PinterestBoardResponse> items, String bookmark) {
}
