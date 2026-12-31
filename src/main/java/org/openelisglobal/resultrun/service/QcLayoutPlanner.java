package org.openelisglobal.resultrun.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.openelisglobal.resultrun.service.QcPlacementPlanner.Planned;
import org.openelisglobal.resultrun.valueholder.RunPositionKind;

/**
 * Lays a batch out by a named QC layout (OGC-1200 FR-I5, FR-I6). The layout's
 * slots are walked in order: a listed slot holds its blank, control or
 * duplicate, and every other slot holds the next sample of the batch. When the
 * batch has fewer samples than the layout has sample places, the empty sample
 * places go, and so do the blanks and controls between the last sample placed
 * and the layout's last sample place, unless the run would then have no blank,
 * or no control of that level: the first such slot then stays, so a short batch
 * keeps every kind of QC its layout has. The slots after the layout's last
 * sample place, its closing QC, always stay. A duplicate whose sample is not
 * there is left out, unless the run would then have no duplicate: the first
 * such duplicate then repeats the last sample placed. Samples beyond the
 * layout's sample places follow it, in batch order.
 */
final class QcLayoutPlanner {

    /**
     * A listed slot: a blank, a control of a level, or a duplicate of the sample in
     * another slot (or, with no slot, of the next sample placed).
     */
    record Slot(int slot, RunPositionKind kind, String controlLevel, Integer duplicateOfSlot) {
    }

    private QcLayoutPlanner() {
    }

    /** How many of a layout's slots hold a sample. */
    static int samplePlaces(int capacity, List<Slot> slots) {
        return capacity - (int) slots.stream().filter(slot -> slot.slot() >= 1 && slot.slot() <= capacity).count();
    }

    static List<Planned> plan(int capacity, List<Slot> slots, List<String> samples) {
        Map<Integer, Slot> listed = new HashMap<>();
        slots.forEach(slot -> listed.put(slot.slot(), slot));
        Map<Integer, String> sampleAt = new HashMap<>();
        int next = 0;
        int lastSamplePlace = 0;
        int lastPlaced = 0;
        for (int slot = 1; slot <= capacity; slot++) {
            if (listed.containsKey(slot)) {
                continue;
            }
            lastSamplePlace = slot;
            if (next < samples.size()) {
                sampleAt.put(slot, samples.get(next++));
                lastPlaced = slot;
            }
        }
        Set<String> covered = new HashSet<>();
        for (Slot qc : slots) {
            if (qc.slot() >= 1 && qc.slot() <= capacity && (qc.slot() <= lastPlaced || qc.slot() >= lastSamplePlace)) {
                covered.add(qcKind(qc));
            }
        }
        String stand = lastPlaced > 0 && slots.stream()
                .filter(qc -> qc.kind() == RunPositionKind.DUPLICATE && qc.slot() >= 1 && qc.slot() <= capacity)
                .allMatch(qc -> duplicated(qc, sampleAt, capacity) == null) ? sampleAt.get(lastPlaced) : null;
        List<Planned> plan = new ArrayList<>();
        for (int slot = 1; slot <= capacity; slot++) {
            Slot qc = listed.get(slot);
            if (qc == null) {
                if (sampleAt.containsKey(slot)) {
                    plan.add(Planned.sample(sampleAt.get(slot)));
                }
                continue;
            }
            if (slot > lastPlaced && slot < lastSamplePlace && qc.kind() != RunPositionKind.DUPLICATE
                    && !covered.add(qcKind(qc))) {
                continue;
            }
            switch (qc.kind()) {
            case BLANK -> plan.add(Planned.blank());
            case CONTROL -> plan.add(Planned.control(qc.controlLevel()));
            case DUPLICATE -> {
                String parent = duplicated(qc, sampleAt, capacity);
                if (parent == null) {
                    parent = stand;
                    stand = null;
                }
                if (parent != null) {
                    plan.add(Planned.duplicate(parent));
                }
            }
            default -> {
            }
            }
        }
        for (int index = next; index < samples.size(); index++) {
            plan.add(Planned.sample(samples.get(index)));
        }
        return plan;
    }

    /** A blank, or a control of its level: the QC a run should not lose. */
    private static String qcKind(Slot qc) {
        return qc.kind() == RunPositionKind.CONTROL ? "CONTROL:" + qc.controlLevel() : qc.kind().name();
    }

    /**
     * The sample a duplicate slot repeats: the sample in the slot it names, or with
     * no slot named the next sample placed after it; null when that place is empty.
     */
    private static String duplicated(Slot qc, Map<Integer, String> sampleAt, int capacity) {
        return qc.duplicateOfSlot() == null ? nextSample(sampleAt, qc.slot(), capacity)
                : sampleAt.get(qc.duplicateOfSlot());
    }

    private static String nextSample(Map<Integer, String> sampleAt, int after, int capacity) {
        for (int slot = after + 1; slot <= capacity; slot++) {
            if (sampleAt.containsKey(slot)) {
                return sampleAt.get(slot);
            }
        }
        return null;
    }
}
