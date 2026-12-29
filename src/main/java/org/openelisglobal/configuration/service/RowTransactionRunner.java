package org.openelisglobal.configuration.service;

import jakarta.persistence.EntityManager;
import java.sql.Savepoint;
import java.util.function.Supplier;
import org.hibernate.Session;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs each catalog CSV row in its own transaction, so a row the database
 * rejects (an over-long column, a duplicate key) is rolled back alone and the
 * rows after it still load. Without a transaction manager, as in plain unit
 * tests, the work runs inline.
 * <p>
 * A loader called inside a caller's read-write transaction (a test fixture, for
 * one) runs its rows in that transaction instead, each behind a savepoint: a
 * rejected row is still rolled back alone, the rows see the caller's
 * uncommitted work, and they commit or roll back with the caller. A row in a
 * transaction of its own saw none of the caller's work and waited forever on
 * the locks the caller held (OGC-1751). A rejected row whose failure passed
 * through a transactional service also marks the caller's transaction
 * rollback-only, as Spring does for any failed participant, so a caller that
 * needs rejected rows skipped alone must not hold a transaction. Startup, the
 * Catalog import and the reload hold none.
 * <p>
 * A dry run executes the whole file in one transaction that is rolled back when
 * the runner is closed, with each row behind its own savepoint. A later row
 * therefore sees what the earlier rows of the file would create or change, as
 * the apply does, and a row the database rejects is rolled back to its
 * savepoint alone (OGC-1466). Rows of another file in the same upload are not
 * seen; applying the files in load order resolves them. The answers a
 * dictionaries file adds are the exception: the preview notes them in
 * {@link ImportRunContext}, where the answer-terminology file of the same
 * upload finds them (OGC-1686).
 */
public final class RowTransactionRunner implements AutoCloseable {

    private final PlatformTransactionManager transactionManager;
    private final TransactionTemplate template;
    private final boolean dryRun;
    private final boolean joinsCaller;
    private TransactionStatus dryRunTransaction;

    public RowTransactionRunner(PlatformTransactionManager transactionManager) {
        this(transactionManager, false);
    }

    public RowTransactionRunner(PlatformTransactionManager transactionManager, boolean dryRun) {
        this.transactionManager = transactionManager;
        this.dryRun = dryRun;
        if (transactionManager == null) {
            template = null;
        } else {
            template = new TransactionTemplate(transactionManager);
            template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        }
        joinsCaller = transactionManager != null && !dryRun
                && TransactionSynchronizationManager.isActualTransactionActive()
                && !TransactionSynchronizationManager.isCurrentTransactionReadOnly();
    }

    public boolean isDryRun() {
        return dryRun;
    }

    public <T> T run(Supplier<T> work) {
        if (template == null) {
            return work.get();
        }
        if (joinsCaller) {
            return behindSavepoint(work);
        }
        if (!dryRun) {
            return template.execute(status -> work.get());
        }
        if (dryRunTransaction == null) {
            DefaultTransactionDefinition definition = new DefaultTransactionDefinition(
                    TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            dryRunTransaction = transactionManager.getTransaction(definition);
        }
        return behindSavepoint(work);
    }

    /** Rolls a dry run's transaction back; an apply has nothing left open. */
    @Override
    public void close() {
        if (dryRunTransaction != null && !dryRunTransaction.isCompleted()) {
            transactionManager.rollback(dryRunTransaction);
        }
        dryRunTransaction = null;
    }

    /**
     * Runs the row in the current transaction behind a savepoint. Work already
     * pending in the session is flushed first, so rolling a rejected row back
     * (which also clears the session of the row's half-written entities) never
     * discards it. Without a JPA entity manager a dry-run row runs in a transaction
     * of its own that is rolled back, and a row joining the caller runs in the
     * transaction manager's nested transaction.
     */
    private <T> T behindSavepoint(Supplier<T> work) {
        EntityManager entityManager = entityManager();
        if (entityManager == null && dryRun) {
            return template.execute(status -> {
                status.setRollbackOnly();
                return work.get();
            });
        }
        if (entityManager == null) {
            TransactionTemplate nested = new TransactionTemplate(transactionManager);
            nested.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
            return nested.execute(status -> work.get());
        }
        Session session = entityManager.unwrap(Session.class);
        session.flush();
        Savepoint savepoint = session.doReturningWork(connection -> connection.setSavepoint());
        try {
            T result = work.get();
            session.flush();
            session.doWork(connection -> connection.releaseSavepoint(savepoint));
            return result;
        } catch (RuntimeException e) {
            session.doWork(connection -> connection.rollback(savepoint));
            session.clear();
            throw e;
        }
    }

    private EntityManager entityManager() {
        if (!(transactionManager instanceof JpaTransactionManager jpa) || jpa.getEntityManagerFactory() == null) {
            return null;
        }
        return EntityManagerFactoryUtils.getTransactionalEntityManager(jpa.getEntityManagerFactory());
    }
}
