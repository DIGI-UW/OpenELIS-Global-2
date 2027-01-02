package org.openelisglobal.resultrun.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.Test;
import org.openelisglobal.resultrun.service.QcPlacementPlanner.Planned;
import org.openelisglobal.resultrun.service.QcPlacementPlanner.Rules;
import org.openelisglobal.resultrun.valueholder.RunPositionKind;

public class QcPlacementPlannerTest {

    private static List<String> samples(int count) {
        return IntStream.rangeClosed(1, count).mapToObj(i -> "S" + i).collect(Collectors.toList());
    }

    private static String shape(List<Planned> plan) {
        List<String> parts = new ArrayList<>();
        for (Planned p : plan) {
            switch (p.kind()) {
            case SAMPLE -> parts.add(p.analysisId());
            case BLANK -> parts.add("B");
            case CONTROL -> parts.add("C:" + p.controlLevel());
            case DUPLICATE -> parts.add("D:" + (p.parentAnalysisId() == null ? "?" : p.parentAnalysisId()));
            }
        }
        return String.join(" ", parts);
    }

    @Test
    public void leadByIcpMsLaysOutBlankControlsDuplicatesInOrder() {
        Rules rules = new Rules(1, null, List.of("LOW", "NORMAL"), List.of("NORMAL"), null, null, 10, false);

        List<Planned> plan = QcPlacementPlanner.plan(rules, samples(40));

        assertEquals(48, plan.size());
        assertEquals("B C:LOW C:NORMAL S1", shape(plan.subList(0, 4)));
        assertEquals("S10 D:S10 S11", shape(plan.subList(12, 15)));
        assertEquals("S40 D:S40 C:NORMAL", shape(plan.subList(45, 48)));
        assertEquals(4, plan.stream().filter(p -> p.kind() == RunPositionKind.DUPLICATE).count());
    }

    @Test
    public void everyNBlankAndControlFallBetweenSamplesNeverAfterTheLast() {
        Rules rules = new Rules(0, 2, List.of(), List.of(), 3, "HIGH", null, false);

        assertEquals("S1 S2 B S3 C:HIGH S4 B S5 S6", shape(QcPlacementPlanner.plan(rules, samples(6))));
    }

    @Test
    public void technicianPicksLeavesTheDuplicateParentOpen() {
        Rules rules = new Rules(0, null, List.of(), List.of(), null, null, 2, true);

        List<Planned> plan = QcPlacementPlanner.plan(rules, samples(4));

        assertEquals("S1 S2 D:? S3 S4 D:?", shape(plan));
        assertNull(plan.get(2).parentAnalysisId());
    }

    @Test
    public void aBatchSmallerThanTheEveryNGetsNoRepeatingItem() {
        Rules rules = new Rules(0, 10, List.of(), List.of(), 10, "LOW", 10, false);

        assertEquals("S1 S2 S3", shape(QcPlacementPlanner.plan(rules, samples(3))));
    }

    @Test
    public void emptyRulesPlanNothing() {
        Rules none = new Rules(0, null, List.of(), List.of(), null, null, null, false);

        assertTrue(none.isEmpty());
        assertTrue(QcPlacementPlanner.plan(none, samples(5)).isEmpty());
        assertTrue(QcPlacementPlanner.plan(null, samples(5)).isEmpty());
    }

    @Test
    public void aControlEveryNWithoutALevelPlacesNoRepeatingControl() {
        Rules rules = new Rules(0, null, List.of(), List.of(), 2, null, null, false);

        assertTrue(rules.isEmpty());
        assertTrue(QcPlacementPlanner.plan(rules, samples(4)).isEmpty());
    }

    @Test
    public void thePreviewCountsAFortySampleBatch() {
        Rules rules = new Rules(1, null, List.of("LOW", "NORMAL"), List.of("NORMAL"), null, null, 10, false);

        QcPlacementPlanner.Preview preview = QcPlacementPlanner.preview(rules, 40);

        assertEquals(1, preview.blanks());
        assertEquals(3, preview.controls());
        assertEquals(4, preview.duplicates());
        assertEquals(48, preview.positions());
    }
}
