package org.openelisglobal.workplan.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import javax.sql.DataSource;
import org.hamcrest.CoreMatchers;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.result.action.util.ResultsPaging;
import org.openelisglobal.test.beanItems.TestResultItem;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * OGC-1647: Print and the Remove boxes know a workplan row by its analysis, and
 * Print reads every page of the workplan from the session.
 */
@Transactional
public class WorkplanByTestRestControllerTest extends BaseWebContextSensitiveTest {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private IStatusService statusService;

    private JdbcTemplate jdbc;
    private AnnotationConfigWebApplicationContext workplanContext;
    private Object statusListBefore;
    private Object nfsTestIdsBefore;
    private long first;
    private long second;

    /** The test context scans no workplan controllers; this one is served here. */
    @Configuration
    @EnableWebMvc
    static class WorkplanConfig {
        @Bean
        WorkplanByTestRestController workplanByTestRestController() {
            return new WorkplanByTestRestController();
        }

        @Bean
        WorkplanByTestSectionRestController workplanByTestSectionRestController() {
            return new WorkplanByTestSectionRestController();
        }
    }

    @Before
    public void setUp() throws Exception {
        super.setUp();
        statusListBefore = ReflectionTestUtils.getField(WorkplanRestController.class, "statusList");
        nfsTestIdsBefore = ReflectionTestUtils.getField(WorkplanRestController.class, "nfsTestIdList");
        workplanContext = new AnnotationConfigWebApplicationContext();
        workplanContext.setParent(webApplicationContext);
        workplanContext.setServletContext(webApplicationContext.getServletContext());
        workplanContext.register(WorkplanConfig.class);
        workplanContext.refresh();
        mockMvc = MockMvcBuilders.webAppContextSetup(workplanContext).build();
        executeDataSetWithStateManagement("testdata/analyzer-results.xml");
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO clinlims.status_of_sample (id, name, code, status_type, description, is_active,"
                + " lastupdated) VALUES (9001, 'Not Tested', 1, 'ANALYSIS', 'Not tested', 'Y', NOW())"
                + " ON CONFLICT (id) DO NOTHING");
        statusService.refreshCache();
        ReflectionTestUtils.setField(WorkplanRestController.class, "statusList",
                List.of(statusService.getStatusID(AnalysisStatus.NotStarted)));
        long sample = jdbc.queryForObject("SELECT nextval('sample_seq')", Long.class);
        jdbc.update(
                "INSERT INTO clinlims.sample (id, accession_number, domain, entered_date, received_date,"
                        + " status_id, lastupdated) VALUES (?, 'WP1647', 'H', CURRENT_DATE, CURRENT_DATE, 7001, NOW())",
                sample);
        first = analysisOnNewTube(sample, 1);
        second = analysisOnNewTube(sample, 2);
    }

    @After
    public void restoreStatusList() {
        ReflectionTestUtils.setField(WorkplanRestController.class, "statusList", statusListBefore);
        ReflectionTestUtils.setField(WorkplanRestController.class, "nfsTestIdList", nfsTestIdsBefore);
        if (workplanContext != null) {
            workplanContext.close();
        }
    }

    private long analysisOnNewTube(long sample, int sortOrder) {
        return analysisOnNewTube(sample, sortOrder, 4001, null, false);
    }

    private long analysisOnNewTube(long sample, int sortOrder, long testId, Long sectionId, boolean referredOut) {
        long tube = jdbc.queryForObject("SELECT nextval('sample_item_seq')", Long.class);
        jdbc.update("INSERT INTO clinlims.sample_item (id, samp_id, sort_order, status_id, lastupdated)"
                + " VALUES (?, ?, ?, 7001, NOW())", tube, sample, sortOrder);
        long analysis = jdbc.queryForObject("SELECT nextval('analysis_seq')", Long.class);
        jdbc.update(
                "INSERT INTO clinlims.analysis (id, sampitem_id, test_id, test_sect_id, status_id, analysis_type,"
                        + " revision, is_reportable, referred_out, lastupdated)"
                        + " VALUES (?, ?, ?, ?, 9001, 'MANUAL', '0', 'Y', ?, NOW())",
                analysis, tube, testId, sectionId, referredOut);
        return analysis;
    }

