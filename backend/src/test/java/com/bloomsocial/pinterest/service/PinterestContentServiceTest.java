package com.bloomsocial.pinterest.service;

import com.bloomsocial.pinterest.client.PinterestClient;
import com.bloomsocial.pinterest.dto.PinResponse;
import com.bloomsocial.pinterest.dto.PinterestPinsResponse;
import com.bloomsocial.pinterest.exception.PinterestApiException;
import com.bloomsocial.pinterest.model.PinterestAccount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
class PinterestContentServiceTest {

    @Mock
    private PinterestClient client;
    @Mock
    private PinterestOAuthService oauthService;

    private PinterestContentService service;

    @BeforeEach
    void setUp() {
        service = new PinterestContentService(client, oauthService);
        PinterestAccount account = PinterestAccount.builder().accountId("acct-9").build();
        lenient().when(oauthService.requireConnectedAccount(any())).thenReturn(account);
        lenient().when(oauthService.getValidAccessToken(account)).thenReturn("access-token");
    }

    // ------------------------------------------------------------------
    // Which upstream endpoint gets called
    // ------------------------------------------------------------------

    @Test
    void withNoBoardFilterItListsEveryPinOnTheAccount() {
        when(client.fetchPins(anyString(), isNull(), anyInt())).thenReturn(Map.of());

        service.listPins(null, null, null, null);

        verify(client).fetchPins("access-token", null, 25);
        verify(client, never()).fetchBoardPins(anyString(), anyString(), any(), anyInt());
    }

    @Test
    void withABoardFilterItListsOnlyThatBoardsPins() {
        when(client.fetchBoardPins(anyString(), eq("board-1"), isNull(), anyInt())).thenReturn(Map.of());

        service.listPins(null, "board-1", null, null);

        verify(client).fetchBoardPins("access-token", "board-1", null, 25);
        verify(client, never()).fetchPins(anyString(), any(), anyInt());
    }

    @Test
    void aBlankBoardIdIsTreatedAsNoFilterRatherThanAnEmptyBoard() {
        // The UI's "All boards" option submits an empty string, not null.
        when(client.fetchPins(anyString(), isNull(), anyInt())).thenReturn(Map.of());

        service.listPins(null, "   ", null, null);

        verify(client).fetchPins("access-token", null, 25);
    }

    // ------------------------------------------------------------------
    // Paging
    // ------------------------------------------------------------------

    @Test
    void theBookmarkCursorIsPassedThroughAndReturned() {
        when(client.fetchPins(anyString(), eq("page-2"), anyInt()))
                .thenReturn(Map.of("items", List.of(), "bookmark", "page-3"));

        PinterestPinsResponse response = service.listPins(null, null, "page-2", 50);

        verify(client).fetchPins("access-token", "page-2", 50);
        assertThat(response.bookmark()).isEqualTo("page-3");
    }

    @Test
    void aMissingBookmarkMeansThisWasTheLastPage() {
        when(client.fetchPins(anyString(), isNull(), anyInt()))
                .thenReturn(Map.of("items", List.of(Map.of("id", "pin-1"))));

        assertThat(service.listPins(null, null, null, null).bookmark()).isNull();
    }

    @Test
    void anAccountWithNoPinsYieldsAnEmptyListRatherThanNull() {
        when(client.fetchPins(anyString(), isNull(), anyInt())).thenReturn(Map.of());

        PinterestPinsResponse response = service.listPins(null, null, null, null);

        assertThat(response.items()).isEmpty();
        assertThat(response.bookmark()).isNull();
    }

    // ------------------------------------------------------------------
    // Mapping
    // ------------------------------------------------------------------

    @Test
    void listedPinsAreMappedIncludingAPermalinkAndTheWidestImage() {
        when(client.fetchPins(anyString(), isNull(), anyInt())).thenReturn(Map.of(
                "items", List.of(Map.of(
                        "id", "pin-1",
                        "title", "Interiors",
                        "description", "A room",
                        "link", "https://bloomsocial.ai",
                        "alt_text", "A bright room",
                        "board_id", "board-1",
                        "created_at", "2026-08-03T10:15:30Z",
                        "media", Map.of("images", Map.of(
                                "150x150", Map.of("url", "https://img.example/small.jpg"),
                                "originals", Map.of("url", "https://img.example/original.jpg")))))));

        PinResponse pin = service.listPins(null, null, null, null).items().getFirst();

        assertThat(pin.id()).isEqualTo("pin-1");
        assertThat(pin.title()).isEqualTo("Interiors");
        assertThat(pin.boardId()).isEqualTo("board-1");
        assertThat(pin.altText()).isEqualTo("A bright room");
        assertThat(pin.imageUrl()).isEqualTo("https://img.example/original.jpg");
        assertThat(pin.pinUrl()).isEqualTo("https://www.pinterest.com/pin/pin-1/");
        assertThat(pin.createdAt()).isNotNull();
    }

    @Test
    void pinterestsOrderIsPreservedRatherThanResorted() {
        // Sorting a single page would order that page while leaving the paged feed unordered.
        when(client.fetchPins(anyString(), isNull(), anyInt())).thenReturn(Map.of(
                "items", List.of(
                        Map.of("id", "pin-old", "created_at", "2020-01-01T00:00:00Z"),
                        Map.of("id", "pin-new", "created_at", "2026-01-01T00:00:00Z"))));

        assertThat(service.listPins(null, null, null, null).items())
                .extracting(PinResponse::id)
                .containsExactly("pin-old", "pin-new");
    }

    @Test
    void aPinWithNoRenderedMediaStillMapsCleanly() {
        // Common in sandbox, where images often are not rendered at all.
        when(client.fetchPins(anyString(), isNull(), anyInt()))
                .thenReturn(Map.of("items", List.of(Map.of("id", "pin-1"))));

        PinResponse pin = service.listPins(null, null, null, null).items().getFirst();

        assertThat(pin.imageUrl()).isNull();
        assertThat(pin.createdAt()).isNull();
        assertThat(pin.pinUrl()).isEqualTo("https://www.pinterest.com/pin/pin-1/");
    }

    // ------------------------------------------------------------------
    // Single Pin
    // ------------------------------------------------------------------

    @Test
    void aSinglePinCanBeReadBack() {
        when(client.fetchPin("access-token", "pin-1"))
                .thenReturn(Map.of("id", "pin-1", "title", "Interiors"));

        assertThat(service.getPin(null, "pin-1").title()).isEqualTo("Interiors");
    }

    @Test
    void anEmptyPinPayloadIsReportedRatherThanMappedToNulls() {
        when(client.fetchPin("access-token", "pin-1")).thenReturn(Map.of());

        assertThatThrownBy(() -> service.getPin(null, "pin-1"))
                .isInstanceOf(PinterestApiException.class)
                .hasMessageContaining("empty Pin");
    }
}
