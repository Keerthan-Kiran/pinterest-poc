package com.bloomsocial.pinterest.service;

import com.bloomsocial.pinterest.model.PinterestAccount;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TokenStoreTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private TokenStore storeAt(Path path) {
        TokenStore store = new TokenStore(objectMapper, path.toString());
        store.load();
        return store;
    }

    private PinterestAccount account(String id) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        return PinterestAccount.builder()
                .accountId(id)
                .username("bloom_" + id)
                .accountType("BUSINESS")
                .accessToken("access-" + id)
                .refreshToken("refresh-" + id)
                .expiresAt(now.plus(30, ChronoUnit.DAYS))
                .refreshTokenExpiresAt(now.plus(365, ChronoUnit.DAYS))
                .scopes("boards:read pins:write")
                .build();
    }

    @Test
    void persistsAcrossInstances(@TempDir Path dir) {
        Path file = dir.resolve("accounts.json");

        TokenStore first = storeAt(file);
        first.save(account("acct-1"));

        // A second instance reading the same file is exactly what a restart looks like.
        TokenStore second = storeAt(file);
        Optional<PinterestAccount> loaded = second.findByAccountId("acct-1");

        assertThat(loaded).isPresent();
        assertThat(loaded.get().getUsername()).isEqualTo("bloom_acct-1");
        assertThat(loaded.get().getRefreshToken()).isEqualTo("refresh-acct-1");
        assertThat(loaded.get().getExpiresAt()).isNotNull();
        assertThat(loaded.get().getScopes()).isEqualTo("boards:read pins:write");
    }

    @Test
    void createsTheParentDirectoryOnFirstWrite(@TempDir Path dir) {
        // The configured default is ./data/pinterest-accounts.json, and ./data will not exist on a
        // fresh checkout.
        Path file = dir.resolve("nested").resolve("deeper").resolve("accounts.json");

        storeAt(file).save(account("acct-1"));

        assertThat(file).exists();
    }

    @Test
    void reconnectingTheSameAccountReplacesItRatherThanDuplicating(@TempDir Path dir) {
        Path file = dir.resolve("accounts.json");
        TokenStore store = storeAt(file);

        store.save(account("acct-1"));
        PinterestAccount reconnected = account("acct-1");
        reconnected.setAccessToken("access-rotated");
        store.save(reconnected);

        List<PinterestAccount> all = store.findAll();
        assertThat(all).hasSize(1);
        assertThat(all.getFirst().getAccessToken()).isEqualTo("access-rotated");
    }

    @Test
    void reconnectingKeepsTheOriginalConnectedAt(@TempDir Path dir) {
        TokenStore store = storeAt(dir.resolve("accounts.json"));

        PinterestAccount original = account("acct-1");
        original.setConnectedAt(Instant.parse("2020-01-01T00:00:00Z"));
        store.save(original);

        // A reconnect arrives with no connectedAt of its own; the first connection date should win.
        PinterestAccount reconnected = account("acct-1");
        reconnected.setConnectedAt(null);
        store.save(reconnected);

        assertThat(store.findByAccountId("acct-1"))
                .get()
                .extracting(PinterestAccount::getConnectedAt)
                .isEqualTo(Instant.parse("2020-01-01T00:00:00Z"));
    }

    @Test
    void findFirstReturnsTheOnlyConnectedAccount(@TempDir Path dir) {
        TokenStore store = storeAt(dir.resolve("accounts.json"));
        assertThat(store.findFirst()).isEmpty();

        store.save(account("acct-1"));

        assertThat(store.findFirst()).get().extracting(PinterestAccount::getAccountId).isEqualTo("acct-1");
    }

    @Test
    void deleteRemovesTheAccountFromDiskToo(@TempDir Path dir) {
        Path file = dir.resolve("accounts.json");
        TokenStore store = storeAt(file);
        store.save(account("acct-1"));

        assertThat(store.delete("acct-1")).isTrue();
        assertThat(store.delete("acct-1")).isFalse();
        assertThat(storeAt(file).findAll()).isEmpty();
    }

    @Test
    void refusesAnAccountWithNoId(@TempDir Path dir) {
        TokenStore store = storeAt(dir.resolve("accounts.json"));
        PinterestAccount nameless = account("acct-1");
        nameless.setAccountId(null);

        assertThatThrownBy(() -> store.save(nameless))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("account id");
    }

    @Test
    void aCorruptStoreDoesNotStopTheAppFromBooting(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("accounts.json");
        Files.writeString(file, "{ this is not json");

        TokenStore store = storeAt(file);

        assertThat(store.findAll()).isEmpty();
        // …and it must still be usable afterwards, so reconnecting fixes it.
        store.save(account("acct-1"));
        assertThat(storeAt(file).findAll()).hasSize(1);
    }
}
