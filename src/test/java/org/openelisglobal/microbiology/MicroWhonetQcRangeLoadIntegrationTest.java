package org.openelisglobal.microbiology;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.configuration.service.CsvLoadSummary;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.openelisglobal.microbiology.dao.MicroAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroBreakpointRuleDAO;
import org.openelisglobal.microbiology.dao.MicroBreakpointStandardDAO;
import org.openelisglobal.microbiology.dao.MicroQcRangeDAO;
import org.openelisglobal.microbiology.service.MicroQcRangeConfigurationHandler;
import org.openelisglobal.microbiology.service.MicroQcRangeService;
import org.openelisglobal.microbiology.service.MicroWhonetAntibioticConfigurationHandler;
import org.openelisglobal.microbiology.service.MicroWhonetBreakpointConfigurationHandler;
import org.openelisglobal.microbiology.service.MicroWhonetOrganismConfigurationHandler;
import org.openelisglobal.microbiology.service.MicroWhonetQcRangeConfigurationHandler;
import org.openelisglobal.microbiology.valueholder.MicroAstMethod;
import org.openelisglobal.microbiology.valueholder.MicroBreakpointRule;
import org.openelisglobal.microbiology.valueholder.MicroQcRange;
import org.springframework.beans.factory.annotation.Autowired;

/** Loads rows cut unchanged from WHONET's QC_Ranges.txt, release v26.3.26. */
public class MicroWhonetQcRangeLoadIntegrationTest extends BaseWebContextSensitiveTest {
    private static final String FILE = "testdata/microbiology/whonet-qc-ranges.txt";

    @Autowired
    private MicroWhonetOrganismConfigurationHandler organismTable;
    @Autowired
    private MicroWhonetAntibioticConfigurationHandler antibioticTable;
    @Autowired
    private MicroWhonetBreakpointConfigurationHandler breakpointTable;
    @Autowired
    private MicroWhonetQcRangeConfigurationHandler qcTable;
    @Autowired
    private MicroQcRangeConfigurationHandler handMadeRanges;
    @Autowired
    private MicroQcRangeService qcRanges;
    @Autowired
    private MicroQcRangeDAO rangeTable;
    @Autowired
    private MicroAntibioticDAO antibiotics;
    @Autowired
    private MicroBreakpointStandardDAO standards;
    @Autowired
    private MicroBreakpointRuleDAO rules;

    @Before
    public void whonetEditions() throws Exception {
        executeDataSetWithStateManagement("testdata/microbiology/whonet-breakpoint-match.xml");
        load(organismTable, "testdata/microbiology/whonet-organisms.txt", "Organisms.txt");
        load(antibioticTable, "testdata/microbiology/whonet-antibiotics.txt", "Antibiotics.txt");
        load(breakpointTable, "testdata/microbiology/whonet-breakpoints-editions.txt",
                "pkg--amr-reference-clsi--2026.4--Breakpoints.txt");
    }

    @After
    public void noEditions() throws Exception {
        cleanRowsInCurrentConnection(new String[] { "micro_qc_range", "micro_breakpoint_standard" });
    }

    private static void load(DomainConfigurationHandler handler, String resource, String fileName) throws Exception {
        try (InputStream file = MicroWhonetQcRangeLoadIntegrationTest.class.getClassLoader()
                .getResourceAsStream(resource)) {
            handler.processConfiguration(file, fileName);
        }
    }

