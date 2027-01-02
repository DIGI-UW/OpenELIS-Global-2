package org.openelisglobal.analyzer.service;

/** A manual removal from service that still stands. */
public record ManualRemovalView(String id, String takenOutByUserId, String takenOutByName, String takenOutAt,
        String note) {
}
