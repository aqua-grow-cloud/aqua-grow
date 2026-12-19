package com.aquagrow.warehouse.idempotency;

import com.aquagrow.warehouse.exception.BusinessException;
import com.aquagrow.warehouse.security.TenantGuard;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Makes a request safe to repeat: the first request with a key runs, and a repeat of it gets the first response.
 *
 * The key, the request's own writes and the stored response commit or roll back together, in the caller's
 * transaction if there is one. So a refused request leaves no key behind, and its key can be used again.
 *
 * Keys belong to a company ({@code tenant_id}): two companies may use the same key. They are kept 90 days.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class IdempotencyService {

    static final Duration RETENTION = Duration.ofDays(90);

    private static final int MAX_KEY_LENGTH = 255;

    /** Its own, so that a change to the application's JSON settings cannot change the hash of a stored request. */
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    /**
     * Inserts the key unless the company has it. A row another transaction has inserted but not committed makes
     * this wait for that transaction: if it commits, nothing is inserted; if it rolls back, this inserts.
     */
    private static final String CLAIM = """
            insert into warehouse.idempotency_keys
                (id, tenant_id, idem_key, operation, request_hash, burned, created_at)
            values (:id, :tenantId, :key, :operation, cast(:hash as varchar), :burned, :createdAt)
            on conflict (tenant_id, idem_key) do nothing""";

    /** Of two transactions, the second waits for the first's commit, then finds the key burned and changes nothing. */
    private static final String BURN = """
            update warehouse.idempotency_keys set burned = true
            where tenant_id = :tenantId and idem_key = :key and not burned""";

    private static final int MAX_OPERATION_LENGTH = 100;

    private final IdempotencyRepository records;
    private final EntityManager entityManager;

    /**
     * Runs {@code action} once per company and key.
     *
     * @param body what identifies the request: its operation, the ids in its path and its payload, so that one key
     *             cannot stand for two different requests
     * @return the action's result, or for a repeat of the request the result it stored
     * @throws IdempotencyConflictException if the key was used for another request, or was cancelled
     */
    public <T> T execute(String companyId, String key, Object body, Class<T> type, Supplier<T> action) {
        requireKey(key);
        if (!(body instanceof IdempotentRequest request)) {
            throw new IllegalArgumentException("An idempotent request is identified by an IdempotentRequest");
        }
        String operation = requireOperation(request.operation());
        String hash = hash(body);
        for (int attempt = 0; attempt < 3; attempt++) {
            if (claim(companyId, key, operation, hash, false)) {
                T result = action.get();
                require(companyId, key).setResponse(JSON.writeValueAsString(result));
                return result;
            }
            Optional<IdempotencyRecord> found = records.findByTenantIdAndIdemKey(companyId, key);
            if (found.isEmpty()) {
                // Purged in between: claim it again
                continue;
            }
            IdempotencyRecord record = found.get();
            if (record.isBurned()) {
                throw new IdempotencyConflictException(IdempotencyConflictException.Reason.CANCELLED);
            }
            if (!hash.equals(record.getRequestHash())) {
                throw new IdempotencyConflictException(IdempotencyConflictException.Reason.OTHER_REQUEST);
            }
            if (record.getResponse() == null) {
                // Only this transaction can see a key without its response: the same key used twice inside it
                throw new IllegalStateException("The key " + key + " is already in use in this transaction");
            }
            return JSON.readValue(record.getResponse(), type);
        }
        throw new IllegalStateException("Could not claim the key " + key);
    }

    /**
     * Cancels a key, so that no request can run with it from now on, and returns the response of the request that
     * used it, if one did. A request with the key that is running now is waited for.
     *
     * Only the call that cancels the key gets {@code burnedNow}; a repeated or concurrent burn does not, so that the
     * request's effect is undone once.
     *
     * @param operation the operation the key is expected to have been used for
     * @throws IdempotencyConflictException if the key was used or cancelled for another operation
     */
    public <T> BurnResult<T> burn(String companyId, String key, String operation, Class<T> type) {
        requireKey(key);
        requireOperation(operation);
        if (claim(companyId, key, operation, null, true)) {
            return new BurnResult<>(true, Optional.empty());
        }
        IdempotencyRecord record = require(companyId, key);
        if (!operation.equals(record.getOperation())) {
            throw new IdempotencyConflictException(IdempotencyConflictException.Reason.OTHER_REQUEST);
        }
        // SQL, so the record loaded above stays as it was read: its response is final once committed
        boolean burnedNow = entityManager.createNativeQuery(BURN)
                .setParameter("tenantId", companyId)
                .setParameter("key", key)
                .executeUpdate() == 1;
        return new BurnResult<>(burnedNow,
                Optional.ofNullable(record.getResponse()).map(response -> JSON.readValue(response, type)));
    }

    /** Deletes keys older than 90 days, cancelled ones included. */
    public int purgeExpired() {
        int deleted = entityManager
                .createNativeQuery("delete from warehouse.idempotency_keys where created_at < :cutoff")
                .setParameter("cutoff", Instant.now().minus(RETENTION))
                .executeUpdate();
        log.info("Purged {} idempotency keys older than {} days", deleted, RETENTION.toDays());
        return deleted;
    }

    @Scheduled(cron = "${warehouse.idempotency.purge-cron:0 17 3 * * *}")
    public void purgeExpiredDaily() {
        purgeExpired();
    }

    /** True if this transaction now holds the key. */
    private boolean claim(String companyId, String key, String operation, String hash, boolean burned) {
        if (companyId == null || companyId.isBlank()) {
            throw new IllegalArgumentException("An idempotency key needs a company");
        }
        // The insert is SQL, which the entity listener does not see: the caller may only use its own company's keys
        TenantGuard.checkPersist(IdempotencyRecord.builder().tenantId(companyId).build());
        return entityManager.createNativeQuery(CLAIM)
                .setParameter("id", UUID.randomUUID().toString())
                .setParameter("tenantId", companyId)
                .setParameter("key", key)
                .setParameter("operation", operation)
                .setParameter("hash", hash)
                .setParameter("burned", burned)
                .setParameter("createdAt", Instant.now())
                .executeUpdate() == 1;
    }

    private IdempotencyRecord require(String companyId, String key) {
        return records.findByTenantIdAndIdemKey(companyId, key)
                .orElseThrow(() -> new IllegalStateException("The key " + key + " has gone"));
    }

    private static void requireKey(String key) {
        if (key == null || key.isBlank()) {
            throw new BusinessException("An Idempotency-Key header is needed");
        }
        if (key.length() > MAX_KEY_LENGTH) {
            throw new BusinessException("The Idempotency-Key can have at most " + MAX_KEY_LENGTH + " characters");
        }
    }

    private static String requireOperation(String operation) {
        if (operation == null || operation.isBlank() || operation.length() > MAX_OPERATION_LENGTH) {
            throw new IllegalArgumentException("An operation name of up to " + MAX_OPERATION_LENGTH
                    + " characters is needed");
        }
        return operation;
    }

    private static String hash(Object body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(JSON.writeValueAsBytes(body)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
