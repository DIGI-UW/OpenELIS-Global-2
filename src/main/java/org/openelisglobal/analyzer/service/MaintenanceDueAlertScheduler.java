package org.openelisglobal.analyzer.service;

import java.time.LocalDate;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Keeps instruments' service status and the EQUIPMENT_MAINTENANCE_DUE and
 * INSTRUMENT_OUT_OF_SERVICE alerts in step with the calendar (OGC-1015 FR-C4,
 * FR-C5): hourly, so a check that lapses at midnight takes the instrument out
 * of service and turns its alert critical within the hour, and shortly after
 * startup. Every relevant save recalculates at once as well. Changes made here
 * are attributed to the system user, as the other alert schedulers do.
 */
@Service
public class MaintenanceDueAlertScheduler {

    private static final Logger logger = LoggerFactory.getLogger(MaintenanceDueAlertScheduler.class);

    private static final String SYSTEM_USER_ID = "1";

    private final InstrumentServiceStatusService serviceStatusService;

    @Autowired
    public MaintenanceDueAlertScheduler(InstrumentServiceStatusService serviceStatusService) {
        this.serviceStatusService = serviceStatusService;
    }

    @Scheduled(initialDelay = 120_000, fixedDelay = 3_600_000)
    public void refreshDueAlerts() {
        try {
            serviceStatusService.refresh(Set.of(), LocalDate.now(), SYSTEM_USER_ID, "Scheduled recalculation");
        } catch (RuntimeException e) {
            logger.error("Could not recalculate the instruments' service status and maintenance alerts", e);
        }
    }
}
