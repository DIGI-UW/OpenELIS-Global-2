package org.openelisglobal.reports.action.implementation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import org.junit.Test;
import org.openelisglobal.reports.action.implementation.reportBeans.ClinicalPatientData;
import org.openelisglobal.result.valueholder.Result;

public class PatientReportReflexComparatorTest {

    private static final List<Comparator<ClinicalPatientData>> COMPARATORS = List.of(
            PatientClinicalReport.REPORT_ITEM_COMPARATOR, TBPatientReport.REPORT_ITEM_COMPARATOR,
            PatientCILNSPClinical.REPORT_ITEM_COMPARATOR, PatientCILNSPClinical_vreduit.REPORT_ITEM_COMPARATOR);

    @Test
    public void comparators_satisfyStrictWeakOrderingForMixedReflexAndStandardItems() {
        List<ClinicalPatientData> items = List.of(item("ACC1-1", 1, "Blood", "10", "100", 1),
                item("ACC1-1", 1, "Blood", "10", null, 5), item("ACC1-1", 1, "Blood", "10", "10", 10),
                item("ACC1-1", 1, "Blood", "10", null, 2), item("ACC1-1", 1, "Blood", "10", "10", 3),
                item("ACC1-1", 1, "Blood", "10", "100", 8));

        for (Comparator<ClinicalPatientData> comparator : COMPARATORS) {
            for (ClinicalPatientData a : items) {
                assertEquals(0, comparator.compare(a, a));
                for (ClinicalPatientData b : items) {
                    int ab = Integer.signum(comparator.compare(a, b));
                    int ba = Integer.signum(comparator.compare(b, a));
                    assertEquals(-ab, ba);
                    for (ClinicalPatientData c : items) {
                        int bc = Integer.signum(comparator.compare(b, c));
                        int ac = Integer.signum(comparator.compare(a, c));
                        if (ab < 0 && bc < 0) {
                            assertTrue("Expected transitivity: a < b and b < c implies a < c", ac < 0);
                        }
                        if (ab == 0 && bc == 0) {
                            assertEquals("Expected equivalence transitivity", 0, ac);
                        }
                    }
                }
            }
        }
    }

    @Test
    public void comparators_sortLargeMixedReflexListWithoutTimSortContractViolation() {
        for (Comparator<ClinicalPatientData> comparator : COMPARATORS) {
            List<ClinicalPatientData> items = new ArrayList<>();
            for (int i = 0; i < 64; i++) {
                String parentId;
                int sortOrder;
                if (i % 3 == 0) {
                    parentId = "100";
                    sortOrder = 1 + (i % 4);
                } else if (i % 3 == 1) {
                    parentId = null;
                    sortOrder = 5 + (i % 4);
                } else {
                    parentId = "10";
                    sortOrder = 10 + (i % 4);
                }
                items.add(item("ACC1-1", 1, "Blood", "10", parentId, sortOrder));
            }

            Collections.sort(items, comparator);

            // Standard items (null parent) first, then parent "10", then parent "100"
            int phase = 0;
            for (ClinicalPatientData sorted : items) {
                if (sorted.getParentResult() == null) {
                    assertEquals(0, phase);
                } else if ("10".equals(sorted.getParentResult().getId())) {
                    assertTrue(phase <= 1);
                    phase = 1;
                } else if ("100".equals(sorted.getParentResult().getId())) {
                    assertTrue(phase <= 2);
                    phase = 2;
                }
            }
            assertNull(items.get(0).getParentResult());
            assertEquals("100", items.get(items.size() - 1).getParentResult().getId());
        }
    }

    private ClinicalPatientData item(String accession, int sectionSortOrder, String sampleType, String sampleId,
            String parentResultId, int testSortOrder) {
        ClinicalPatientData data = new ClinicalPatientData();
        data.setAccessionNumber(accession);
        data.setSectionSortOrder(sectionSortOrder);
        data.setSampleType(sampleType);
        data.setSampleId(sampleId);
        data.setTestSortOrder(testSortOrder);
        if (parentResultId != null) {
            Result parent = new Result();
            parent.setId(parentResultId);
            data.setParentResult(parent);
        }
        return data;
    }
}
