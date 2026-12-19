package org.openelisglobal.configuration.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.openelisglobal.common.log.LogEvent;

/**
 * Outcome counters for one catalog CSV file. A handler records every data row
 * as created, updated or skipped and closes the file with a single greppable
 * line: {@code SUMMARY file=<name> domain=<domain> created=<n> updated=<n>
 * skipped=<n>}. Skipped rows are logged with their line number and the reason
 * at the moment they are recorded. Every row outcome is also kept, so an import
 * preview can show the plan line by line.
 */
public final class CsvLoadSummary {

    public enum Outcome {
        CREATED, UPDATED, SKIPPED, UNCHANGED, REMOVED, WARNING
    }

    /**
     * One data row's fate: its line number, outcome and, when skipped, the reason.
     * A removal has no row: line 0, and the reason says what was removed.
     */
    public record RowOutcome(int lineNumber, Outcome outcome, String reason) {
    }

    private final String domain;
    private final String fileName;
    private final List<RowOutcome> rows = new ArrayList<>();
    private final Map<String, Integer> skippedValues = new LinkedHashMap<>();
    private int created;
    private int updated;
    private int skipped;

    public CsvLoadSummary(String domain, String fileName) {
        this.domain = domain;
        this.fileName = fileName;
    }

    public void record(LoadedRow<?> row, String loggingClass, int lineNumber) {
        switch (row.outcome()) {
        case CREATED -> {
            created++;
            rows.add(new RowOutcome(lineNumber, Outcome.CREATED, null));
        }
        case UPDATED -> {
            updated++;
            rows.add(new RowOutcome(lineNumber, Outcome.UPDATED, null));
        }
        case UNCHANGED -> {
            skipped++;
            rows.add(new RowOutcome(lineNumber, Outcome.UNCHANGED, row.reason()));
        }
        default -> skipped(loggingClass, lineNumber, row.reason());
        }
    }

    public void skipped(String loggingClass, int lineNumber, String reason) {
        skipped++;
        rows.add(new RowOutcome(lineNumber, Outcome.SKIPPED, reason));
        LogEvent.logWarn(loggingClass, "processConfiguration",
                "Skipping line " + lineNumber + " in " + fileName + ": " + reason);
    }

    public void removed(String loggingClass, String reason) {
        rows.add(new RowOutcome(0, Outcome.REMOVED, reason));
        LogEvent.logInfo(loggingClass, "processConfiguration", "Removed by " + fileName + ": " + reason);
    }

    public void warned(String loggingClass, int lineNumber, String reason) {
        rows.add(new RowOutcome(lineNumber, Outcome.WARNING, reason));
        LogEvent.logWarn(loggingClass, "processConfiguration",
                "Line " + lineNumber + " in " + fileName + ": " + reason);
    }

    /**
     * OGC-1753: one value of {@code column} was left out while its row still
     * loaded. The line warns, and the SUMMARY line counts the skipped values of
     * each column as {@code <column>Skipped=<n>}.
     */
    public void valueSkipped(String column, String loggingClass, int lineNumber, String reason) {
        skippedValues.merge(column, 1, Integer::sum);
        warned(loggingClass, lineNumber, reason);
    }

    public Map<String, Integer> getSkippedValues() {
        return Collections.unmodifiableMap(skippedValues);
    }

    public String getDomain() {
        return domain;
    }

    public String getFileName() {
        return fileName;
    }

    public int getCreated() {
        return created;
    }

    public int getUpdated() {
        return updated;
    }

    public int getSkipped() {
        return skipped;
    }

    public List<RowOutcome> getRows() {
        return Collections.unmodifiableList(rows);
    }

    public String toLine() {
        StringBuilder line = new StringBuilder("SUMMARY file=" + fileName + " domain=" + domain + " created=" + created
                + " updated=" + updated + " skipped=" + skipped);
        skippedValues.forEach((column, count) -> line.append(' ').append(column).append("Skipped=").append(count));
        return line.toString();
    }

    public void log(String loggingClass) {
        LogEvent.logInfo(loggingClass, "processConfiguration", toLine());
    }

    /**
     * The deepest non-blank message in a cause chain, so a skipped row names the
     * database's own complaint ("value too long for type character varying(10)")
     * rather than the wrapper's ("could not execute batch").
     */
    public static String reason(Throwable failure) {
        String message = null;
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause.getMessage() != null && !cause.getMessage().isBlank()) {
                message = cause.getMessage().trim();
            }
            if (cause.getCause() == cause) {
                break;
            }
        }
        return message != null ? message.replaceFirst("^ERROR: ", "") : failure.getClass().getSimpleName();
    }
}
