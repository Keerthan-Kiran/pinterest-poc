package com.bloomsocial.pinterest.service;

import com.bloomsocial.pinterest.client.PinterestClient;
import com.bloomsocial.pinterest.dto.CreateBoardRequest;
import com.bloomsocial.pinterest.dto.PinterestBoardResponse;
import com.bloomsocial.pinterest.dto.PinterestBoardSectionResponse;
import com.bloomsocial.pinterest.dto.PinterestBoardsResponse;
import com.bloomsocial.pinterest.model.PinterestAccount;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads boards and board sections so the composer can offer a destination for a Pin.
 *
 * <p>Read-only by design: the POC never creates or edits a board, which is why
 * {@code boards:write} is not among the requested scopes.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PinterestBoardService {

    private static final int DEFAULT_PAGE_SIZE = 25;

    /**
     * What Pinterest accepts when creating a board. Note this is NOT the same vocabulary as the
     * {@code privacy} filter on {@code GET /v5/boards}, which is lowercase and also allows
     * {@code all} and {@code public_and_secret}.
     */
    private static final Set<String> SUPPORTED_PRIVACY = Set.of("PUBLIC", "PROTECTED", "SECRET");

    private final PinterestClient client;
    private final PinterestOAuthService oauthService;

    public PinterestBoardsResponse listBoards(String accountId, String bookmark, Integer pageSize) {
        PinterestAccount account = oauthService.requireConnectedAccount(accountId);
        String accessToken = oauthService.getValidAccessToken(account);

        Map<String, Object> response = client.fetchBoards(
                accessToken, bookmark, pageSize == null ? DEFAULT_PAGE_SIZE : pageSize);

        List<PinterestBoardResponse> boards = new ArrayList<>();
        for (Map<String, Object> item : items(response)) {
            boards.add(toBoard(item));
        }
        log.debug("Fetched {} Pinterest board(s) for account {}", boards.size(), account.getAccountId());
        return new PinterestBoardsResponse(boards, text(response, "bookmark"));
    }

    /**
     * Creates a board.
     *
     * <p>Only here to make the sandbox account usable — sandbox starts empty, and an app with
     * Pinterest Trial access may not create Pins in production, so sandbox is the only place the
     * connect → board → post flow can be proven end to end.
     */
    public PinterestBoardResponse createBoard(String accountId, CreateBoardRequest request) {
        PinterestAccount account = oauthService.requireConnectedAccount(accountId);
        String accessToken = oauthService.getValidAccessToken(account);

        String privacy = request.privacy() == null || request.privacy().isBlank()
                ? "PUBLIC"
                : request.privacy().trim().toUpperCase();
        if (!SUPPORTED_PRIVACY.contains(privacy)) {
            throw new IllegalArgumentException(
                    "privacy must be one of " + SUPPORTED_PRIVACY + ", got " + privacy);
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", request.name().trim());
        body.put("privacy", privacy);
        if (request.description() != null && !request.description().isBlank()) {
            body.put("description", request.description().trim());
        }

        PinterestBoardResponse board = toBoard(client.createBoard(accessToken, body));
        log.info("Created Pinterest board {} ({}) for account {}",
                board.id(), privacy, account.getAccountId());
        return board;
    }

    public List<PinterestBoardSectionResponse> listSections(String accountId, String boardId) {
        PinterestAccount account = oauthService.requireConnectedAccount(accountId);
        String accessToken = oauthService.getValidAccessToken(account);

        Map<String, Object> response = client.fetchBoardSections(accessToken, boardId, DEFAULT_PAGE_SIZE);
        List<PinterestBoardSectionResponse> sections = new ArrayList<>();
        for (Map<String, Object> item : items(response)) {
            sections.add(new PinterestBoardSectionResponse(text(item, "id"), text(item, "name")));
        }
        return sections;
    }

    private PinterestBoardResponse toBoard(Map<String, Object> item) {
        // The cover image is nested under "media", which is absent on a board with no Pins yet.
        String coverUrl = null;
        if (item.get("media") instanceof Map<?, ?> media && media.get("image_cover_url") != null) {
            coverUrl = media.get("image_cover_url").toString();
        }
        Integer pinCount = item.get("pin_count") instanceof Number count ? count.intValue() : null;

        return new PinterestBoardResponse(
                text(item, "id"),
                text(item, "name"),
                text(item, "description"),
                text(item, "privacy"),
                coverUrl,
                pinCount);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> items(Map<String, Object> response) {
        Object items = response == null ? null : response.get("items");
        return items instanceof List<?> list ? (List<Map<String, Object>>) list : List.of();
    }

    private static String text(Map<String, Object> source, String key) {
        Object value = source == null ? null : source.get(key);
        return value == null ? null : value.toString();
    }
}
