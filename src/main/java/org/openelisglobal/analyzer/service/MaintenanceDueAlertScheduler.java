package org.openelisglobal.analyzer.service;

import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Keeps the EQUIPMENT_MAINTENANCE_DUE alerts in step with the calendar
 * (OGC-1015 FR-C4): hourly, so a due date that turns critical at midnight is
 * raised within the hour, and shortly after startup. Saving an event refreshes
 * them at once as well. Resolutions made here are attributed to the system
 * user, as the other alert schedulers do.
 */
@Service
public class MaintenanceDueAlertScheduler {

    private static final Logger logger = LoggerFactory.getLogger(MaintenanceDueAlertScheduler.class);

    private static final String SYSTEM_USER_ID = "1";

    private final AnalyzerMaintenanceService maintenanceService;

    @Autowired
    public MaintenanceDueAlertScheduler(AnalyzerMaintenanceService maintenanceService) {
        this.maintenanceService = maintenanceService;
    }

    @Scheduled(initialDelay = 120_000, fixedDelay = 3_600_000)
    public void refreshDueAlerts() {
        try {
            maintenanceService.refreshDueAlerts(LocalDate.now(), SYSTEM_USER_ID);
        } catch (RuntimeException e) {
            logger.error("Could not refresh the instrument maintenance due alerts", e);
        }
    }
}