    private void loadQc(String text) throws Exception {
        qcTable.processConfiguration(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)),
                "pkg--amr-reference-clsi--2026.4--QC_Ranges.txt");
    }

    private String fileText() throws Exception {
        try (InputStream file = getClass().getClassLoader().getResourceAsStream(FILE)) {
            return new String(file.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private String edition(String authority, String version) {
        return standards.findByAuthorityAndVersion(authority, version).orElseThrow().getId();
    }

    private String antibiotic(String whonetCode) {
        return antibiotics.findByWhonetCodeIgnoreCase(whonetCode).orElseThrow().getId();
    }

    private MicroQcRange range(String authority, String code, MicroAstMethod method, String diskContent) {
        return qcRanges.find("atcc25922", antibiotic(code), method, diskContent, edition(authority, "2026-2026.4"))
                .orElseThrow();
    }

    private static void assertRange(String low, String high, MicroQcRange range) {
        assertEquals(0, new BigDecimal(low).compareTo(range.getLow()));
        assertEquals(0, new BigDecimal(high).compareTo(range.getHigh()));
    }

    @Test
    public void eachRowForALoadedEditionBecomesARangeOfThatEdition() throws Exception {
        loadQc(fileText());

        String amikacinDisk = rules.getByStandardId(edition("CLSI", "2026-2026.4")).stream()
                .filter(rule -> antibiotic("AMK").equals(rule.getAntibioticId()) && "ZONE".equals(rule.getMethod()))
                .map(MicroBreakpointRule::getDiskContent).findFirst().orElseThrow();
        assertRange("19", "26", range("CLSI", "AMK", MicroAstMethod.ZONE, amikacinDisk));
        assertRange("2", "8", range("CLSI", "AMC", MicroAstMethod.MIC, null));
        assertRange("0.5", "4", range("EUCAST", "AMK", MicroAstMethod.MIC, null));
        assertEquals(3, rangeTable.getAll().size());
        assertEquals(3, qcTable.getLastSummary().getCreated());
    }

    @Test
    public void rowsThatCannotBePlacedAreLeftOut() throws Exception {
        loadQc(fileText() + "CLSI\t2026\tatcc25922\tTable 5A-1\teco\tUnheld agent\tZQX_NM\tZQX\tMIC\tMH\t1\t4\t\t\t\r\n"
                + "CLSI\t2026\tatcc25922\tTable 4A-1\teco\tKanamycin\tKAN_ND30\tKAN\tDisk\tMH\t17\t25\t\t\t\r\n");

        List<MicroQcRange> loaded = rangeTable.getAll();
        assertEquals(3, loaded.size());
        assertEquals("Cannot place atcc25922 KAN_ND30 CLSI 2026", reason(10));
        assertFalse("CLSI 2013 is not a loaded edition",
                loaded.stream().anyMatch(range -> "atcc25285".equals(range.getQcStrain())));
        assertFalse("two media give atcc27294 two amikacin ranges",
                loaded.stream().anyMatch(range -> "atcc27294".equals(range.getQcStrain())));
        assertEquals(6, qcTable.getLastSummary().getSkipped());
    }

    @Test
    public void aRowWithNoStrainIsLeftOutAndTheRestLoad() throws Exception {
        loadQc(fileText() + "CLSI\t2026\t\tTable 5A-2\teco\tAmikacin\tAMK_NM\tAMK\tMIC\tCLSI\t1\t4\t\t\t\r\n");

        assertEquals(3, rangeTable.getAll().size());
        assertEquals("No strain for AMK_NM CLSI 2026", reason(9));
    }

    private String reason(int lineNumber) {
        return qcTable.getLastSummary().getRows().stream().filter(row -> row.lineNumber() == lineNumber)
                .map(CsvLoadSummary.RowOutcome::reason).findFirst().orElse(null);
    }

    @Test
    public void loadingTheFileAgainChangesNothing() throws Exception {
        loadQc(fileText());
        loadQc(fileText());

        assertEquals(3, rangeTable.getAll().size());
        assertEquals(0, qcTable.getLastSummary().getCreated());
        assertEquals(0, qcTable.getLastSummary().getUpdated());
    }

    @Test
    public void aHandMadeRangeForTheSameKeyWinsOverEveryLaterWhonetLoad() throws Exception {
        loadQc(fileText());
        String handMade = "qc_strain,agent,method,guideline,version,low,high\n"
                + "atcc25922,AMC,MIC,CLSI,2026-2026.4,1,4\n";
        handMadeRanges.processConfiguration(new ByteArrayInputStream(handMade.getBytes(StandardCharsets.UTF_8)),
                "local-qc.csv");
        assertRange("1", "4", range("CLSI", "AMC", MicroAstMethod.MIC, null));

        loadQc(fileText().replace("\t2\t8\t", "\t2\t16\t"));

        assertRange("1", "4", range("CLSI", "AMC", MicroAstMethod.MIC, null));
    }

    @Test
    public void aControlLotNamedAfterALoadedStrainFindsItsRangesWhateverItsCase() throws Exception {
        loadQc(fileText());

        assertTrue(qcRanges
                .find("ATCC25922", antibiotic("AMK"), MicroAstMethod.ZONE, "30 mcg", edition("CLSI", "2026-2026.4"))
                .isPresent());
    }

    private String agentEdition(String authority) {
        return edition(authority, "2026-2026.5");
    }

    private void loadAgents() throws Exception {
        load(antibioticTable, "testdata/microbiology/whonet-qc-agent-antibiotics.txt", "Antibiotics.txt");
        load(breakpointTable, "testdata/microbiology/whonet-qc-agent-breakpoints.txt",
                "pkg--amr-reference-clsi--2026.5--Breakpoints.txt");
        load(qcTable, "testdata/microbiology/whonet-qc-agent-ranges.txt",
                "pkg--amr-reference-clsi--2026.5--QC_Ranges.txt");
    }

    @Test
    public void aRowWhoseTestBelongsToAnotherHeldAntibioticIsLeftOut() throws Exception {
        loadAgents();

        assertFalse("AMP_ED2 coded AMC",
                qcRanges.find("atcc13124", antibiotic("AMC"), MicroAstMethod.ZONE, "2 mcg", agentEdition("EUCAST"))
                        .isPresent());
        assertTrue("CZT_ND30 coded CTZ",
                rangeTable.getAll().stream().noneMatch(range -> range.getAntibioticId().equals(antibiotic("CTZ"))));
        assertRange("0.06", "0.25", qcRanges
                .find("atcc25922", antibiotic("ZID"), MicroAstMethod.MIC, null, agentEdition("CLSI")).orElseThrow());
    }

    @Test
    public void aRetiredCodeLoadsUnderTheAntibioticThatReplacedIt() throws Exception {
        load(antibioticTable, "testdata/microbiology/whonet-qc-retired-antibiotics.txt", "Antibiotics.txt");
        load(qcTable, "testdata/microbiology/whonet-qc-retired-ranges.txt",
                "pkg--amr-reference-clsi--2026.4--QC_Ranges.txt");

        assertRange("0.004", "0.016", range("CLSI", "ETP", MicroAstMethod.MIC, null));
        assertRange("0.03", "0.125", range("CLSI", "AZA", MicroAstMethod.MIC, null));
        assertRange("1", "4", range("CLSI", "CPR", MicroAstMethod.MIC, null));
        assertTrue("PRO is Cefprozil, not Propicillin",
                rangeTable.getAll().stream().noneMatch(range -> range.getAntibioticId().equals(antibiotic("PRP"))));
        assertEquals("No antibiotic TVC", reason(4));
    }

    @Test
    public void aTestWithTwoStrengthsTakesTheOneItsNumberNames() throws Exception {
        loadAgents();

        assertRange("28", "34",
                qcRanges.find("atcc13124", antibiotic("AMC"), MicroAstMethod.ZONE, "2/1 mcg", agentEdition("EUCAST"))
                        .orElseThrow());
        assertTrue("CZA_ND30 is written 30 and 30/20",
                rangeTable.getAll().stream().noneMatch(range -> range.getAntibioticId().equals(antibiotic("CZA"))));
    }
}
