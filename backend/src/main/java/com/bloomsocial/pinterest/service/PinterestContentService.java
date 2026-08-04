package com.bloomsocial.pinterest.service;

import com.bloomsocial.pinterest.client.PinterestClient;
import com.bloomsocial.pinterest.dto.PinResponse;
import com.bloomsocial.pinterest.dto.PinterestPinsResponse;
import com.bloomsocial.pinterest.model.PinterestAccount;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Reads Pins that have already been posted.
 *
 * <p>Split from {@link PinterestPostingService} on purpose: the main backend keeps the same
 * read/write separation per provider ({@code XContentService} / {@code XPostingService}), so this
 * class lands there without being reshaped.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PinterestContentService {

    private static final int DEFAULT_PAGE_SIZE = 25;

    private final PinterestClient client;
    private final PinterestOAuthService oauthService;

    /**
     * One page of Pins, either across the whole account or scoped to a single board.
     *
     * @param boardId  when set, only Pins on that board; when null, every Pin the account owns
     * @param bookmark opaque cursor from the previous page, or null for the first page
     */
    public PinterestPinsResponse listPins(String accountId, String boardId, String bookmark, Integer pageSize) {
        PinterestAccount account = oauthService.requireConnectedAccount(accountId);
        String accessToken = oauthService.getValidAccessToken(account);
        int size = pageSize == null ? DEFAULT_PAGE_SIZE : pageSize;

        // Two upstream endpoints, one method: the board filter is the only difference, and pushing
        // that choice up into the controller would duplicate the mapping below.
        Map<String, Object> response = (boardId == null || boardId.isBlank())
                ? client.fetchPins(accessToken, bookmark, size)
                : client.fetchBoardPins(accessToken, boardId, bookmark, size);

        List<PinResponse> pins = new ArrayList<>();
        for (Map<String, Object> item : PinMapper.items(response)) {
            pins.add(PinMapper.toPin(item));
        }

        // Deliberately not re-sorted. Pinterest's order is preserved as given: sorting a single page
        // by created_at would order that page while leaving the feed as a whole unordered, which is
        // more misleading than just showing what the API returned.
        log.debug("Fetched {} Pin(s) for account {}{}", pins.size(), account.getAccountId(),
                boardId == null ? "" : " on board " + boardId);
        return new PinterestPinsResponse(pins, PinMapper.text(response, "bookmark"));
    }

    /** Read a single Pin back — used to confirm what Pinterest actually stored after a post. */
    public PinResponse getPin(String accountId, String pinId) {
        PinterestAccount account = oauthService.requireConnectedAccount(accountId);
        String accessToken = oauthService.getValidAccessToken(account);
        return PinMapper.toPin(client.fetchPin(accessToken, pinId));
    }
}
