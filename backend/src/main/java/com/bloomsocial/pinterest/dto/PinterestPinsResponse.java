package com.bloomsocial.pinterest.dto;

import java.util.List;

/**
 * A page of Pins.
 *
 * <p>Same cursor shape as {@link PinterestBoardsResponse}: Pinterest paginates with an opaque
 * {@code bookmark} rather than an offset, and a null bookmark means this was the last page. There is
 * no total count available, which is why the UI offers "Load more" rather than numbered pages.
 */
public record PinterestPinsResponse(List<PinResponse> items, String bookmark) {
}
