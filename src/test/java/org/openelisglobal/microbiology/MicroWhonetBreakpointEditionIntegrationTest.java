package org.openelisglobal.microbiology;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.microbiology.dao.MicroAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroBreakpointRuleDAO;
import org.openelisglobal.microbiology.dao.MicroBreakpointStandardDAO;
import org.openelisglobal.microbiology.dao.MicroOrganismDAO;
import org.openelisglobal.microbiology.form.MicroBreakpointRuleAdminForm;
import org.openelisglobal.microbiology.form.MicroReferenceAdminQueryForm;
import org.openelisglobal.microbiology.service.MicroAstInterpretationService;
import org.openelisglobal.microbiology.service.MicroBreakpointAdminService;
import org.openelisglobal.microbiology.service.MicroBreakpointService;
import org.openelisglobal.microbiology.service.MicroBreakpointServiceImpl;
import org.openelisglobal.microbiology.service.MicroWhonetAntibioticConfigurationHandler;
import org.openelisglobal.microbiology.service.MicroWhonetBreakpointConfigurationHandler;
import org.openelisglobal.microbiology.service.MicroWhonetOrganismConfigurationHandler;
import org.openelisglobal.microbiology.valueholder.MicroAstInterpretation;
import org.openelisglobal.microbiology.valueholder.MicroAstMethod;
import org.openelisglobal.microbiology.valueholder.MicroBreakpointRule;
import org.openelisglobal.microbiology.valueholder.MicroBreakpointStandard;
import org.openelisglobal.siteinformation.service.SiteInformationService;
import org.openelisglobal.siteinformation.valueholder.SiteInformation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs on rows cut unchanged from WHONET's Breakpoints.txt, release v26.3.26.
 */
public class MicroWhonetBreakpointEditionIntegrationTest extends BaseWebContextSensitiveTest {
    private static final String FILE = "testdata/microbiology/whonet-breakpoints-editions.txt";
    private static final String PACKAGE_FILE = "pkg--amr-reference-clsi--2026.4--Breakpoints.txt";

    @Autowired
    private MicroWhonetOrganismConfigurationHandler organismTable;
    @Autowired
    private MicroWhonetAntibioticConfigurationHandler antibioticTable;
    @Autowired
    private MicroWhonetBreakpointConfigurationHandler breakpointTable;
    @Autowired
    private MicroOrganismDAO organisms;
    @Autowired
    private MicroAntibioticDAO antibiotics;
    @Autowired
    private MicroBreakpointStandardDAO standards;
    @Autowired
    private MicroBreakpointRuleDAO rules;
    @Autowired
    private MicroBreakpointService breakpoints;
    @Autowired
    private MicroAstInterpretationService interpreter;
    @Autowired
    private MicroBreakpointAdminService breakpointAdmin;
    @Autowired
    private org.openelisglobal.microbiology.service.MicroAstResponseService responses;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private SiteInformationService settings;

    @Before
    public void whonetOrganismsAndAntibiotics() throws Exception {
        executeDataSetWithStateManagement("testdata/microbiology/whonet-breakpoint-match.xml");
        load(organismTable, "testdata/microbiology/whonet-organisms.txt", "Organisms.txt");
        load(antibioticTable, "testdata/microbiology/whonet-antibiotics.txt", "Antibiotics.txt");
    }

    @After
    public void noDefaultAndNoActiveEdition() throws Exception {
        defaultEdition("", "");
        cleanRowsInCurrentConnection(new String[] { "micro_breakpoint_standard" });
    }

    private void defaultEdition(String authority, String version) {
        setting(MicroBreakpointServiceImpl.DEFAULT_AUTHORITY, authority);
        setting(MicroBreakpointServiceImpl.DEFAULT_VERSION, version);
    }

    private void setting(String name, String value) {
        SiteInformation setting = settings.getSiteInformationByName(name);
        boolean isNew = setting == null;
        if (isNew) {
            setting = new SiteInformation();
            setting.setName(name);
            setting.setValueType("text");
        }
        setting.setValue(value);
        setting.setSysUserId("1");
        settings.persistData(setting, isNew);
    }

