package com.seatkeeper.booking;

import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The one transaction shape used for every inventory change (hold, confirm, cancel, expiry):
 * a new Spring-managed transaction at READ COMMITTED, so every statement after the event-row
 * lock reads the latest committed data rather than a snapshot taken before the lock.
 *
 * Transient lock failures (InnoDB deadlock or lock-wait timeout) are retried a bounded number
 * of times. This is safe because the failed transaction has already been rolled back in full,
 * and every unit of work re-reads its state after taking the event lock.
 */
@Component
public class InventoryTransactions {

    private static final Logger log = LoggerFactory.getLogger(InventoryTransactions.class);
    static final int MAX_ATTEMPTS = 3;

    private final TransactionTemplate tx;

    public InventoryTransactions(PlatformTransactionManager txManager) {
        this.tx = new TransactionTemplate(txManager);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.tx.setTimeout(30);
    }

    public <T> T run(Supplier<T> work) {
        for (int attempt = 1; ; attempt++) {
            try {
                return tx.execute(status -> work.get());
            } catch (PessimisticLockingFailureException e) {
                if (attempt >= MAX_ATTEMPTS) {
                    throw e;
                }
                log.warn("inventory_tx_retry attempt={} cause={}", attempt, e.getClass().getSimpleName());
                backoff(attempt);
            }
        }
    }

    private static void backoff(int attempt) {
        try {
            Thread.sleep(20L * attempt + ThreadLocalRandom.current().nextInt(20));
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }
}
