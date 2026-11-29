package com.seatkeeper.booking;

import java.util.function.Supplier;

import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The one transaction shape used for every inventory change (hold, confirm, cancel, expiry):
 * a new Spring-managed transaction at READ COMMITTED, so every statement after the event-row
 * lock reads the latest committed data rather than a snapshot taken before the lock.
 */
@Component
public class InventoryTransactions {

    private final TransactionTemplate tx;

    public InventoryTransactions(PlatformTransactionManager txManager) {
        this.tx = new TransactionTemplate(txManager);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.tx.setTimeout(30);
    }

    public <T> T run(Supplier<T> work) {
        return tx.execute(status -> work.get());
    }
}