    private long newSample(String accessionNumber) {
        long sample = jdbc.queryForObject("SELECT nextval('sample_seq')", Long.class);
        jdbc.update(
                "INSERT INTO clinlims.sample (id, accession_number, domain, entered_date, received_date,"
                        + " status_id, lastupdated) VALUES (?, ?, 'H', CURRENT_DATE, CURRENT_DATE, 7001, NOW())",
                sample, accessionNumber);
        return sample;
    }

    @Test
    public void aTestSectionWorkplanKeepsTheTestsThatFollowAnNfsTestInASample() throws Exception {
        ReflectionTestUtils.setField(WorkplanRestController.class, "nfsTestIdList", List.of("4001", "4999"));
        long section = jdbc.queryForObject("SELECT id FROM clinlims.test_section ORDER BY id LIMIT 1", Long.class);
        long sample = newSample("WPNFS1");
        long nfs = analysisOnNewTube(sample, 1, 4001, section, false);
        long glucose = analysisOnNewTube(sample, 2, 4002, section, false);
        long nextSample = newSample("WPNFS2");
        long nextGlucose = analysisOnNewTube(nextSample, 1, 4002, section, false);
        long nextNfs = analysisOnNewTube(nextSample, 2, 4001, section, false);

        List<TestResultItem> rows = ReflectionTestUtils.invokeMethod(
                workplanContext.getBean(WorkplanByTestSectionRestController.class), "getWorkplanByTestSection",
                String.valueOf(section));

        assertEquals(
                List.of(String.valueOf(glucose), String.valueOf(nfs), String.valueOf(nextGlucose),
                        String.valueOf(nextNfs)),
                rows.stream().filter(row -> row.getAccessionNumber().startsWith("WPNFS"))
                        .map(TestResultItem::getAnalysisId).toList());
    }

    @Test
    public void theNfsWorkplanLeavesOutAPanelReferredToAReferenceLab() throws Exception {
        ReflectionTestUtils.setField(WorkplanRestController.class, "nfsTestIdList", List.of("4001", "4002"));
        long inHouse = newSample("WPNFS3");
        analysisOnNewTube(inHouse, 1, 4001, null, false);
        long inHouseLast = analysisOnNewTube(inHouse, 2, 4002, null, false);
        long referred = newSample("WPNFS4");
        analysisOnNewTube(referred, 1, 4001, null, true);
        analysisOnNewTube(referred, 2, 4002, null, true);

        List<TestResultItem> rows = ReflectionTestUtils.invokeMethod(
                workplanContext.getBean(WorkplanByTestRestController.class), "getWorkplanForNFSTest", "NFS");

        assertEquals(List.of(String.valueOf(inHouseLast)),
                rows.stream().filter(row -> row.getAccessionNumber().startsWith("WPNFS"))
                        .map(TestResultItem::getAnalysisId).toList());
    }

    @Test
    public void theSameTestOnTwoSamplesOfAnOrderComesAsTwoAnalyses() throws Exception {
        mockMvc.perform(get("/rest/WorkPlanByTest").param("test_id", "4001")).andExpect(status().isOk())
                .andExpect(jsonPath("$.workplanTests.length()").value(2))
                .andExpect(jsonPath("$.workplanTests[*].accessionNumber")
                        .value(CoreMatchers.everyItem(CoreMatchers.is("WP1647"))))
                .andExpect(jsonPath("$.workplanTests[*].analysisId")
                        .value(CoreMatchers.hasItems(String.valueOf(first), String.valueOf(second))));
    }

    @Test
    public void aPageComesFromItsOwnWorkplanAfterOtherScreensLoad() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mockMvc.perform(get("/rest/WorkPlanByTest").param("test_id", "4001").session(session))
                .andExpect(status().isOk());
        session.setAttribute(ResultsPaging.RESULTS_ENTRY_SESSION_CACHE, List.of(List.of()));
        mockMvc.perform(get("/rest/WorkPlanByTest").param("test_id", "4002").session(session))
                .andExpect(status().isOk());

        mockMvc.perform(get("/rest/WorkPlanByTest").param("test_id", "4001").param("page", "1").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.workplanTests.length()").value(2))
                .andExpect(jsonPath("$.workplanTests[0].accessionNumber").value("WP1647"));
    }
}
