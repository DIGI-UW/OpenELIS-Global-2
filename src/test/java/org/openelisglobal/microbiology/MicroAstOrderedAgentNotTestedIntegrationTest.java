package org.openelisglobal.microbiology;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.microbiology.dao.MicroAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroAstPanelAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroAstPanelDAO;
import org.openelisglobal.microbiology.dao.MicroAstRunDAO;
import org.openelisglobal.microbiology.dao.MicroBreakpointRuleDAO;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.dao.MicroIsolateDAO;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.microbiology.service.MicroAstConflictException;
import org.openelisglobal.microbiology.service.MicroAstPanelAssignmentService;
import org.openelisglobal.microbiology.service.MicroAstService;
import org.openelisglobal.microbiology.service.MicroBreakpointAdminService;
import org.openelisglobal.microbiology.valueholder.MicroAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroAstPanelAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroAstRun;
import org.openelisglobal.microbiology.valueholder.MicroAstTechnique;
import org.openelisglobal.microbiology.valueholder.MicroBreakpointRule;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroIsolate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class MicroAstOrderedAgentNotTestedIntegrationTest extends BaseWebContextSensitiveTest {
    private static final String NOT_REPORTED = "Reference laboratory did not report cycloserine";

    @Autowired
    private MicrobiologyTestFixtures fixtures;
    @Autowired
    private MicroBreakpointAdminService breakpointAdminService;
    @Autowired
    private MicroCaseDAO cases;
    @Autowired
    private MicroIsolateDAO isolates;
    @Autowired
    private MicroAstPanelDAO panels;
    @Autowired
    private MicroAstPanelAntibioticDAO panelDrugs;
    @Autowired
    private MicroAntibioticDAO antibiotics;
    @Autowired
    private MicroBreakpointRuleDAO rules;
    @Autowired
    private MicroAstPanelAssignmentService assignments;
    @Autowired
    private MicroAstService ast;
    @Autowired
    private MicroAstRunDAO runs;
    @PersistenceContext
    private EntityManager em;

    private MicrobiologyTestFixtures.ReferenceData reference;
    private String actor, isolate, first, second;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/system-user.xml");
        executeDataSetWithStateManagement("testdata/role.xml");
        actor = fixtures.createScenarioActor();
        var source = fixtures.createSampleWithSampleItem("NT");
        source.setTypeOfSample(fixtures.getOrCreateActiveSampleType());
        var microCase = new MicroCase();
        microCase.setSampleId(source.getSample().getId());
        microCase.setSampleItemId(source.getId());
        microCase.setLabUnitId(fixtures.createLabUnit().getId());
        microCase.setCreatedBy(actor);
        cases.insert(microCase);
        reference = fixtures.createReferenceData(fixtures.createMethodId());
        reference.panel().setPublishedAt(new Timestamp(System.currentTimeMillis()));
        reference.panel().setPublishedBy(actor);
        panels.update(reference.panel());
        first = reference.antibiotic().getId();
        second = agent("Levofloxacin", 2);
        agent("Cycloserine", 3);
        breakpointAdminService.activate(reference.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        var row = new MicroIsolate();
        row.setCaseId(microCase.getId());
        row.setIsolateLabel("ISO-1");
        row.setCreatedBy(actor);
        row.setOrganismId(reference.organism().getId());
        row.setIdentificationStatus("CONFIRMED");
        isolates.insert(row);
        assignments.assignDefault(row, actor);
        isolate = row.getId();
        em.flush();
    }

    private String agent(String name, int order) {
        var drug = new MicroAntibiotic();
        drug.setDisplayName(name);
        drug.setWhonetCode("N" + UUID.randomUUID().toString().substring(0, 7));
        antibiotics.insert(drug);
        var ordered = new MicroAstPanelAntibiotic();
        ordered.setPanelId(reference.panel().getId());
        ordered.setAntibioticId(drug.getId());
        ordered.setDisplayOrder(order);
        panelDrugs.insert(ordered);
        var rule = new MicroBreakpointRule();
        rule.setStandardId(reference.standard().getId());
        rule.setOrganismId(reference.organism().getId());
        rule.setAntibioticId(drug.getId());
        rule.setMethod("MIC");
        rule.setBreakpointType("MIC");
        rule.setSusceptibleValue(new BigDecimal("8"));
        rule.setResistantValue(new BigDecimal("32"));
        rules.insert(rule);
        return drug.getId();
    }

    private MicroAstRun startWithReadingsForTheFirstTwoAgents(String adjustmentReason, List<String> ordered) {
        var run = ast.startRun(isolate, null, reference.standard().getId(), adjustmentReason,
                MicroAstTechnique.BROTH_MICRODILUTION, List.of(), ordered, actor);
        ast.recordReading(run.getId(), first, new BigDecimal("4"), actor);
        ast.recordReading(run.getId(), second, new BigDecimal("4"), actor);
        return run;
    }

    private static String conflict(Runnable call) {
        return assertThrows(MicroAstConflictException.class, call::run).getMessage();
    }

    @Test
    public void aRunMissingOneOrderedAgentCannotBeValidated() {
        var run = startWithReadingsForTheFirstTwoAgents(null, null);

        assertEquals("AST_ORDERED_RESULTS_INCOMPLETE", conflict(() -> ast.reviewRun(run.getId(), actor)));
        assertEquals("IN_PROGRESS", runs.get(run.getId()).orElseThrow().getStatus());
    }

    @Test
    public void validatingWithoutTheAgentMeansCancellingTheRunAndStartingAnAdjustedPanel() {
        var run = startWithReadingsForTheFirstTwoAgents(null, null);
        assertEquals("AST_PANEL_ALREADY_ACTIVE",
                conflict(() -> ast.startRun(isolate, null, reference.standard().getId(), NOT_REPORTED,
                        MicroAstTechnique.BROTH_MICRODILUTION, List.of(), List.of(first, second), actor)));

        ast.cancelRun(run.getId(), NOT_REPORTED, actor);
        var adjusted = startWithReadingsForTheFirstTwoAgents(NOT_REPORTED, List.of(first, second));
        var validated = ast.reviewRun(adjusted.getId(), actor);

        assertEquals("REVIEWED", validated.getStatus());
        assertEquals("ADJUSTED", validated.getPanelProvenance());
        assertEquals(NOT_REPORTED, validated.getPanelAdjustmentReason());
    }
}
