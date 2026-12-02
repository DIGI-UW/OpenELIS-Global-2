package org.openelisglobal.microbiology;

import static org.junit.Assert.*;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.microbiology.dao.MicroAstPanelDAO;
import org.openelisglobal.microbiology.dao.MicroAstReadingDAO;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.dao.MicroIsolateDAO;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.microbiology.service.MicroAstPanelAssignmentService;
import org.openelisglobal.microbiology.service.MicroAstReportChoiceService;
import org.openelisglobal.microbiology.service.MicroAstService;
import org.openelisglobal.microbiology.service.MicroBreakpointAdminService;
import org.openelisglobal.microbiology.valueholder.MicroAstReading;
import org.openelisglobal.microbiology.valueholder.MicroAstRun;
import org.openelisglobal.microbiology.valueholder.MicroAstTechnique;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroIsolate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class MicroAstReadingCorrectionIntegrationTest extends BaseWebContextSensitiveTest {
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
    private MicroAstPanelAssignmentService assignments;
    @Autowired
    private MicroAstService ast;
    @Autowired
    private MicroAstReadingDAO readings;
    @Autowired
    private MicroAstReportChoiceService choices;
    @PersistenceContext
    private EntityManager em;

    private MicrobiologyTestFixtures.ReferenceData reference;
    private MicroCase microCase;
    private String actor, isolate, drug;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/system-user.xml");
        executeDataSetWithStateManagement("testdata/role.xml");
        actor = fixtures.createScenarioActor();
        var source = fixtures.createSampleWithSampleItem("M7");
        source.setTypeOfSample(fixtures.getOrCreateActiveSampleType());
        microCase = new MicroCase();
        microCase.setSampleId(source.getSample().getId());
        microCase.setSampleItemId(source.getId());
        microCase.setLabUnitId(fixtures.createLabUnit().getId());
        microCase.setCreatedBy(actor);
        cases.insert(microCase);
        reference = fixtures.createReferenceData(fixtures.createMethodId());
        reference.panel().setPublishedAt(new Timestamp(System.currentTimeMillis()));
        reference.panel().setPublishedBy(actor);
        panels.update(reference.panel());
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
        drug = reference.antibiotic().getId();
        em.flush();
    }

    private MicroAstRun start() {
        return ast.startRun(isolate, null, reference.standard().getId(), null, MicroAstTechnique.BROTH_MICRODILUTION,
                List.of(), actor);
    }

    private static List<String> ids(List<MicroAstReading> list) {
        return list.stream().map(MicroAstReading::getId).toList();
    }

    @Test
    public void aReadingEnteredInErrorReachesNoLiveReaderButKeepsItsPlaceInTheSequence() {
        var run = start();
        var correct = ast.recordReading(run.getId(), drug, new BigDecimal("4"), actor);
        var mistyped = readings.get(ast.recordReading(run.getId(), drug, new BigDecimal("44"), actor).getId())
                .orElseThrow();
        mistyped.setEnteredInErrorAt(new Timestamp(System.currentTimeMillis()));
        mistyped.setEnteredInErrorBy(actor);
        mistyped.setEnteredInErrorReason("Typed 44 instead of 4");
        readings.update(mistyped);
        em.flush();
        em.clear();

        assertEquals(List.of(correct.getId()), ids(ast.getReadingsForRun(run.getId())));
        assertEquals(List.of(correct.getId()), ids(ast.latestReadings(run.getId())));
        assertEquals(List.of(correct.getId()), ids(choices.latest(run.getId())));
        assertEquals(List.of(correct.getId(), mistyped.getId()), ids(readings.getAllByRunId(run.getId())));

        var next = ast.recordReading(run.getId(), drug, new BigDecimal("8"), actor);
        assertTrue(next.getEntrySequence() > mistyped.getEntrySequence());
        ast.reviewRun(run.getId(), actor);
        em.flush();
        em.clear();
        assertEquals(List.of(next.getId()), ids(choices.getSelectedReadings(isolate)));
    }
}
