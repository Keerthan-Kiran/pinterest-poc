package com.bloomsocial.pinterest.controller;

import com.bloomsocial.pinterest.dto.CreateBoardRequest;
import com.bloomsocial.pinterest.dto.CreatePinRequest;
import com.bloomsocial.pinterest.dto.PinResponse;
import com.bloomsocial.pinterest.dto.PinterestBoardResponse;
import com.bloomsocial.pinterest.dto.PinterestAccountResponse;
import com.bloomsocial.pinterest.dto.PinterestBoardSectionResponse;
import com.bloomsocial.pinterest.dto.PinterestBoardsResponse;
import com.bloomsocial.pinterest.dto.PinterestPinsResponse;
import com.bloomsocial.pinterest.service.PinterestBoardService;
import com.bloomsocial.pinterest.service.PinterestContentService;
import com.bloomsocial.pinterest.service.PinterestPostingService;
import com.bloomsocial.pinterest.service.TokenStore;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Boards and Pins.
 *
 * <p>{@code accountId} is optional everywhere: with one connected account — the POC's normal case —
 * the caller can leave it out and the single stored account is used. On merge it stops being a
 * query param and starts coming from the authenticated principal.
 */
@RestController
@RequestMapping("/api/pinterest")
@RequiredArgsConstructor
public class PinterestController {

    private final PinterestBoardService boardService;
    private final PinterestContentService contentService;
    private final PinterestPostingService postingService;
    private final TokenStore tokenStore;

    @GetMapping("/accounts")
    public ResponseEntity<List<PinterestAccountResponse>> accounts() {
        return ResponseEntity.ok(tokenStore.findAll().stream()
                .map(PinterestAccountResponse::from)
                .toList());
    }

    @GetMapping("/boards")
    public ResponseEntity<PinterestBoardsResponse> boards(
            @RequestParam(value = "accountId", required = false) String accountId,
            @RequestParam(value = "bookmark", required = false) String bookmark,
            @RequestParam(value = "pageSize", required = false) Integer pageSize) {
        return ResponseEntity.ok(boardService.listBoards(accountId, bookmark, pageSize));
    }

    /**
     * Creates a board.
     *
     * <p>Present so the sandbox account can be bootstrapped: sandbox starts with no boards, and an
     * app with Pinterest Trial access may only create Pins there, not in production.
     */
    @PostMapping("/boards")
    public ResponseEntity<PinterestBoardResponse> createBoard(
            @RequestParam(value = "accountId", required = false) String accountId,
            @Valid @RequestBody CreateBoardRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(boardService.createBoard(accountId, request));
    }

    @GetMapping("/boards/{boardId}/sections")
    public ResponseEntity<List<PinterestBoardSectionResponse>> sections(
            @PathVariable String boardId,
            @RequestParam(value = "accountId", required = false) String accountId) {
        return ResponseEntity.ok(boardService.listSections(accountId, boardId));
    }

    /**
     * Already-posted Pins, newest page first.
     *
     * <p>{@code boardId} is optional: omit it for every Pin the account owns, pass it to scope the
     * list to one board. Paging is by {@code bookmark} — pass back the one from the previous
     * response; a null bookmark in the response means there are no more pages.
     */
    @GetMapping("/pins")
    public ResponseEntity<PinterestPinsResponse> pins(
            @RequestParam(value = "accountId", required = false) String accountId,
            @RequestParam(value = "boardId", required = false) String boardId,
            @RequestParam(value = "bookmark", required = false) String bookmark,
            @RequestParam(value = "pageSize", required = false) Integer pageSize) {
        return ResponseEntity.ok(contentService.listPins(accountId, boardId, bookmark, pageSize));
    }

    @PostMapping("/pins")
    public ResponseEntity<PinResponse> createPin(
            @RequestParam(value = "accountId", required = false) String accountId,
            @Valid @RequestBody CreatePinRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(postingService.createPin(accountId, request));
    }

    @GetMapping("/pins/{pinId}")
    public ResponseEntity<PinResponse> getPin(
            @PathVariable String pinId,
            @RequestParam(value = "accountId", required = false) String accountId) {
        return ResponseEntity.ok(contentService.getPin(accountId, pinId));
    }
}
