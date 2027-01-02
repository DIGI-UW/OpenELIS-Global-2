package org.openelisglobal.analyzer.service;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import org.openelisglobal.analyzer.form.MaintenanceEventRequest;

/**
 * The maintenance log of the lab's instruments (OGC-1015 FR-B1 to FR-B8):
 * events with their certificates, verified by a second person, archived and
 * never deleted, and the due alerts their next due dates raise. Refusals throw
 * {@link AnalyzerRequestException} with a message key.
 */
public interface AnalyzerMaintenanceService {

    String TYPE_CATEGORY = "EQUIPMENT_MAINTENANCE_TYPE";

    /**
     * The EQUIPMENT_MAINTENANCE_DUE alerts are keyed by instrument and event type,
     * in alert_entity_ref as {@code <analyzerId>/<eventTypeId>} (see
     * {@link #alertRef}): one alert per instrument and check (FR-C4), which a
     * correction, an archive or an unarchive that changes the counting event but
     * not the due state keeps, acknowledgement included.
     */
    String ALERT_ENTITY_TYPE = "AnalyzerMaintenanceDue";

    /** The alert_entity_ref of an instrument and event type's due alert. */
    static String alertRef(String analyzerId, String eventTypeId) {
        return analyzerId + "/" + eventTypeId;
    }

    /**
     * The resolution notes of a due alert, one per cause that ends it: the due date
     * moved past the due-soon window, nothing schedules the check any more (its
     * event archived, or no next due date), or the instrument was retired or is
     * gone.
     */
    String DUE_ENDED_LATER = "Resolved automatically: no longer due within " + MaintenanceDue.DUE_SOON_DAYS + " days";

    String DUE_ENDED_UNSCHEDULED = "Resolved automatically: no longer scheduled";

    String DUE_ENDED_RETIRED = "Resolved automatically: the instrument is retired";

    String DUE_ENDED_GONE = "Resolved automatically: the instrument is gone";

    long MAX_CERTIFICATE_BYTES = 10L * 1024L * 1024L;

    /** The event types, from the EQUIPMENT_MAINTENANCE_TYPE dictionary. */
    List<InstrumentKindOption> eventTypes();

    /** Every instrument in the register, retired ones flagged. */
    List<MaintenanceInstrumentOption> instruments();

    /**
     * The events of the given instruments (every instrument when empty), newest
     * first, and the summary counts for the same scope.
     */
    MaintenanceLog log(Collection<String> analyzerIds, boolean includeArchived, LocalDate today);

    MaintenanceEventView create(MaintenanceEventRequest request, String userId);

    /**
     * Refused once the event is verified (a correction is a new event) or archived.
     */
    MaintenanceEventView update(String eventId, MaintenanceEventRequest request, String userId);

    /**
     * Records the signed-in user as the second person who checked a completed
     * event. Refused for the person who performed, logged or edited it, and when
     * the event changed after the verifier opened it: {@code version} is the
     * {@link MaintenanceEventView#version()} they saw.
     */
    MaintenanceEventView verify(String eventId, String version, String userId);

    MaintenanceEventView archive(String eventId, String userId);

    MaintenanceEventView unarchive(String eventId, String userId);

    /** Attaches or replaces the certificate PDF until the event is verified. */
    MaintenanceEventView attachCertificate(String eventId, String fileName, String contentType, byte[] content,
            String userId);

    /** The certificate PDF, or null when the event has none. */
    MaintenanceCertificateFile certificate(String eventId);

    /**
     * Raises, escalates and resolves the EQUIPMENT_MAINTENANCE_DUE alerts so they
     * match the due dates that count today.
     */
    void refreshDueAlerts(LocalDate today, String userId);
}
