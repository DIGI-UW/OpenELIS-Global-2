package org.openelisglobal.analyzer.service;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import org.openelisglobal.analyzer.form.RequiredCheckRequest;

/**
 * Instruments' required checks and service status (OGC-1015 FR-C1 to FR-C5,
 * FR-D1 to FR-D7). The status and its reasons are worked out here, on the
 * server, by {@link RequiredCheckRules}; every screen reads them. Each change
 * of status is recorded with its cause, raises or resolves the
 * INSTRUMENT_OUT_OF_SERVICE alert, and the EQUIPMENT_MAINTENANCE_DUE alerts
 * follow the checks. Refusals throw {@link AnalyzerRequestException} with a
 * message key.
 */
public interface InstrumentServiceStatusService {

    /**
     * The alert entity type of INSTRUMENT_OUT_OF_SERVICE; the ref is the analyzer
     * id.
     */
    String OUT_OF_SERVICE_ALERT_ENTITY_TYPE = "AnalyzerServiceStatus";

    /** The note subject of a manual take out of service. */
    String TAKE_OUT_NOTE_SUBJECT = "Out of service";

    /** The note subject of a return to service. */
    String RETURN_NOTE_SUBJECT = "Returned to service";

    /** One instrument's status, reasons, active checks and manual removal. */
    ServiceStatusView status(String analyzerId, LocalDate today);

    /** Every instrument's status summary, by analyzer id. */
    Map<String, InstrumentStatusSummary> summaries(LocalDate today);

    ServiceStatusView addCheck(String analyzerId, RequiredCheckRequest request, String userId);

    ServiceStatusView updateCheck(String analyzerId, String checkId, RequiredCheckRequest request, String userId);

    /** A check is deactivated, never deleted. */
    ServiceStatusView deactivateCheck(String analyzerId, String checkId, String userId);

    /** Takes the instrument out of service by hand; the note is required. */
    ServiceStatusView takeOutOfService(String analyzerId, String note, String userId);

    /**
     * Clears the manual reason only; an automatic reason that still stands keeps
     * the instrument out of service.
     */
    ServiceStatusView returnToService(String analyzerId, String note, String userId);

    /**
     * Works out the status of the given instruments (every instrument when empty),
     * records each change with its cause, raises, updates or resolves their
     * INSTRUMENT_OUT_OF_SERVICE alerts, then refreshes every due alert.
     */
    void refresh(Collection<String> analyzerIds, LocalDate today, String userId, String cause);

    /**
     * Raises, escalates and resolves the EQUIPMENT_MAINTENANCE_DUE alerts so they
     * match today's due dates: each active check's, and for an event type without a
     * check the next due date its events carry.
     */
    void refreshDueAlerts(LocalDate today, String userId);
}
