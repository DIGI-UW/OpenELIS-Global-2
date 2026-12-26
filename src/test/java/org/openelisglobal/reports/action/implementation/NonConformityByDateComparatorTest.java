package org.openelisglobal.reports.action.implementation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import org.junit.Test;
import org.openelisglobal.reports.action.implementation.reportBeans.NonConformityReportData;

public class NonConformityByDateComparatorTest {

    private final Comparator<NonConformityReportData> comparator = new NonConformityByDate.ReportItemsComparator();

    @Test
    public void compare_isReflexiveAntisymmetricAndTransitiveWhenSiteSubjectNumberDiffersFromSubjectNumber() {
        List<NonConformityReportData> items = List.of(item("ACC-1", "SUB-1", "SITE-A", "Blood"),
                item("ACC-1", "SUB-1", "SITE-B", "Serum"), item("ACC-1", "SUB-1", null, "Plasma"),
                item("ACC-1", null, "SITE-A", "Blood"), item("ACC-2", "SUB-2", "SITE-A", "Blood"),
                item(null, "SUB-1", "SITE-A", "Blood"));

        for (NonConformityReportData a : items) {
            assertEquals("Comparator must be reflexive", 0, comparator.compare(a, a));
            for (NonConformityReportData b : items) {
                int ab = Integer.signum(comparator.compare(a, b));
                int ba = Integer.signum(comparator.compare(b, a));
                assertEquals("Comparator must be antisymmetric", -ab, ba);
                for (NonConformityReportData c : items) {
                    int bc = Integer.signum(comparator.compare(b, c));
                    int ac = Integer.signum(comparator.compare(a, c));
                    if (ab < 0 && bc < 0) {
                        assertTrue("Comparator must be transitive", ac < 0);
                    }
                    if (ab == 0 && bc == 0) {
                        assertEquals("Comparator equivalence must be transitive", 0, ac);
                    }
                }
            }
        }
    }

    @Test
    public void sort_handlesMultipleQaEventsOnSameSampleWithoutTimSortContractViolation() {
        List<NonConformityReportData> items = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            String sampleType = (i % 2 == 0) ? "Serum" : "Blood";
            String siteSubject = (i % 3 == 0) ? "SITE-01" : "SITE-02";
            items.add(item("ACC-100", "SUB-999", siteSubject, sampleType));
        }

        Collections.sort(items, comparator);

        assertEquals("SITE-01", items.get(0).getSiteSubjectNumber());
        assertEquals("Blood", items.get(0).getSampleType());
        assertEquals("SITE-02", items.get(items.size() - 1).getSiteSubjectNumber());
        assertEquals("Serum", items.get(items.size() - 1).getSampleType());
    }

    private NonConformityReportData item(String accessionNumber, String subjectNumber, String siteSubjectNumber,
            String sampleType) {
        NonConformityReportData data = new NonConformityReportData();
        data.setAccessionNumber(accessionNumber);
        data.setSubjectNumber(subjectNumber);
        data.setSiteSubjectNumber(siteSubjectNumber);
        data.setSampleType(sampleType);
        return data;
    }
}
