package org.openelisglobal.notification.service;

import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManagerFactory;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.event.service.spi.EventListenerRegistry;
import org.hibernate.event.spi.EventType;
import org.hibernate.event.spi.PostUpdateEvent;
import org.hibernate.event.spi.PostUpdateEventListener;
import org.hibernate.persister.entity.EntityPersister;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.resultvalidation.event.ResultsValidatedEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Hands every test that a save moves to released, canceled or rejected to
 * {@link TestNotificationService#notifyOrdersSettled} once that save commits,
 * whichever screen or workflow made the change: Modify Order, specimen
 * rejection, microbiology and pathology release, as well as result validation.
 * The tests of one save go in one call, after the commit, and nothing goes when
 * the save rolls back.
 *
 * <p>
 * It listens to Hibernate's updates rather than to each workflow, because
 * several of them change a test's status without any event of their own. A test
 * that result validation releases in the same save is left out: its
 * {@link ResultsValidatedEvent} reaches
 * {@link TestNotificationService#notifyReleased}, which sends the patient's
 * result before it checks the order, so the ready notice can count that result
 * as sent (OGC-1506 FR-F3). Checking the order from here as well raced that
 * send and could queue the notice first.
 *
 * <p>
 * Hibernate calls this listener in the middle of a flush, where a query would
 * flush again and break the save. So the save only notes which test got which
 * status, and the statuses, which may still have to be read from the database,
 * are looked up after the commit.
 */
@Component
public class AnalysisSettledListener implements PostUpdateEventListener {

    private static final long serialVersionUID = 1L;

    private static final String STATUS_PROPERTY = "statusId";

    private static final String UNKNOWN_STATUS_ID = "-1";

    private static final List<AnalysisStatus> SETTLED = List.of(AnalysisStatus.Finalized, AnalysisStatus.Canceled,
            AnalysisStatus.SampleRejected);

    @Autowired
    private transient EntityManagerFactory entityManagerFactory;
    @Autowired
    private transient IStatusService statusService;
    @Lazy
    @Autowired
    private transient TestNotificationService testNotificationService;

    @PostConstruct
    public void register() {
        entityManagerFactory.unwrap(SessionFactoryImplementor.class).getServiceRegistry()
                .getService(EventListenerRegistry.class).appendListeners(EventType.POST_UPDATE, this);
    }

    /**
     * Never fails the save: anything that goes wrong here is logged, and the notice
     * is the only thing lost.
     */
    @Override
    public void onPostUpdate(PostUpdateEvent event) {
        try {
            if (event.getEntity() instanceof Analysis) {
                noteStatusChange(event);
            }
        } catch (RuntimeException e) {
            LogEvent.logError(this.getClass().getSimpleName(), "onPostUpdate",
                    "could not hand analysis " + event.getId() + " to the ready notice");
            LogEvent.logError(e);
        }
    }

    @Override
    public boolean requiresPostCommitHanding(EntityPersister persister) {
        return false;
    }

    /**
     * Adds the test to this transaction's list, which goes out in one call after
     * the commit. With no transaction to wait for, it goes out at once.
     */
    private void noteStatusChange(PostUpdateEvent event) {
        int index = statusIndex(event.getPersister());
        if (index < 0) {
            return;
        }
        Object now = event.getState()[index];
        Object before = event.getOldState() == null ? null : event.getOldState()[index];
        if (now == null || now.equals(before)) {
            return;
        }
        StatusChange change = new StatusChange(String.valueOf(event.getId()), String.valueOf(now));
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            settledTests().changes.add(change);
        } else if (settledStatusIds().contains(change.statusId())) {
            testNotificationService.notifyOrdersSettled(List.of(change.analysisId()));
        }
    }

    private static int statusIndex(EntityPersister persister) {
        String[] names = persister.getPropertyNames();
        for (int i = 0; i < names.length; i++) {
            if (STATUS_PROPERTY.equals(names[i])) {
                return i;
            }
        }
        return -1;
    }

    /**
     * The ids of the statuses that settle a test. A status the database lacks
     * resolves to "-1" and is left out, so one missing status cannot stop the
     * others from being heard.
     */
    private Set<String> settledStatusIds() {
        Set<String> ids = new HashSet<>();
        for (AnalysisStatus status : SETTLED) {
            ids.add(statusService.getStatusID(status));
        }
        ids.remove(UNKNOWN_STATUS_ID);
        return ids;
    }

    /**
     * Notes the tests result validation released in this transaction, which the
     * release itself takes to the ready notice. Published inside the validating
     * save, it is heard on that save's thread, before the commit.
     */
    @EventListener
    public void onResultsValidated(ResultsValidatedEvent event) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        SettledTests settled = settledTests();
        for (Long analysisId : event.analysisIds()) {
            settled.validatedIds.add(String.valueOf(analysisId));
        }
    }

    private SettledTests settledTests() {
        for (TransactionSynchronization synchronization : TransactionSynchronizationManager.getSynchronizations()) {
            if (synchronization instanceof SettledTests settled) {
                return settled;
            }
        }
        SettledTests settled = new SettledTests();
        TransactionSynchronizationManager.registerSynchronization(settled);
        return settled;
    }

    private record StatusChange(String analysisId, String statusId) {
    }

    /**
     * The tests one transaction settled, less those its result validation released.
     * A failure to hand them over is logged and never reaches the save, which has
     * already committed.
     */
    private final class SettledTests implements TransactionSynchronization {

        private final Set<StatusChange> changes = new LinkedHashSet<>();

        private final Set<String> validatedIds = new HashSet<>();

        @Override
        public void afterCommit() {
            try {
                Set<String> settledIds = settledStatusIds();
                List<String> handedOver = changes.stream().filter(change -> settledIds.contains(change.statusId()))
                        .map(StatusChange::analysisId).filter(id -> !validatedIds.contains(id)).distinct().toList();
                if (!handedOver.isEmpty()) {
                    testNotificationService.notifyOrdersSettled(handedOver);
                }
            } catch (RuntimeException e) {
                LogEvent.logError(AnalysisSettledListener.class.getSimpleName(), "afterCommit",
                        "could not hand analyses " + changes + " to the ready notice");
                LogEvent.logError(e);
            }
        }
    }
}
