package com.bloomsocial.pinterest.dto;

/**
 * Everything the Connect page needs in one call: whether the app itself has credentials, whether an
 * account is connected, and which Pinterest environment we are pointed at.
 *
 * <p>{@code sandbox} exists so the UI can display a loud badge — it is very easy to think you are
 * testing safely when you are in fact posting to real boards.
 */
public record ConnectionStatusResponse(
        boolean configured,
        boolean connected,
        boolean sandbox,
        String apiBase,
        String scopes,
        String tokenStorePath,
        PinterestAccountResponse account) {
}
