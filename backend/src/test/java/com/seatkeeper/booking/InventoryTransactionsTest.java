package com.seatkeeper.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

/** Unit test of the bounded retry: no database needed, transactions are no-ops. */
class InventoryTransactionsTest {

    /** Counts rollbacks so the test can check every failed attempt was rolled back. */
    static class FakeTxManager extends AbstractPlatformTransactionManager {
        final AtomicInteger rollbacks = new AtomicInteger();
        final AtomicInteger commits = new AtomicInteger();

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            commits.incrementAndGet();
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            rollbacks.incrementAndGet();
        }
    }

    @Test
    void retriesDeadlocksThenSucceeds() {
        FakeTxManager tm = new FakeTxManager();
        InventoryTransactions tx = new InventoryTransactions(tm);
        AtomicInteger attempts = new AtomicInteger();
        int result = tx.run(() -> {
            if (attempts.incrementAndGet() < 3) {
                throw new DeadlockLoserDataAccessException("deadlock", null);
            }
            return 42;
        });
        assertThat(result).isEqualTo(42);
        assertThat(attempts.get()).isEqualTo(3);
        assertThat(tm.rollbacks.get()).isEqualTo(2);
        assertThat(tm.commits.get()).isEqualTo(1);
    }

    @Test
    void givesUpAfterMaxAttempts() {
        FakeTxManager tm = new FakeTxManager();
        InventoryTransactions tx = new InventoryTransactions(tm);
        AtomicInteger attempts = new AtomicInteger();
        assertThatThrownBy(() -> tx.run(() -> {
            attempts.incrementAndGet();
            throw new DeadlockLoserDataAccessException("deadlock", null);
        })).isInstanceOf(DeadlockLoserDataAccessException.class);
        assertThat(attempts.get()).isEqualTo(InventoryTransactions.MAX_ATTEMPTS);
        assertThat(tm.rollbacks.get()).isEqualTo(InventoryTransactions.MAX_ATTEMPTS);
    }

    @Test
    void doesNotRetryOtherErrors() {
        InventoryTransactions tx = new InventoryTransactions(new FakeTxManager());
        AtomicInteger attempts = new AtomicInteger();
        assertThatThrownBy(() -> tx.run(() -> {
            attempts.incrementAndGet();
            throw new DataIntegrityViolationException("constraint");
        })).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(attempts.get()).isEqualTo(1);
    }
}
