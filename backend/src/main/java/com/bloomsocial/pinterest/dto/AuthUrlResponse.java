package com.bloomsocial.pinterest.dto;

/**
 * Where to send the browser to start the connect flow.
 *
 * <p>{@code state} is returned alongside the URL only so the POC's UI can show it while debugging;
 * the backend validates it on the callback regardless of what the client does with it.
 */
public record AuthUrlResponse(String url, String state) {
}
