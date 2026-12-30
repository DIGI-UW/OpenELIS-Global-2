package org.openelisglobal.microbiology;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.services.DisplayListService.ListType;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.microbiology.service.MicroProgramReportingTrackConfigurationHandler;
import org.openelisglobal.microbiology.service.MicroReportingTrackConfigurationHandler;
import org.openelisglobal.program.service.ProgramService;
import org.openelisglobal.program.valueholder.Program;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class MicroProgramReportingTrackConfigurationIntegrationTest extends BaseWebContextSensitiveTest {
    @Autowired
    private MicroProgramReportingTrackConfigurationHandler handler;
    @Autowired
    private MicroReportingTrackConfigurationHandler tracks;
    @Autowired
    private DictionaryService dictionary;
    @Autowired
    private ProgramService programs;

    private String programId;
    private Object startupLists;
    private Object startupListService;

    @Before
    public void aProgramOnTheBacterialTrack() throws Exception {
        startupLists = ReflectionTestUtils.getField(DisplayListService.class, "typeToListMap");
        startupListService = ReflectionTestUtils.getField(DisplayListService.class, "instance");
        try (InputStream csv = getClass()
                .getResourceAsStream("/configuration/microbiology-reporting-tracks/default.csv")) {
            tracks.processConfiguration(csv, "default.csv");
        }
        Program program = new Program();
        program.setCode("FRESH_SITE");
        program.setProgramName("Fresh site program");
        program.setManuallyChanged(true);
        program.setReportingTrackId(track("Bacterial"));
        program.setSysUserId("1");
        programId = programs.insert(program);
    }

    @After
    public void restoreTheSharedLists() {
        ReflectionTestUtils.setField(DisplayListService.class, "typeToListMap", startupLists);
        ReflectionTestUtils.setField(DisplayListService.class, "instance", startupListService);
    }

    private DisplayListService realDisplayLists() {
        var lists = new DisplayListService();
        ReflectionTestUtils.setField(lists, "programService", programs);
        ReflectionTestUtils.setField(DisplayListService.class, "typeToListMap", new HashMap<>());
        ReflectionTestUtils.setField(DisplayListService.class, "instance", lists);
        return lists;
    }

    private String track(String name) {
        return dictionary.getDictionaryEntryByNameAndCategoryName(name, "Reporting track").getId();
    }

    private Program program() {
        return programs.get(programId);
    }

    private void load(String rows) throws Exception {
        handler.processConfiguration(
                new ByteArrayInputStream(
                        ("programCode,reportingTrack,showOnMicroCase\n" + rows).getBytes(StandardCharsets.UTF_8)),
                "test.csv");
    }

    private void loadNamed(String rows) throws Exception {
        handler.processConfiguration(
                new ByteArrayInputStream(("programCode,reportingTrack,showOnMicroCase,programName,domain\n" + rows)
                        .getBytes(StandardCharsets.UTF_8)),
                "test.csv");
    }

    private Program byCode(String code) {
        return programs.getMatch("code", code).orElse(null);
    }

    @Test
    public void aMissingProgramWithANameIsCreatedOnceInItsDomainAndOfferedAtOrderEntry() throws Exception {
        var lists = realDisplayLists();

        loadNamed("WATER_QUALITY,Bacterial,true,Water Quality Testing,Environmental\n");
        loadNamed("WATER_QUALITY,Bacterial,true,Water Quality Testing,Environmental\n");

        Program created = byCode("WATER_QUALITY");
        assertEquals("Water Quality Testing", created.getProgramName());
        assertEquals("ENVIRONMENTAL", created.getDomain());
        assertEquals("Y", created.getIsActive());
        assertTrue(created.isShowOnMicroCase());
        assertEquals(track("Bacterial"), created.getReportingTrackId());
        assertEquals(1, programs.getAll().stream().filter(p -> "WATER_QUALITY".equals(p.getCode())).count());
        assertTrue(lists.getList(ListType.PROGRAM).stream().anyMatch(option -> created.getId().equals(option.getId())));
    }

    @Test
    public void anExistingProgramKeepsItsNameAndDomain() throws Exception {
        loadNamed("FRESH_SITE,,true,Water Quality Testing,Environmental\n");

        assertEquals("Fresh site program", program().getProgramName());
        assertEquals("CLINICAL", program().getDomain());
        assertTrue(program().isShowOnMicroCase());
    }

    @Test
    public void aMissingProgramWithoutANameIsLeftAlone() throws Exception {
        loadNamed("WATER_QUALITY,,true,,Environmental\n");

        assertNull(byCode("WATER_QUALITY"));
    }

    @Test
    public void aNamedRowWithoutACodeIsRefused() {
        var refused = assertThrows(IllegalArgumentException.class,
                () -> loadNamed(",,true,Water Quality Testing,Environmental\n"));

        assertEquals("programCode is required when programName is set", refused.getMessage());
        assertTrue(programs.getAll().stream().noneMatch(p -> "Water Quality Testing".equals(p.getProgramName())));
    }

    @Test
    public void anUnknownDomainIsRefused() {
        assertThrows(IllegalArgumentException.class,
                () -> loadNamed("WATER_QUALITY,,true,Water Quality Testing,Marine\n"));

        assertNull(byCode("WATER_QUALITY"));
    }

    @Test
    public void aRowWithoutATrackMarksAndUnmarksAProgramForMicrobiologyCases() throws Exception {
        load("FRESH_SITE,,true\n");
        assertTrue(program().isShowOnMicroCase());
        assertEquals(track("Bacterial"), program().getReportingTrackId());

        load("FRESH_SITE,,false\n");
        assertFalse(program().isShowOnMicroCase());
        assertEquals(track("Bacterial"), program().getReportingTrackId());
    }

    @Test
    public void aBlankMarkLeavesItAndTheTrackIsStillSet() throws Exception {
        load("FRESH_SITE,,true\n");

        load("FRESH_SITE,TB,\n");

        assertTrue(program().isShowOnMicroCase());
        assertEquals(track("TB"), program().getReportingTrackId());
    }

    @Test
    public void anUnknownTrackIsStillRefused() {
        assertThrows(IllegalArgumentException.class, () -> load("FRESH_SITE,No such track,true\n"));

        assertFalse(program().isShowOnMicroCase());
        assertEquals(track("Bacterial"), program().getReportingTrackId());
    }

    @Test
    public void aMarkOtherThanTrueOrFalseIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> load("FRESH_SITE,Bacterial,yes\n"));

        assertFalse(program().isShowOnMicroCase());
    }
}
