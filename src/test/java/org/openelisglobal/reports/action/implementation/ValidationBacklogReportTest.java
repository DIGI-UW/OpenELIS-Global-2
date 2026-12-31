package org.openelisglobal.reports.action.implementation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.reports.form.ReportForm;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.testsupport.PdfText;

public class ValidationBacklogReportTest extends BaseWebContextSensitiveTest {

    private String pageNumbers;

    @Before
    public void setUp() throws Exception {
        pageNumbers = ConfigurationProperties.getInstance().getPropertyValue(Property.USE_PAGE_NUMBERS_ON_REPORTS);
        executeDataSetWithStateManagement("testdata/validation-backlog-report.xml");
        SpringContext.getBean(TestSectionService.class).refreshNames();
    }

    @After
    public void tearDown() {
        ConfigurationProperties.getInstance().setPropertyValue(Property.USE_PAGE_NUMBERS_ON_REPORTS, pageNumbers);
        SpringContext.getBean(TestSectionService.class).refreshNames();
    }

    @Test
    public void countsTheTestsAwaitingValidationInEachActiveSection() throws Exception {
        String text = PdfText.of(render());

        assertTrue(text, text.contains("Delayed Validation"));
        assertTrue(text, text.contains("Test Section Total"));
        assertTrue("only technically accepted tests count: " + text, text.contains("Hematology 2"));
        assertTrue("a section with nothing waiting still lists 0: " + text, text.contains("Biochemistry 0"));
    }

    @Test
    public void numbersItsPagesOnlyWhenTheReportSettingsAskForIt() throws Exception {
        for (boolean numbered : new boolean[] { false, true }) {
            ConfigurationProperties.getInstance().setPropertyValue(Property.USE_PAGE_NUMBERS_ON_REPORTS,
                    String.valueOf(numbered));

            String text = PdfText.of(render());

            assertTrue(text, text.contains("Delayed Validation"));
            assertEquals("page numbers " + numbered + ": " + text, numbered, text.contains("Page 1"));
        }
    }

    private byte[] render() throws Exception {
        ValidationBacklogReport report = new ValidationBacklogReport();
        report.initializeReport(new ReportForm());
        report.setReportPath(getClass().getClassLoader().getResource("reports/").getPath());
        return report.runReport();
    }
}
