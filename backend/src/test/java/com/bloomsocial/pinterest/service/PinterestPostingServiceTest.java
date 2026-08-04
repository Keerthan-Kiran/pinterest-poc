package com.bloomsocial.pinterest.service;

import com.bloomsocial.pinterest.client.PinterestClient;
import com.bloomsocial.pinterest.dto.CreatePinRequest;
import com.bloomsocial.pinterest.dto.PinResponse;
import com.bloomsocial.pinterest.model.PinterestAccount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PinterestPostingServiceTest {

    @Mock
    private PinterestClient client;
    @Mock
    private PinterestOAuthService oauthService;

    private PinterestPostingService service;

    @BeforeEach
    void setUp() {
        service = new PinterestPostingService(client, oauthService);
        PinterestAccount account = PinterestAccount.builder().accountId("acct-9").build();
        lenient().when(oauthService.requireConnectedAccount(any())).thenReturn(account);
        lenient().when(oauthService.getValidAccessToken(account)).thenReturn("access-token");
    }

    private CreatePinRequest request(String imageUrl, String imageBase64, String contentType) {
        return new CreatePinRequest("board-1", null, "Title", "Description",
                "https://bloomsocial.ai", "Alt text", imageUrl, imageBase64, contentType);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> capturePinBody() {
        ArgumentCaptor<Map<String, Object>> body = ArgumentCaptor.forClass(Map.class);
        verify(client).createPin(anyString(), body.capture());
        return body.getValue();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> captureMediaSource() {
        return (Map<String, Object>) capturePinBody().get("media_source");
    }

    // ------------------------------------------------------------------
    // Media source — the tagged union Pinterest expects
    // ------------------------------------------------------------------

    @Test
    void anImageUrlBecomesAnImageUrlMediaSource() {
        when(client.createPin(anyString(), any())).thenReturn(Map.of("id", "pin-1"));

        service.createPin(null, request("https://img.example/cat.jpg", null, null));

        Map<String, Object> body = capturePinBody();
        assertThat(body).containsEntry("board_id", "board-1");
        assertThat(body).containsEntry("title", "Title");
        assertThat(body).containsEntry("alt_text", "Alt text");
        assertThat(body.get("media_source")).isEqualTo(
                Map.of("source_type", "image_url", "url", "https://img.example/cat.jpg"));
    }

    @Test
    void base64BytesBecomeAnImageBase64MediaSource() {
        when(client.createPin(anyString(), any())).thenReturn(Map.of("id", "pin-1"));

        service.createPin(null, request(null, "QUJD", "image/png"));

        assertThat(capturePinBody().get("media_source")).isEqualTo(Map.of(
                "source_type", "image_base64", "content_type", "image/png", "data", "QUJD"));
    }

    @Test
    void aBrowserDataUriPrefixIsStrippedBeforeSending() {
        // FileReader.readAsDataURL gives "data:image/png;base64,…"; Pinterest wants only the tail.
        when(client.createPin(anyString(), any())).thenReturn(Map.of("id", "pin-1"));

        service.createPin(null, request(null, "data:image/png;base64,QUJD", "image/png"));

        assertThat(captureMediaSource()).containsEntry("data", "QUJD");
    }

    @Test
    void base64WithoutAContentTypeDefaultsToJpeg() {
        when(client.createPin(anyString(), any())).thenReturn(Map.of("id", "pin-1"));

        service.createPin(null, request(null, "QUJD", null));

        assertThat(captureMediaSource()).containsEntry("content_type", "image/jpeg");
    }

    @Test
    void givingBothImageSourcesIsRejectedRatherThanSilentlyPickingOne() {
        assertThatThrownBy(() -> service.createPin(null,
                request("https://img.example/cat.jpg", "QUJD", "image/png")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not both");
        verify(client, never()).createPin(anyString(), any());
    }

    @Test
    void givingNoImageAtAllIsRejected() {
        assertThatThrownBy(() -> service.createPin(null, request(null, null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("needs an image");
    }

    @Test
    void aNonHttpImageUrlIsRejectedBeforeTheRoundTrip() {
        // Pinterest fetches this URL server-side, so a file:// or relative path can never work.
        assertThatThrownBy(() -> service.createPin(null, request("/uploads/cat.jpg", null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("http(s)");
    }

    @Test
    void anUnsupportedContentTypeIsRejectedBeforeTheRoundTrip() {
        assertThatThrownBy(() -> service.createPin(null, request(null, "QUJD", "image/webp")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("image/webp");
    }

    // ------------------------------------------------------------------
    // Request body shaping
    // ------------------------------------------------------------------

    @Test
    void blankOptionalFieldsAreOmittedRatherThanSentAsEmptyStrings() {
        when(client.createPin(anyString(), any())).thenReturn(Map.of("id", "pin-1"));

        service.createPin(null, new CreatePinRequest("board-1", "  ", "", null, null, null,
                "https://img.example/cat.jpg", null, null));

        Map<String, Object> body = capturePinBody();
        assertThat(body).containsOnlyKeys("board_id", "media_source");
    }

    @Test
    void aBoardSectionIsForwardedWhenGiven() {
        when(client.createPin(anyString(), any())).thenReturn(Map.of("id", "pin-1"));

        service.createPin(null, new CreatePinRequest("board-1", "section-2", null, null, null, null,
                "https://img.example/cat.jpg", null, null));

        assertThat(capturePinBody()).containsEntry("board_section_id", "section-2");
    }

    // ------------------------------------------------------------------
    // Response mapping
    // ------------------------------------------------------------------

    @Test
    void theCreatedPinIsMappedIncludingAPermalinkAndTheWidestImage() {
        when(client.createPin(anyString(), any())).thenReturn(Map.of(
                "id", "pin-1",
                "title", "Title",
                "board_id", "board-1",
                "created_at", "2026-08-03T10:15:30Z",
                "media", Map.of("images", Map.of(
                        "150x150", Map.of("url", "https://img.example/small.jpg"),
                        "originals", Map.of("url", "https://img.example/original.jpg")))));

        PinResponse pin = service.createPin(null, request("https://img.example/cat.jpg", null, null));

        assertThat(pin.id()).isEqualTo("pin-1");
        assertThat(pin.boardId()).isEqualTo("board-1");
        assertThat(pin.pinUrl()).isEqualTo("https://www.pinterest.com/pin/pin-1/");
        assertThat(pin.imageUrl()).isEqualTo("https://img.example/original.jpg");
        assertThat(pin.createdAt()).isNotNull();
    }

    @Test
    void aPinWithNoRenderedMediaYetStillMapsCleanly() {
        // Sandbox in particular often returns a Pin before any image sizes exist.
        when(client.createPin(anyString(), any())).thenReturn(Map.of("id", "pin-1"));

        PinResponse pin = service.createPin(null, request("https://img.example/cat.jpg", null, null));

        assertThat(pin.imageUrl()).isNull();
        assertThat(pin.createdAt()).isNull();
        assertThat(pin.pinUrl()).isEqualTo("https://www.pinterest.com/pin/pin-1/");
    }

    @Test
    void anUnparseableCreatedAtDoesNotFailAnOtherwiseSuccessfulPost() {
        when(client.createPin(anyString(), any())).thenReturn(Map.of(
                "id", "pin-1", "created_at", "Tue, 03 Aug 2026 10:15:30 +0000"));

        PinResponse pin = service.createPin(null, request("https://img.example/cat.jpg", null, null));

        assertThat(pin.id()).isEqualTo("pin-1");
        assertThat(pin.createdAt()).isNull();
    }
}
