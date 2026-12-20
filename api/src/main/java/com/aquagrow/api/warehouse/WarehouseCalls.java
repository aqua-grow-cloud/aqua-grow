package com.aquagrow.api.warehouse;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Checks that the database is not held while the warehouse is asked. */
public final class WarehouseCalls {

    private WarehouseCalls() {
    }

    /**
     * Refuses to go on with a transaction or an open session on this thread: either would hold a database connection
     * for as long as the warehouse takes to answer.
     *
     * @throws IllegalStateException if one is open; a programming error, not something a user can fix
     */
    public static void requireNoOpenSession(EntityManagerFactory entityManagerFactory) {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.hasResource(entityManagerFactory)) {
            throw new IllegalStateException("The feed warehouse is called with a database transaction or session "
                    + "open. Call it outside @Transactional, from a path listed in WarehousePaths.");
        }
    }
}
