package org.openelisglobal.resultrun.service;

import static org.junit.Assert.assertEquals;

import java.util.List;
import org.junit.Test;
import org.openelisglobal.resultrun.service.QcPlacementPlanner.Planned;
import org.openelisglobal.resultrun.valueholder.RunPositionKind;

public class QcLayoutPlannerTest {

    private static QcLayoutPlanner.Slot blank(int slot) {
        return new QcLayoutPlanner.Slot(slot, RunPositionKind.BLANK, null, null);
    }

    private static QcLayoutPlanner.Slot control(int slot, String level) {
        return new QcLayoutPlanner.Slot(slot, RunPositionKind.CONTROL, level, null);
    }

    private static QcLayoutPlanner.Slot duplicate(int slot, Integer of) {
        return new QcLayoutPlanner.Slot(slot, RunPositionKind.DUPLICATE, null, of);
    }

    private static String describe(List<Planned> plan) {
        StringBuilder text = new StringBuilder();
        for (Planned planned : plan) {
            if (text.length() > 0) {
                text.append(' ');
            }
            text.append(switch (planned.kind()) {
            case SAMPLE -> planned.analysisId();
            case BLANK -> "B";
            case CONTROL -> planned.controlLevel().substring(0, 1);
            case DUPLICATE -> "D" + planned.parentAnalysisId();
            });
        }
        return text.toString();
    }

    @Test
    public void everySlotTheLayoutDoesNotListHoldsTheNextSample() {
        List<Planned> plan = QcLayoutPlanner.plan(8,
                List.of(blank(1), control(2, "LOW"), duplicate(5, 3), control(8, "HIGH")), List.of("a", "b", "c", "d"));

        assertEquals("B L a b Da c d H", describe(plan));
    }

    @Test
    public void aDuplicateOfTheNextSampleRepeatsTheSamplePlacedAfterIt() {
        List<Planned> plan = QcLayoutPlanner.plan(4, List.of(duplicate(2, null)), List.of("a", "b", "c"));

        assertEquals("a Db b c", describe(plan));
    }

    @Test
    public void withFewerSamplesThanPlacesTheUnusedMiddleIsDroppedButItsOnlyDuplicateAndTheClosingQcKept() {
        List<Planned> plan = QcLayoutPlanner.plan(10,
                List.of(blank(1), blank(5), duplicate(6, 4), control(9, "NORMAL"), control(10, "HIGH")),
                List.of("a", "b"));

        assertEquals("B a b Db N H", describe(plan));
    }

    @Test
    public void aShortBatchKeepsTheOnlyControlOfALevelAndTheOnlyBlankThatSatAmongTheEmptyPlaces() {
        List<Planned> plan = QcLayoutPlanner.plan(5, List.of(control(4, "NORMAL")), List.of("a", "b", "c"));

        assertEquals("a b c N", describe(plan));
        assertEquals("a B L H",
                describe(QcLayoutPlanner.plan(9,
                        List.of(blank(3), control(4, "LOW"), control(6, "LOW"), control(7, "HIGH"), control(9, "HIGH")),
                        List.of("a"))));
    }

    @Test
    public void aShortBatchKeepsTheDuplicateOfASamplePlacedButNotOfAnEmptyPlace() {
        List<Planned> plan = QcLayoutPlanner.plan(7, List.of(duplicate(3, 1), duplicate(4, null), duplicate(6, 5)),
                List.of("a", "b"));

        assertEquals("a b Da", describe(plan));
    }

    @Test
    public void aRunWhoseOnlyDuplicateNamesAnEmptyPlaceDuplicatesTheLastSamplePlaced() {
        assertEquals("a Db b", describe(QcLayoutPlanner.plan(5, List.of(duplicate(2, 4)), List.of("a", "b"))));
        assertEquals("a b Db", describe(QcLayoutPlanner.plan(5, List.of(duplicate(5, 4)), List.of("a", "b"))));
        assertEquals("a b Db", describe(QcLayoutPlanner.plan(5, List.of(duplicate(5, null)), List.of("a", "b"))));
    }

    @Test
    public void aDuplicateOfAnEmptyPlaceIsLeftOutWhenAnotherDuplicateRunsAndAnEmptyBatchHasNone() {
        assertEquals("a b Da",
                describe(QcLayoutPlanner.plan(6, List.of(duplicate(3, 1), duplicate(6, 5)), List.of("a", "b"))));
        assertEquals("", describe(QcLayoutPlanner.plan(5, List.of(duplicate(5, 4)), List.of())));
    }

    @Test
    public void samplesBeyondTheSamplePlacesFollowTheLayout() {
        List<Planned> plan = QcLayoutPlanner.plan(3, List.of(blank(1)), List.of("a", "b", "c"));

        assertEquals("B a b c", describe(plan));
    }

    @Test
    public void theSamplePlacesAreTheCapacityLessTheQcSlots() {
        assertEquals(5, QcLayoutPlanner.samplePlaces(8, List.of(blank(1), control(2, "LOW"), duplicate(5, null))));
    }
}
