package com.bloomsocial.pinterest.service;

import com.bloomsocial.pinterest.client.PinterestClient;
import com.bloomsocial.pinterest.dto.CreateBoardRequest;
import com.bloomsocial.pinterest.dto.PinterestBoardResponse;
import com.bloomsocial.pinterest.dto.PinterestBoardsResponse;
import com.bloomsocial.pinterest.model.PinterestAccount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PinterestBoardServiceTest {

    @Mock
    private PinterestClient client;
    @Mock
    private PinterestOAuthService oauthService;

    private PinterestBoardService service;

    @BeforeEach
    void setUp() {
        service = new PinterestBoardService(client, oauthService);
        PinterestAccount account = PinterestAccount.builder().accountId("acct-9").build();
        lenient().when(oauthService.requireConnectedAccount(any())).thenReturn(account);
        lenient().when(oauthService.getValidAccessToken(account)).thenReturn("access-token");
    }

    @Test
    void boardsAreFlattenedForThePicker() {
        when(client.fetchBoards(anyString(), isNull(), anyInt())).thenReturn(Map.of(
                "items", List.of(Map.of(
                        "id", "board-1",
                        "name", "Interiors",
                        "description", "Nice rooms",
                        "privacy", "PUBLIC",
                        "pin_count", 42,
                        "media", Map.of("image_cover_url", "https://img.example/cover.jpg"))),
                "bookmark", "next-page"));

        PinterestBoardsResponse response = service.listBoards(null, null, null);

        assertThat(response.bookmark()).isEqualTo("next-page");
        assertThat(response.items()).hasSize(1);
        PinterestBoardResponse board = response.items().getFirst();
        assertThat(board.id()).isEqualTo("board-1");
        assertThat(board.name()).isEqualTo("Interiors");
        assertThat(board.privacy()).isEqualTo("PUBLIC");
        assertThat(board.pinCount()).isEqualTo(42);
        assertThat(board.imageCoverUrl()).isEqualTo("https://img.example/cover.jpg");
    }

    @Test
    void aBoardWithNoPinsYetHasNoCoverImage() {
        // Pinterest omits "media" entirely on an empty board.
        when(client.fetchBoards(anyString(), isNull(), anyInt())).thenReturn(Map.of(
                "items", List.of(Map.of("id", "board-1", "name", "Empty"))));

        PinterestBoardResponse board = service.listBoards(null, null, null).items().getFirst();

        assertThat(board.imageCoverUrl()).isNull();
        assertThat(board.pinCount()).isNull();
    }

    @Test
    void anAccountWithNoBoardsYieldsAnEmptyListRatherThanNull() {
        when(client.fetchBoards(anyString(), isNull(), anyInt())).thenReturn(Map.of());

        PinterestBoardsResponse response = service.listBoards(null, null, null);

        assertThat(response.items()).isEmpty();
        assertThat(response.bookmark()).isNull();
    }

    @Test
    void theBookmarkCursorIsPassedThroughForTheNextPage() {
        when(client.fetchBoards(anyString(), eq("page-2"), anyInt())).thenReturn(Map.of());

        service.listBoards(null, "page-2", 50);

        verify(client).fetchBoards("access-token", "page-2", 50);
    }

    // ------------------------------------------------------------------
    // Board creation — the sandbox bootstrap
    // ------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private Map<String, Object> captureBoardBody() {
        ArgumentCaptor<Map<String, Object>> body = ArgumentCaptor.forClass(Map.class);
        verify(client).createBoard(anyString(), body.capture());
        return body.getValue();
    }

    @Test
    void aBoardCanBeCreatedToBootstrapAnEmptySandboxAccount() {
        when(client.createBoard(anyString(), any())).thenReturn(Map.of(
                "id", "board-new", "name", "Bloomsocial Test Board", "privacy", "PUBLIC"));

        PinterestBoardResponse board = service.createBoard(null,
                new CreateBoardRequest("Bloomsocial Test Board", "For the POC", null));

        assertThat(board.id()).isEqualTo("board-new");
        Map<String, Object> body = captureBoardBody();
        assertThat(body).containsEntry("name", "Bloomsocial Test Board");
        assertThat(body).containsEntry("description", "For the POC");
    }

    @Test
    void aNewBoardDefaultsToPublicSoTheApiCanSeeIt() {
        // Pinterest's UI-private boards are invisible to API v5 entirely, so defaulting a
        // POC-created board to anything else would reproduce the bug this feature exists to avoid.
        when(client.createBoard(anyString(), any())).thenReturn(Map.of("id", "board-new"));

        service.createBoard(null, new CreateBoardRequest("Test", null, null));

        assertThat(captureBoardBody()).containsEntry("privacy", "PUBLIC");
    }

    @Test
    void privacyIsUppercasedToMatchWhatPinterestExpectsOnCreate() {
        // The create body wants PUBLIC/PROTECTED/SECRET, while the GET filter wants lowercase.
        when(client.createBoard(anyString(), any())).thenReturn(Map.of("id", "board-new"));

        service.createBoard(null, new CreateBoardRequest("Test", null, "secret"));

        assertThat(captureBoardBody()).containsEntry("privacy", "SECRET");
    }

    @Test
    void anUnsupportedPrivacyValueIsRejectedBeforeTheRoundTrip() {
        assertThatThrownBy(() -> service.createBoard(null,
                new CreateBoardRequest("Test", null, "PRIVATE")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("PRIVATE");
        verify(client, never()).createBoard(anyString(), any());
    }

    @Test
    void aBlankDescriptionIsOmittedRatherThanSentEmpty() {
        when(client.createBoard(anyString(), any())).thenReturn(Map.of("id", "board-new"));

        service.createBoard(null, new CreateBoardRequest("Test", "   ", null));

        assertThat(captureBoardBody()).containsOnlyKeys("name", "privacy");
    }

    @Test
    void boardSectionsAreFlattened() {
        when(client.fetchBoardSections(anyString(), eq("board-1"), anyInt())).thenReturn(Map.of(
                "items", List.of(Map.of("id", "section-1", "name", "Kitchens"))));

        assertThat(service.listSections(null, "board-1"))
                .singleElement()
                .satisfies(section -> {
                    assertThat(section.id()).isEqualTo("section-1");
                    assertThat(section.name()).isEqualTo("Kitchens");
                });
    }
}
