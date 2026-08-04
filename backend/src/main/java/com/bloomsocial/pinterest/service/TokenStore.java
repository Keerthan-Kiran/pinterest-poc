package com.bloomsocial.pinterest.service;

import com.bloomsocial.pinterest.model.PinterestAccount;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
// Spring Boot 4 ships Jackson 3, whose runtime classes live under tools.jackson.*
// (the annotations stay on com.fasterxml.jackson.annotation).
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The POC's stand-in for the {@code social_accounts} table: connected accounts live in one JSON
 * file on disk, keyed by Pinterest account id.
 *
 * <p><strong>Merge note:</strong> this is one of the two seams that change when the POC moves into
 * BloomSocial. Every caller only ever uses {@link #findByAccountId}, {@link #findAll},
 * {@link #save} and {@link #delete}, so swapping this class for {@code SocialAccountRepository}
 * calls (with {@code provider = "PINTEREST"} and the caller's {@code userId}) touches nothing else.
 *
 * <p>Writes go to a temp file and are then moved into place, so a crash mid-write cannot leave a
 * half-written store behind and lose a working refresh token.
 */
@Service
@Slf4j
public class TokenStore {

    private final ObjectMapper objectMapper;
    private final Path storePath;
    private final ReentrantLock lock = new ReentrantLock();

    /** Insertion-ordered so the JSON file stays diff-friendly between saves. */
    private final Map<String, PinterestAccount> accounts = new LinkedHashMap<>();

    public TokenStore(ObjectMapper objectMapper,
                      @Value("${app.token-store-path}") String tokenStorePath) {
        this.objectMapper = objectMapper;
        this.storePath = Path.of(tokenStorePath).toAbsolutePath().normalize();
    }

    @PostConstruct
    void load() {
        lock.lock();
        try {
            if (!Files.exists(storePath)) {
                log.info("No Pinterest token store at {} yet — starting empty", storePath);
                return;
            }
            List<PinterestAccount> loaded = objectMapper.readValue(
                    Files.readAllBytes(storePath), new TypeReference<List<PinterestAccount>>() {});
            accounts.clear();
            for (PinterestAccount account : loaded) {
                if (account.getAccountId() != null) {
                    accounts.put(account.getAccountId(), account);
                }
            }
            log.info("Loaded {} Pinterest account(s) from {}", accounts.size(), storePath);
        } catch (IOException | JacksonException ex) {
            // A corrupt or unreadable store must not stop the app from booting — the user can
            // always reconnect, which overwrites it.
            log.error("Could not read Pinterest token store at {}: {}", storePath, ex.getMessage());
        } finally {
            lock.unlock();
        }
    }

    public Optional<PinterestAccount> findByAccountId(String accountId) {
        lock.lock();
        try {
            return Optional.ofNullable(accounts.get(accountId));
        } finally {
            lock.unlock();
        }
    }

    /** The account the UI acts on when no id is given — the POC connects one account at a time. */
    public Optional<PinterestAccount> findFirst() {
        lock.lock();
        try {
            return accounts.values().stream().findFirst();
        } finally {
            lock.unlock();
        }
    }

    public List<PinterestAccount> findAll() {
        lock.lock();
        try {
            return new ArrayList<>(accounts.values());
        } finally {
            lock.unlock();
        }
    }

    /** Upsert by account id: reconnecting the same Pinterest account replaces its tokens. */
    public PinterestAccount save(PinterestAccount account) {
        if (account.getAccountId() == null || account.getAccountId().isBlank()) {
            throw new IllegalArgumentException("Cannot store a Pinterest account without an account id");
        }
        lock.lock();
        try {
            account.setUpdatedAt(Instant.now());
            if (account.getConnectedAt() == null) {
                PinterestAccount existing = accounts.get(account.getAccountId());
                account.setConnectedAt(existing != null && existing.getConnectedAt() != null
                        ? existing.getConnectedAt()
                        : Instant.now());
            }
            accounts.put(account.getAccountId(), account);
            flush();
            return account;
        } finally {
            lock.unlock();
        }
    }

    public boolean delete(String accountId) {
        lock.lock();
        try {
            boolean removed = accounts.remove(accountId) != null;
            if (removed) {
                flush();
                log.info("Disconnected Pinterest account {}", accountId);
            }
            return removed;
        } finally {
            lock.unlock();
        }
    }

    /** Absolute path of the backing file — surfaced in logs and the status endpoint for debugging. */
    public Path getStorePath() {
        return storePath;
    }

    /** Caller must hold {@link #lock}. */
    private void flush() {
        try {
            Path parent = storePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path temp = Files.createTempFile(parent, "pinterest-accounts", ".tmp");
            objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValue(temp.toFile(), new ArrayList<>(accounts.values()));
            try {
                Files.move(temp, storePath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                // Some Windows filesystems refuse an atomic move across the same volume; a plain
                // replace is still better than writing the destination in place.
                Files.move(temp, storePath, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | JacksonException ex) {
            // Losing a refresh token silently is far worse than failing the request that caused it,
            // so a failed write is fatal to the call rather than logged and swallowed.
            throw new IllegalStateException(
                    "Failed to write Pinterest token store at " + storePath + ": " + ex.getMessage(), ex);
        }
    }
}