    private static void load(org.openelisglobal.configuration.service.DomainConfigurationHandler handler,
            String resource, String fileName) throws Exception {
        try (InputStream file = MicroWhonetBreakpointEditionIntegrationTest.class.getClassLoader()
                .getResourceAsStream(resource)) {
            handler.processConfiguration(file, fileName);
        }
    }

    private String fileText() throws Exception {
        try (InputStream file = getClass().getClassLoader().getResourceAsStream(FILE)) {
            return new String(file.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void load(String text, String fileName) throws Exception {
        breakpointTable.processConfiguration(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), fileName);
    }

    private MicroBreakpointStandard edition(String authority, String version) {
        return standards.findByAuthorityAndVersion(authority, version).orElseThrow();
    }

    private List<MicroBreakpointRule> rulesOf(String authority, String version) {
        return rules.getByStandardId(edition(authority, version).getId());
    }

    private MicroBreakpointRule rule(String authority, String version, String antibiotic, String type, String site) {
        String antibioticId = antibiotics.findByWhonetCodeIgnoreCase(antibiotic).orElseThrow().getId();
        return rulesOf(authority, version).stream()
                .filter(rule -> antibioticId.equals(rule.getAntibioticId()) && type.equals(rule.getBreakpointType())
                        && "EBC".equals(rule.getOrganismCode())
                        && java.util.Objects.equals(site, rule.getSiteOfInfection()))
                .findFirst().orElseThrow();
    }

    @Test
    public void theThreeLatestYearsOfClsiAndEucastBecomeInactiveEditions() throws Exception {
        load(fileText(), PACKAGE_FILE);

        assertEquals(6, standards.getAll().size());
        for (String authority : List.of("CLSI", "EUCAST")) {
            for (String year : List.of("2024", "2025", "2026")) {
                MicroBreakpointStandard edition = edition(authority, year + "-2026.4");
                assertEquals("N", edition.getIsActive());
                assertEquals("LOADED", edition.getLifecycleStatus());
                assertNotNull(edition.getConfigurationHash());
            }
            assertFalse(standards.findByAuthorityAndVersion(authority, "2023-2026.4").isPresent());
        }
    }

    @Test
    public void theDefaultEditionIsActivatedWhenNoEditionIsActive() throws Exception {
        defaultEdition("CLSI", "2026-2026.4");

        load(fileText(), PACKAGE_FILE);

        for (String authority : List.of("CLSI", "EUCAST")) {
            for (String year : List.of("2024", "2025", "2026")) {
                MicroBreakpointStandard edition = edition(authority, year + "-2026.4");
                boolean isDefault = "CLSI".equals(authority) && "2026".equals(year);
                assertEquals(isDefault ? "Y" : "N", edition.getIsActive());
                assertEquals(isDefault ? "ACTIVE" : "LOADED", edition.getLifecycleStatus());
            }
        }
    }

    @Test
    public void aLaterLoadActivatesADefaultSetAfterTheEditionsWereLoaded() throws Exception {
        load(fileText(), PACKAGE_FILE);
        defaultEdition("CLSI", "2026-2026.4");

        load(fileText(), PACKAGE_FILE);

        assertEquals("ACTIVE", edition("CLSI", "2026-2026.4").getLifecycleStatus());
    }

    @Test
    public void theDefaultEditionIsNotActivatedWhileAnotherEditionIsActive() throws Exception {
        load(fileText(), PACKAGE_FILE);
        String eucast = edition("EUCAST", "2025-2026.4").getId();
        breakpointAdmin.activate(eucast, Date.valueOf("2026-01-01"), "1");
        defaultEdition("CLSI", "2026-2026.4");

        load(fileText(), PACKAGE_FILE);

        assertEquals(List.of(eucast),
                standards.getActiveStandards().stream().map(MicroBreakpointStandard::getId).toList());
    }

    @Test
    public void withoutADefaultEditionNoEditionIsActivated() throws Exception {
        load(fileText(), PACKAGE_FILE);

        assertTrue(standards.getActiveStandards().isEmpty());
    }

    @Test
    public void aRuleKeepsWhonetsOrganismLevelSiteAndValues() throws Exception {
        load(fileText(), PACKAGE_FILE);

        MicroBreakpointRule disk = rule("CLSI", "2026-2026.4", "AMK", "ZONE", null);
        assertEquals("FAMILY_CODE", disk.getOrganismCodeType());
        assertEquals("30 mcg", disk.getDiskContent());
        assertEquals(0, new BigDecimal("20").compareTo(disk.getSusceptibleValue()));
        assertEquals(0, new BigDecimal("17").compareTo(disk.getIntermediateLowerValue()));
        assertEquals(0, new BigDecimal("19").compareTo(disk.getIntermediateUpperValue()));
        assertEquals(0, new BigDecimal("16").compareTo(disk.getResistantValue()));
        assertTrue(disk.isResistantInclusive());
        assertNull(disk.getOrganismId());

        MicroBreakpointRule urinary = rule("EUCAST", "2026-2026.4", "AMC", "ZONE",
                "Oral, Infections originating from the urinary tract");
        assertEquals("20/10 mcg", urinary.getDiskContent());
        assertEquals(0, new BigDecimal("49").compareTo(urinary.getIntermediateUpperValue()));
    }

    @Test
    public void theRulesListShowsWhonetsOrganismLevelSiteAndDisk() throws Exception {
        load(fileText(), PACKAGE_FILE);

        MicroBreakpointRuleAdminForm disk = adminRules("CLSI", "2026-2026.4").stream()
                .filter(form -> "AMK".equals(form.antibioticCode) && "ZONE".equals(form.method)
                        && "EBC".equals(form.organismCode))
                .findFirst().orElseThrow();
        assertEquals("FAMILY_CODE", disk.organismCodeType);
        assertEquals("30 mcg", disk.diskContent);
        assertTrue(adminRules("EUCAST", "2026-2026.4").stream()
                .anyMatch(form -> "Oral, Infections originating from the urinary tract".equals(form.siteOfInfection)));

        MicroBreakpointRule species = rule("CLSI", "2026-2026.4", "AMK", "MIC", null);
        species.setOrganismCodeType("WHONET_ORG_CODE");
        species.setOrganismCode("kpn");
        rules.update(species);
        assertEquals("Klebsiella pneumoniae ss. pneumoniae", adminRules("CLSI", "2026-2026.4").stream()
                .filter(form -> species.getId().equals(form.id)).findFirst().orElseThrow().organismName);
    }

    @Test
    public void theRulesListFindsWhonetRulesByCodeSiteDiskAndOrganism() throws Exception {
        load(fileText(), PACKAGE_FILE);
        String clsi = edition("CLSI", "2026-2026.4").getId();
        String eucast = edition("EUCAST", "2026-2026.4").getId();
        String klebsiella = organisms.findByWhonetCodeIgnoreCase("kpn").orElseThrow().getId();

        assertEquals(4, rules.search(clsi, "ebc", null, null, null, null, 0, 50).size());
        assertEquals(4, rules.search(clsi, "sal", null, null, null, null, 0, 50).size());
        assertEquals(6, rules.search(eucast, "urinary", null, null, null, null, 0, 50).size());
        assertEquals(2, rules.search(clsi, "20/10 mcg", null, null, null, null, 0, 50).size());
        // Klebsiella is in the EBC family and not in the Salmonella genus.
        List<MicroBreakpointRule> covering = rules.search(clsi, null, klebsiella, null, null, null, 0, 50);
        assertEquals(4, covering.size());
        assertTrue(covering.stream().allMatch(rule -> "EBC".equals(rule.getOrganismCode())));
        assertEquals(4, rules.countSearch(clsi, null, klebsiella, null, null, null));
    }

    @Test
    public void pagingTheRulesListShowsEveryRuleOnce() throws Exception {
        load(fileText(), PACKAGE_FILE);
        String eucast = edition("EUCAST", "2026-2026.4").getId();

        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int offset = 0; offset < 12; offset += 5) {
            rules.search(eucast, null, null, null, null, null, offset, 5).forEach(rule -> seen.add(rule.getId()));
        }
        assertEquals(12, seen.size());
    }

    private List<MicroBreakpointRuleAdminForm> adminRules(String authority, String version) {
        return breakpointAdmin.getRules(edition(authority, version).getId(), new MicroReferenceAdminQueryForm()).rows;
    }

    @Test
    public void onlyHumanClinicalBreakpointsBecomeRules() throws Exception {
        load(fileText(), PACKAGE_FILE);

        // The file's CLSI 2026 rows also hold one animal and one ECOFF row.
        assertEquals(8, rulesOf("CLSI", "2026-2026.4").size());
    }

    @Test
    public void aRuleWithoutValuesIsKeptSoItStillBlocksABroaderOne() throws Exception {
        load(fileText(), PACKAGE_FILE);

        MicroBreakpointRule salmonella = rulesOf("CLSI", "2026-2026.4").stream()
                .filter(rule -> "SAL".equals(rule.getOrganismCode()) && "MIC".equals(rule.getBreakpointType()))
                .findFirst().orElseThrow();
        assertEquals("GENUS_CODE", salmonella.getOrganismCodeType());
        assertNull(salmonella.getSusceptibleValue());
        assertNull(salmonella.getResistantValue());
    }

    @Test
    public void aRuleForAnAntibioticOpenElisDoesNotHaveIsLeftOut() throws Exception {
        load(fileText(), PACKAGE_FILE);

        // 13 human EUCAST 2026 rows, one of them for FIX, which Antibiotics.txt lacks.
        assertEquals(12, rulesOf("EUCAST", "2026-2026.4").size());
    }

    @Test
    public void aReadingInTheDoseDependentRangeIsSusceptibleDoseDependent() throws Exception {
        organismTable.processConfiguration(stream("WHONET_ORG_CODE\tORGANISM\tTAXONOMIC_STATUS\tFAMILY_CODE\n"
                + "eco\tEscherichia coli\tC\tEBC\nefm\tEnterococcus faecium\tC\t\ncgl\tCandida glabrata\tC\t\n"),
                "Organisms.txt");
        antibioticTable
                .processConfiguration(
                        stream("WHONET_ABX_CODE\tANTIBIOTIC\nFEP\tCefepime\n"
                                + "TZP\tPiperacillin/Tazobactam\nDAP\tDaptomycin\nFLU\tFluconazole\n"),
                        "Antibiotics.txt");
        load(fileText() + String.join("\n",
                "CLSI\t2026\tMIC\t\tEBC\tFAMILY_CODE\tHuman\tHuman\t\tTable 2A-1\t\tFEP\tFEP_NM\t16\t\t4-8\t2\t\t\t\t\t",
                "CLSI\t2026\tDISK\t30µg\tEBC\tFAMILY_CODE\tHuman\tHuman\t\tTable 2A-1\t\tFEP\tFEP_ND30\t18\t\t19-24\t25\t\t\t\t\t",
                "CLSI\t2026\tMIC\t\tEBC\tFAMILY_CODE\tHuman\tHuman\t\tTable 2A-1\t\tTZP\tTZP_NM\t32\t\t16\t8\t\t\t\t\t",
                "CLSI\t2026\tMIC\t\tefm\tWHONET_ORG_CODE\tHuman\tHuman\t\tTable 2D\t5\tDAP\tDAP_NM\t8\t\t<=4\t0.0001\t\t\t\t\t",
                "CLSI\t2026\tMIC\t\tcgl\tWHONET_ORG_CODE\tHuman\tHuman\t\tM27 Table 1\t\tFLU\tFLU_NM\t64\t\t<=32\t0.0001\t\t\t\t\t",
                "CLSI\t2026\tDISK\t25µg\tcgl\tWHONET_ORG_CODE\tHuman\tHuman\t\tTable 1\t\tFLU\tFLU_ND25\t14\t\t15-79\t80\t\t\t\t\t")
                + "\n", PACKAGE_FILE);

        assertReadings("eco", "FEP", MicroAstMethod.MIC, null, "2", "4", "8", "16");
        assertReadings("eco", "FEP", MicroAstMethod.ZONE, "30 mcg", "25", "24", "19", "18");
        assertReadings("eco", "TZP", MicroAstMethod.MIC, null, "8", "12", "16", "32");
        assertReadings("efm", "DAP", MicroAstMethod.MIC, null, null, "0.5", "4", "8");
        assertReadings("cgl", "FLU", MicroAstMethod.MIC, null, null, "1", "32", "64");
        assertReadings("cgl", "FLU", MicroAstMethod.ZONE, "25 mcg", "80", "79", "15", "14");
    }

    private void assertReadings(String organism, String antibiotic, MicroAstMethod method, String disk,
            String susceptible, String firstDoseDependent, String lastDoseDependent, String resistant) {
        MicroBreakpointRule rule = breakpoints.findWhonetBreakpointRule(edition("CLSI", "2026-2026.4").getId(),
                organisms.findByWhonetCodeIgnoreCase(organism).orElseThrow().getId(),
                antibiotics.findByWhonetCodeIgnoreCase(antibiotic).orElseThrow().getId(), method.name(), disk, null,
                null);
        String label = antibiotic + " " + method + " ";
        if (susceptible != null) {
            assertEquals(label + susceptible, MicroAstInterpretation.SUSCEPTIBLE,
                    interpreter.interpret(rule, method, value(susceptible), "CLSI"));
        }
        for (String reading : List.of(firstDoseDependent, lastDoseDependent)) {
            assertEquals(label + reading, MicroAstInterpretation.SUSCEPTIBLE_DOSE_DEPENDENT,
                    interpreter.interpret(rule, method, value(reading), "CLSI"));
        }
        assertEquals(label + resistant, MicroAstInterpretation.RESISTANT,
                interpreter.interpret(rule, method, value(resistant), "CLSI"));
    }

    private static ByteArrayInputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void aReadingIsInterpretedAgainstTheEdition() throws Exception {
        load(fileText(), PACKAGE_FILE);
        String klebsiella = organisms.findByWhonetCodeIgnoreCase("kpn").orElseThrow().getId();
        String amikacin = antibiotics.findByWhonetCodeIgnoreCase("AMK").orElseThrow().getId();

        MicroBreakpointRule mic = breakpoints.findWhonetBreakpointRule(edition("CLSI", "2026-2026.4").getId(),
                klebsiella, amikacin, "MIC", null, null, null);
        assertEquals(MicroAstInterpretation.SUSCEPTIBLE, interpreter.interpret(mic, MicroAstMethod.MIC, value("4")));
        assertEquals(MicroAstInterpretation.INTERMEDIATE, interpreter.interpret(mic, MicroAstMethod.MIC, value("8")));
        assertEquals(MicroAstInterpretation.RESISTANT, interpreter.interpret(mic, MicroAstMethod.MIC, value("16")));

        MicroBreakpointRule zone = breakpoints.findWhonetBreakpointRule(edition("CLSI", "2026-2026.4").getId(),
                klebsiella, amikacin, "ZONE", "30 mcg", null, null);
        assertEquals(MicroAstInterpretation.SUSCEPTIBLE, interpreter.interpret(zone, MicroAstMethod.ZONE, value("20")));
        assertEquals(MicroAstInterpretation.INTERMEDIATE,
                interpreter.interpret(zone, MicroAstMethod.ZONE, value("17")));
        assertEquals(MicroAstInterpretation.RESISTANT, interpreter.interpret(zone, MicroAstMethod.ZONE, value("16")));

        MicroBreakpointRule eucast = breakpoints.findWhonetBreakpointRule(edition("EUCAST", "2026-2026.4").getId(),
                klebsiella, amikacin, "MIC", null, null, null);
        assertNull(eucast.getSiteOfInfection());
        assertEquals(MicroAstInterpretation.SUSCEPTIBLE,
                interpreter.interpret(eucast, MicroAstMethod.MIC, value("8"), "EUCAST"));
        assertEquals(MicroAstInterpretation.RESISTANT,
                interpreter.interpret(eucast, MicroAstMethod.MIC, value("16"), "EUCAST"));
    }

    @Test
    public void aRuleWithOnlyASusceptibleValueGivesSusceptibleOnThatSideAndNoBreakpointBeyondIt() throws Exception {
        load(susceptibleOnly(), PACKAGE_FILE);
        String clsi = edition("CLSI", "2026-2026.4").getId();
        String klebsiella = organisms.findByWhonetCodeIgnoreCase("kpn").orElseThrow().getId();
        String amikacin = antibiotics.findByWhonetCodeIgnoreCase("AMK").orElseThrow().getId();

        MicroBreakpointRule mic = breakpoints.findWhonetBreakpointRule(clsi, klebsiella, amikacin, "MIC", null, null,
                null);
        assertNull(mic.getResistantValue());
        assertEquals(MicroAstInterpretation.SUSCEPTIBLE,
                interpreter.interpret(mic, MicroAstMethod.MIC, value("3"), "CLSI"));
        assertEquals(MicroAstInterpretation.NO_BREAKPOINT,
                interpreter.interpret(mic, MicroAstMethod.MIC, value("5"), "CLSI"));

        MicroBreakpointRule zone = breakpoints.findWhonetBreakpointRule(clsi, klebsiella, amikacin, "ZONE", "30 mcg",
                null, null);
        assertNull(zone.getResistantValue());
        assertEquals(MicroAstInterpretation.SUSCEPTIBLE, interpreter.interpret(zone, MicroAstMethod.ZONE, value("20")));
        assertEquals(MicroAstInterpretation.NO_BREAKPOINT,
                interpreter.interpret(zone, MicroAstMethod.ZONE, value("19")));
    }

    @Test
    public void aUrineSpecimenTakesTheUrinaryBreakpointAndOthersNeverDo() throws Exception {
        load(fileText(), PACKAGE_FILE);
        String eucast = edition("EUCAST", "2026-2026.4").getId();
        String klebsiella = organisms.findByWhonetCodeIgnoreCase("kpn").orElseThrow().getId();
        String amoxicillinClavulanate = antibiotics.findByWhonetCodeIgnoreCase("AMC").orElseThrow().getId();

        MicroBreakpointRule systemic = breakpoints.findWhonetBreakpointRule(eucast, klebsiella, amoxicillinClavulanate,
                "MIC", null, null, null);
        assertEquals("Intravenous", systemic.getSiteOfInfection());
        assertEquals(0, new BigDecimal("8").compareTo(systemic.getSusceptibleValue()));

        MicroBreakpointRule urinary = breakpoints.findWhonetBreakpointRule(eucast, klebsiella, amoxicillinClavulanate,
                "MIC", null, "ur", null);
        assertEquals("Oral, Uncomplicated urinary tract infection", urinary.getSiteOfInfection());
        assertEquals(0, new BigDecimal("32").compareTo(urinary.getSusceptibleValue()));
    }

    @Test
    public void aReadingSaysWhichIndicationItsBreakpointIsFor() throws Exception {
        load(fileText(), PACKAGE_FILE);
        var reading = new org.openelisglobal.microbiology.valueholder.MicroAstReading();

        reading.setBreakpointRuleId(rule("EUCAST", "2026-2026.4", "AMC", "MIC", "Intravenous").getId());
        assertEquals("Intravenous", responses.toReadingForm(reading).breakpointSiteOfInfection);

        reading.setBreakpointRuleId(rule("CLSI", "2026-2026.4", "AMK", "MIC", null).getId());
        assertNull(responses.toReadingForm(reading).breakpointSiteOfInfection);
    }

    @Test
    public void aValueBetweenDilutionsIsReadAtTheNextDilution() throws Exception {
        load(fileText(), PACKAGE_FILE);
        String klebsiella = organisms.findByWhonetCodeIgnoreCase("kpn").orElseThrow().getId();
        String amikacin = antibiotics.findByWhonetCodeIgnoreCase("AMK").orElseThrow().getId();
        MicroBreakpointRule eucast = breakpoints.findWhonetBreakpointRule(edition("EUCAST", "2026-2026.4").getId(),
                klebsiella, amikacin, "MIC", null, null, null);

        // EUCAST's "R > 8" is held as WHONET writes it, R at 16.
        assertEquals(MicroAstInterpretation.RESISTANT,
                interpreter.interpret(eucast, MicroAstMethod.MIC, value("12"), "EUCAST"));
    }

    @Test
    public void loadingTheSameTablesAgainAddsNothing() throws Exception {
        load(fileText(), PACKAGE_FILE);
        String clsi = edition("CLSI", "2026-2026.4").getId();
        int ruleCount = rules.getAll().size();

        load(fileText(), PACKAGE_FILE);
        load(fileText(), "pkg--amr-reference-eucast--2026.4--Breakpoints.txt");
        load(fileText(), "pkg--amr-reference-clsi--2026.5--Breakpoints.txt");

        assertEquals(6, standards.getAll().size());
        assertEquals(clsi, edition("CLSI", "2026-2026.4").getId());
        assertEquals(ruleCount, rules.getAll().size());
    }

    @Test
    public void aLaterPackageThatAddsAMissingAntibioticCompletesItsEdition() throws Exception {
        load(fileText(), PACKAGE_FILE);
        String antibioticTableText;
        try (InputStream file = getClass().getClassLoader()
                .getResourceAsStream("testdata/microbiology/whonet-antibiotics.txt")) {
            antibioticTableText = new String(file.readAllBytes(), StandardCharsets.UTF_8);
        }
        antibioticTable.processConfiguration(
                new ByteArrayInputStream(
                        (antibioticTableText + "FIX\t\t\t\t\t\tCefixime\r\n").getBytes(StandardCharsets.UTF_8)),
                "Antibiotics.txt");

        String cefixime = antibiotics.findByWhonetCodeIgnoreCase("FIX").orElseThrow().getId();
        try {
            load(fileText(), "pkg--amr-reference-clsi--2026.5--Breakpoints.txt");

            assertEquals(7, standards.getAll().size());
            assertEquals(12, rulesOf("EUCAST", "2026-2026.4").size());
            List<MicroBreakpointRule> completed = rulesOf("EUCAST", "2026-2026.5");
            assertEquals(13, completed.size());
            assertEquals(1, completed.stream().filter(rule -> cefixime.equals(rule.getAntibioticId())).count());
        } finally {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                rules.getAll().stream().filter(rule -> cefixime.equals(rule.getAntibioticId())).forEach(rules::delete);
                antibiotics.delete(antibiotics.get(cefixime).orElseThrow());
            });
        }
    }

    @Test
    public void aCorrectedYearInALaterPackageIsANewEditionAndTheOthersStay() throws Exception {
        load(fileText(), PACKAGE_FILE);

        load(corrected(), "pkg--amr-reference-clsi--2026.5--Breakpoints.txt");

        assertEquals(7, standards.getAll().size());
        assertEquals(0,
                new BigDecimal("2").compareTo(rule("CLSI", "2026-2026.5", "AMK", "MIC", null).getSusceptibleValue()));
        assertEquals(0,
                new BigDecimal("4").compareTo(rule("CLSI", "2026-2026.4", "AMK", "MIC", null).getSusceptibleValue()));
        assertEquals("N", edition("CLSI", "2026-2026.5").getIsActive());
    }

    @Test
    public void changedContentUnderALoadedVersionFailsAndChangesNothing() throws Exception {
        load(fileText(), PACKAGE_FILE);

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> load(corrected(), PACKAGE_FILE));

        assertTrue(failure.getMessage(), failure.getMessage().contains("CLSI 2026-2026.4"));
        assertEquals(6, standards.getAll().size());
        assertEquals(0,
                new BigDecimal("4").compareTo(rule("CLSI", "2026-2026.4", "AMK", "MIC", null).getSusceptibleValue()));
    }

    // The CLSI 2026 amikacin MIC susceptible value changed from 4 to 2.
    private String corrected() throws Exception {
        String row = "CLSI\t2026\tMIC\t\tEBC\tFAMILY_CODE\tHuman\tHuman\t\tTable 2A-1\t\tAMK\tAMK_NM\t16\t8\t\t";
        String text = fileText();
        assertTrue(text.contains(row + "4\t"));
        return text.replace(row + "4\t", row + "2\t");
    }

    private String susceptibleOnly() throws Exception {
        String mic = "\tAMK\tAMK_NM\t16\t8\t\t4\t", disk = "\tAMK\tAMK_ND30\t16\t17-19\t\t20\t";
        String text = fileText();
        assertTrue(text.contains("Table 2A-1\t" + mic) && text.contains("Table 2A-1\t" + disk));
        return text.replace("Table 2A-1\t" + mic, "Table 2A-1\t\tAMK\tAMK_NM\t\t\t\t4\t").replace("Table 2A-1\t" + disk,
                "Table 2A-1\t\tAMK\tAMK_ND30\t\t-\t\t20\t");
    }

    private static BigDecimal value(String text) {
        return new BigDecimal(text);
    }
}
