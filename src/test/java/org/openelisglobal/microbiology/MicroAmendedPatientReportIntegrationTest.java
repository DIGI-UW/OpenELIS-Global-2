package org.openelisglobal.microbiology;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.microbiology.form.MicrobiologyUatScenarioForm;
import org.openelisglobal.microbiology.form.MicrobiologyUatScenarioRequestForm;
import org.openelisglobal.microbiology.service.MicroAstService;
import org.openelisglobal.microbiology.service.MicroCaseAmendmentService;
import org.openelisglobal.microbiology.service.MicroIsolateService;
import org.openelisglobal.microbiology.service.MicroReportReleaseService;
import org.openelisglobal.microbiology.service.MicrobiologyUatScenarioService;
import org.openelisglobal.microbiology.valueholder.MicroAstMethod;
import org.openelisglobal.microbiology.valueholder.MicroIsolate;
import org.openelisglobal.microbiology.valueholder.MicroIsolateIdentificationStatus;
import org.openelisglobal.microbiology.valueholder.MicroIsolateSignificance;
import org.openelisglobal.reportqueue.service.ReportQueueService;
import org.openelisglobal.role.service.RoleService;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.openelisglobal.testsupport.PdfText;
import org.openelisglobal.userrole.valueholder.LabUnitRoleMap;
import org.openelisglobal.userrole.valueholder.UserLabUnitRoles;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

public class MicroAmendedPatientReportIntegrationTest extends BaseWebContextSensitiveTest {
    @Autowired
    private MicrobiologyTestFixtures fixtures;
    @Autowired
    private MicrobiologyUatScenarioService scenarios;
    @Autowired
    private MicroIsolateService isolates;
    @Autowired
    private MicroAstService ast;
    @Autowired
    private MicroReportReleaseService releases;
    @Autowired
    private MicroCaseAmendmentService amendments;
    @Autowired
    private MicroCaseDAO cases;
    @Autowired
    private ReportQueueService reportQueue;
    @Autowired
    private SystemUserService users;
    @Autowired
    private RoleService roles;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @PersistenceContext
    private EntityManager em;
    private String actor;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        actor = fixtures.createScenarioActor();
        fixtures.ensureRequiredWorkflowStatuses();
        fixtures.ensureCultureAtmosphere();
        fixtures.ensureReportingTracks();
    }

    @Test
    public void aSeededCultureCasePrintsFinalAndItsAmendmentNamesTheReportItReplaces() throws Exception {
        var request = new MicrobiologyUatScenarioRequestForm();
        request.scenario = "M4";
        request.scenarioKey = "amended-report-" + UUID.randomUUID();
        MicrobiologyUatScenarioForm scenario = scenarios.provision(request, actor);
        MicroIsolate isolate = isolates.createIsolate(scenario.caseId, "AMENDED-REPORT", "Gram negative rods",
                "Lactose fermenting colonies", MicroIsolateSignificance.CLINICALLY_SIGNIFICANT, actor);
        isolates.updateIdentification(isolate.getId(), scenario.organismId, "Reference organism",
                MicroIsolateSignificance.CLINICALLY_SIGNIFICANT, MicroIsolateIdentificationStatus.CONFIRMED,
                "MALDI_TOF", new BigDecimal("99.5"), actor);
        fixtures.prepareAstCase(cases.get(scenario.caseId).orElseThrow(), actor);
        var run = ast.startRun(isolate.getId(), scenario.astPanelId, scenario.activeBreakpointStandardId, actor);
        ast.getPanelAntibiotics(scenario.astPanelId).forEach(ordered -> ast.recordReading(run.getId(),
                ordered.getAntibioticId(), MicroAstMethod.MIC, new BigDecimal("4"), actor));
        ast.reviewRun(run.getId(), actor);
        fixtures.prepareFinalCase(cases.get(scenario.caseId).orElseThrow(), actor);
        releases.releaseFinal(scenario.caseId, actor);
        String reporter = reporter(cases.get(scenario.caseId).orElseThrow().getLabUnitId());

        String released = PdfText.of(reportQueue.printPatientReports(List.of(scenario.sampleId), reporter));
        assertTrue(released, released.contains("Results: final report"));
        assertFalse(released, released.contains("Not yet complete"));
        Matcher issued = Pattern.compile("Issued (\\d{2}/\\d{2}/\\d{2} \\d{2}:\\d{2})").matcher(released);
        assertTrue(released, issued.find());

        amendments.openAmendment(scenario.caseId, "Correct the report", actor);
        releases.releaseAmended(scenario.caseId, actor);
        String amended = PdfText.of(reportQueue.printPatientReports(List.of(scenario.sampleId), reporter));
        assertTrue(amended, amended.contains("Results: amended report"));
        assertTrue(amended, amended.contains("Replaces the report issued " + issued.group(1) + "."));
        assertFalse(amended, amended.contains("Not yet complete"));
    }

    private String reporter(String labUnitId) {
        var user = new SystemUser();
        user.setLoginName("Reporter" + UUID.randomUUID().toString().substring(0, 12));
        user.setFirstName("Amended");
        user.setLastName("Reporter");
        user.setIsActive("Y");
        user.setIsEmployee("Y");
        user.setSysUserId("1");
        String id = users.insert(user);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            var assignment = new UserLabUnitRoles();
            assignment.setId(Integer.valueOf(id));
            var mapping = new LabUnitRoleMap();
            mapping.setLabUnit(labUnitId);
            mapping.setRoles(Set.of(roles.getRoleByName(Constants.ROLE_REPORTS).getId()));
            assignment.setLabUnitRoleMap(Set.of(mapping));
            em.persist(assignment);
        });
        return id;
    }
}
