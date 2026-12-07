package org.openelisglobal.reports.action.implementation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.regex.Pattern;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.reports.form.ReportForm;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.testsupport.PdfText;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * OGC-1698: the Activity Report prints each component of a multi-component test
 * on its own row with its own result, and a single result with its
 * quantification as before.
 */
public class ActivityReportComponentsTest extends BaseWebContextSensitiveTest {

    @Autowired
    private ResultService resultService;

    @Test
    public void eachDictionaryComponentDisplaysItsOwnValue() throws Exception {
        executeDataSetWithStateManagement("testdata/activity-report-components.xml");

        assertEquals("Positive", resultService.getResultValueForDisplay(resultService.get("9802"), "\n", true, true));
        assertEquals("Negative", resultService.getResultValueForDisplay(resultService.get("9801"), "\n", true, true));
        assertEquals("Positive", resultService.formatResultForDisplay(resultService.get("9802"), "\n", true, true));
        assertEquals("Negative", resultService.formatResultForDisplay(resultService.get("9801"), "\n", true, true));
    }

    @Test
    public void aDictionaryResultKeepsItsQuantification() throws Exception {
        executeDataSetWithStateManagement("testdata/activity-report-components.xml");

        assertEquals("Positive\n++",
                resultService.getResultValueForDisplay(resultService.get("9803"), "\n", true, true));
        assertEquals("Positive,++", resultService.formatResultForDisplay(resultService.get("9803"), ",", true, false));
    }

    @Test
    public void eachMultiSelectComponentDisplaysItsOwnSelections() throws Exception {
        executeDataSetWithStateManagement("testdata/component-selections.xml");

        assertEquals("VMS Red, VMS Blue",
                resultService.getResultValueForDisplay(resultService.get("100"), ", ", true, false));
        assertEquals("VMS Large", resultService.getResultValueForDisplay(resultService.get("101"), ", ", true, false));
        assertEquals("VMS Red, VMS Blue",
                resultService.formatResultForDisplay(resultService.get("100"), ", ", true, false));
        assertEquals("VMS Large", resultService.formatResultForDisplay(resultService.get("101"), ", ", true, false));
    }

    @Test
    public void aSelectionStoredWithoutAComponentDisplaysWithThePrimaryComponent() throws Exception {
        executeDataSetWithStateManagement("testdata/component-selections.xml");
        jdbcTemplate.update("UPDATE clinlims.test_result SET component_id = NULL WHERE id = 3");

        assertEquals("VMS Red, VMS Blue",
                resultService.getResultValueForDisplay(resultService.get("100"), ", ", true, false));
        assertEquals("VMS Red, VMS Blue",
                resultService.formatResultForDisplay(resultService.get("102"), ", ", true, false));
        assertEquals("VMS Large", resultService.formatResultForDisplay(resultService.get("101"), ", ", true, false));
    }

    @Test
    public void theReportByUnitPrintsOneRowPerComponent() throws Exception {
        executeDataSetWithStateManagement("testdata/activity-report-components.xml");

        String text = PdfText.of(byUnit().runReport());

        assertTrue(text, Pattern.compile("Dengue Duo - NS1 Ag [^\n]*Positive").matcher(text).find());
        assertTrue(text, Pattern.compile("Dengue Duo - IgM IgG [^\n]*Negative").matcher(text).find());
        assertTrue("NS1 Ag prints before IgM IgG: " + text,
                text.indexOf("Dengue Duo - NS1 Ag") < text.indexOf("Dengue Duo - IgM IgG"));
        assertEquals("one row per component: " + text, 2, occurrences(text, "Dengue Duo"));
        assertTrue("a single result prints as before, with its quantification: " + text,
                Pattern.compile("Malaria RDT [^\n]*Positive[^\n]*\n\\+\\+").matcher(text).find());
        assertFalse("a single-component test is not named after a component: " + text, text.contains("Malaria RDT -"));
    }

    @Test
    public void theReportByTestNamesEachComponentBeforeItsValue() throws Exception {
        executeDataSetWithStateManagement("testdata/activity-report-components.xml");
        ActivityReportByTest report = new ActivityReportByTest();
        report.initializeReport(
                form(new ReportSpecificationList(List.of(new IdValuePair("9801", "Dengue Duo")), "Test")));
        report.setReportPath(getClass().getClassLoader().getResource("reports/").getPath());

        String text = PdfText.of(report.runReport());

        assertTrue(text, text.contains("NS1 Ag: Positive"));
        assertTrue(text, text.contains("IgM IgG: Negative"));
    }

    private ActivityReportByTestSection byUnit() {
        ActivityReportByTestSection report = new ActivityReportByTestSection();
        report.initializeReport(
                form(new ReportSpecificationList(List.of(new IdValuePair("9801", "Serology")), "Unit")));
        report.setReportPath(getClass().getClassLoader().getResource("reports/").getPath());
        return report;
    }

    private static ReportForm form(ReportSpecificationList selection) {
        selection.setSelection(selection.getList().get(0).getId());
        ReportForm form = new ReportForm();
        form.setLowerDateRange("23/11/2026");
        form.setUpperDateRange("23/11/2026");
        form.setSelectList(selection);
        return form;
    }

    private static int occurrences(String text, String word) {
        int count = 0;
        for (int at = text.indexOf(word); at >= 0; at = text.indexOf(word, at + word.length())) {
            count++;
        }
        return count;
    }
}
