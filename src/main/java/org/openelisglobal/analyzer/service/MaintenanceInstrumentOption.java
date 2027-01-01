package org.openelisglobal.analyzer.service;

/**
 * An instrument the Maintenance page can scope to or log an event for. A
 * retired one keeps its history but takes no new event.
 */
public record MaintenanceInstrumentOption(String id, String name, String kindLabel, boolean retired) {
}
