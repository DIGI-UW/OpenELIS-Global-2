package org.openelisglobal.resultrun.service;

import java.util.ArrayList;
import java.util.List;
import org.openelisglobal.resultrun.valueholder.RunPositionKind;

/**
 * OGC-1200 FR-I1, FR-I2: lays a batch out from a test's placement rules. The
 * blanks at the start come first, then the controls at the start, then the
 * samples in batch order; a duplicate follows every Nth sample, and a repeating
 * blank or control follows every Nth sample except the last; the controls at
 * the end close the batch. Rules that place nothing plan nothing.
 */
public final class QcPlacementPlanner {

    private QcPlacementPlanner() {
    }

    /**
     * A test's placement rules. Every part is optional: a count of zero, an empty
     * level list or a missing interval places nothing of that kind. A repeating
     * control needs both its interval and its level. With technicianPicks a planned
     * duplicate names no sample; the technician picks it when recording the value.
     */
    public record Rules(int blanksAtStart, Integer blankEvery, List<String> controlsAtStart, List<String> controlsAtEnd,
            Integer controlEvery, String controlEveryLevel, Integer duplicateEvery, boolean technicianPicks) {

        public Rules {
            controlsAtStart = controlsAtStart == null ? List.of() : List.copyOf(controlsAtStart);
            controlsAtEnd = controlsAtEnd == null ? List.of() : List.copyOf(controlsAtEnd);
        }

        public boolean isEmpty() {
            return blanksAtStart <= 0 && !positive(blankEvery) && controlsAtStart.isEmpty() && controlsAtEnd.isEmpty()
                    && !repeatsControl() && !positive(duplicateEvery);
        }

        boolean repeatsControl() {
            return positive(controlEvery) && controlEveryLevel != null && !controlEveryLevel.isBlank();
        }
    }

    /**
     * One planned position: a sample (its analysis), a blank, a control of a level,
     * or a duplicate of a sample (null parent when the technician picks).
     */
    public record Planned(RunPositionKind kind, String analysisId, String controlLevel, String parentAnalysisId) {

        static Planned sample(String analysisId) {
            return new Planned(RunPositionKind.SAMPLE, analysisId, null, null);
        }

        static Planned blank() {
            return new Planned(RunPositionKind.BLANK, null, null, null);
        }

        static Planned control(String level) {
            return new Planned(RunPositionKind.CONTROL, null, level, null);
        }

        static Planned duplicate(String parentAnalysisId) {
            return new Planned(RunPositionKind.DUPLICATE, null, null, parentAnalysisId);
        }
    }

    /** What the rules come to for a batch of a given size (the FR-I1 preview). */
    public record Preview(int blanks, int controls, int duplicates, int positions) {
    }

    /** The positions of a batch of the given samples, in batch order. */
    public static List<Planned> plan(Rules rules, List<String> sampleAnalysisIds) {
        List<Planned> planned = new ArrayList<>();
        if (rules == null || rules.isEmpty() || sampleAnalysisIds == null || sampleAnalysisIds.isEmpty()) {
            return planned;
        }
        for (int i = 0; i < rules.blanksAtStart(); i++) {
            planned.add(Planned.blank());
        }
        rules.controlsAtStart().forEach(level -> planned.add(Planned.control(level)));
        int count = sampleAnalysisIds.size();
        for (int i = 1; i <= count; i++) {
            String analysisId = sampleAnalysisIds.get(i - 1);
            planned.add(Planned.sample(analysisId));
            if (every(rules.duplicateEvery(), i)) {
                planned.add(Planned.duplicate(rules.technicianPicks() ? null : analysisId));
            }
            if (i < count && every(rules.blankEvery(), i)) {
                planned.add(Planned.blank());
            }
            if (i < count && rules.repeatsControl() && every(rules.controlEvery(), i)) {
                planned.add(Planned.control(rules.controlEveryLevel()));
            }
        }
        rules.controlsAtEnd().forEach(level -> planned.add(Planned.control(level)));
        return planned;
    }

    /** The counts of a batch of the given size laid out by the rules. */
    public static Preview preview(Rules rules, int sampleCount) {
        List<String> samples = new ArrayList<>();
        for (int i = 1; i <= sampleCount; i++) {
            samples.add(String.valueOf(i));
        }
        List<Planned> plan = plan(rules, samples);
        int blanks = 0;
        int controls = 0;
        int duplicates = 0;
        for (Planned position : plan) {
            switch (position.kind()) {
            case BLANK -> blanks++;
            case CONTROL -> controls++;
            case DUPLICATE -> duplicates++;
            default -> {
            }
            }
        }
        return new Preview(blanks, controls, duplicates, plan.size());
    }

    private static boolean every(Integer interval, int index) {
        return positive(interval) && index % interval == 0;
    }

    private static boolean positive(Integer value) {
        return value != null && value > 0;
    }
}
