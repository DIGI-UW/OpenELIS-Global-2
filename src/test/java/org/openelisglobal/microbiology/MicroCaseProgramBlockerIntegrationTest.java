package org.openelisglobal.microbiology;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.sql.Date;
import java.sql.Timestamp;
import java.util.UUID;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.microbiology.form.MicroCaseContextRequestForm;
import org.openelisglobal.microbiology.form.MicroCaseShellForm;
import org.openelisglobal.microbiology.service.MicroCaseContextService;
import org.openelisglobal.microbiology.service.MicroCaseFinalRequirementsService;
import org.openelisglobal.microbiology.service.MicroOrderRoutingService;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroCulturePurpose;
import org.openelisglobal.program.service.ProgramSampleService;
import org.openelisglobal.program.service.ProgramService;
import org.openelisglobal.program.valueholder.Program;
import org.openelisglobal.program.valueholder.ProgramSample;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampletyperequest.valueholder.SampleTypeRequest;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class MicroCaseProgramBlockerIntegrationTest extends BaseWebContextSensitiveTest {
    @PersistenceContext
    private EntityManager em;
    @Autowired
    private MicrobiologyTestFixtures fixtures;
    @Autowired
    private SampleService orders;
    @Autowired
    private MicroOrderRoutingService routing;
    @Autowired
    private MicroCaseDAO cases;
    @Autowired
    private ProgramService programs;
    @Autowired
    private ProgramSampleService programSamples;
    @Autowired
    private MicroCaseFinalRequirementsService requirements;
    @Autowired
    private MicroCaseContextService context;

    private Sample order;
    private org.openelisglobal.test.valueholder.Test test;
    private TypeOfSample type;
    private String actor;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        actor = fixtures.defaultUserId();
        order = new Sample();
        order.setAccessionNumber("PB-" + UUID.randomUUID().toString().substring(0, 12));
        order.setEnteredDate(Date.valueOf("2026-01-02"));
        order.setStatusId(fixtures.ensureSampleEnteredStatus());
        order.setSysUserId(actor);
        orders.insert(order);
        type = fixtures.getOrCreateActiveSampleType();
        test = em.find(org.openelisglobal.test.valueholder.Test.class, fixtures.createCatalogTest().getId());
        test.setTestSection(fixtures.createLabUnit());
        test.setOpensMicrobiologyCase(true);
        test.setMicrobiologyCaseRole("DIRECT");
        em.flush();
    }

    @Test
    public void aClinicalCaseNamesTheOrdersProgramThatIsHiddenFromMicrobiology() {
        Program hidden = program(false, "CLINICAL");
        orderProgram(hidden);
        MicroCase c = route(null);

        assertTrue(requirements.blockers(c.getId()).contains("PROGRAM_HIDDEN"));
        assertEquals(hidden.getProgramName(), requirements.labels(c.getId()).get("PROGRAM_HIDDEN"));
    }

    @Test
    public void anEnvironmentalSiteCaseNamesTheOrdersProgramThatIsHiddenFromMicrobiology() {
        order.setDomain("E");
        test.getTestSection().setDomain("ENVIRONMENTAL");
        Program hidden = program(false, "ENVIRONMENTAL");
        orderProgram(hidden);
        MicroCase c = route(site());

        assertEquals(java.util.List.of("PROGRAM_HIDDEN"), requirements.blockers(c.getId()));
        assertEquals(hidden.getProgramName(), requirements.labels(c.getId()).get("PROGRAM_HIDDEN"));
    }

    @Test
    public void aCaseWhoseProgramPickerIsEmptyIsToldNoProgramIsAvailable() {
        em.createQuery("update Program set showOnMicroCase = false").executeUpdate();
        program(true, "ENVIRONMENTAL");
        MicroCase c = route(null);

        assertTrue(picker(c).isEmpty());
        assertTrue(requirements.blockers(c.getId()).contains("PROGRAM_UNAVAILABLE"));
        assertFalse(requirements.blockers(c.getId()).contains("PROGRAM_REQUIRED"));
    }

    @Test
    public void aCaseWhoseProgramPickerOffersAProgramIsAskedToChooseOne() {
        em.createQuery("update Program set showOnMicroCase = false").executeUpdate();
        program(true, "CLINICAL");
        MicroCase c = route(null);

        assertFalse(picker(c).isEmpty());
        assertTrue(requirements.blockers(c.getId()).contains("PROGRAM_REQUIRED"));
        assertFalse(requirements.blockers(c.getId()).contains("PROGRAM_UNAVAILABLE"));
    }

    @Test
    public void anEnvironmentalOrderProgramHiddenAtRoutingIsOnTheCaseAndStopsBlockingOnceShown() {
        order.setDomain("E");
        test.getTestSection().setDomain("ENVIRONMENTAL");
        Program program = program(false, "ENVIRONMENTAL");
        orderProgram(program);
        MicroCase c = route(site());
        show(program);

        assertEquals(program.getId(), cases.get(c.getId()).orElseThrow().getProgramId());
        assertTrue(requirements.blockers(c.getId()).isEmpty());
    }

    @Test
    public void aShownClinicalProgramIsNotCopiedOntoAnEnvironmentalCase() {
        order.setDomain("E");
        test.getTestSection().setDomain("ENVIRONMENTAL");
        orderProgram(program(true, "CLINICAL"));
        MicroCase c = route(site());

        assertNull(cases.get(c.getId()).orElseThrow().getProgramId());
    }

    @Test
    public void aCasePickerOffersTheCasesHiddenProgram() {
        Program hidden = program(false, "CLINICAL");
        orderProgram(hidden);
        MicroCase c = route(null);

        assertEquals(hidden.getId(), cases.get(c.getId()).orElseThrow().getProgramId());
        assertTrue(picker(c).stream().anyMatch(choice -> hidden.getId().equals(choice.getId())));
    }

    @Test
    public void anEnvironmentalOrderIsNeverToldToShowItsClinicalProgram() {
        em.createQuery("update Program set showOnMicroCase = false").executeUpdate();
        order.setDomain("E");
        test.getTestSection().setDomain("ENVIRONMENTAL");
        Program program = program(false, "CLINICAL");
        orderProgram(program);
        MicroCase c = route(site());

        assertEquals(java.util.List.of("PROGRAM_UNAVAILABLE"), requirements.blockers(c.getId()));
        assertTrue(requirements.labels(c.getId()).isEmpty());
        show(program);

        assertNull(cases.get(c.getId()).orElseThrow().getProgramId());
        assertEquals(java.util.List.of("PROGRAM_UNAVAILABLE"), requirements.blockers(c.getId()));
        assertTrue(requirements.labels(c.getId()).isEmpty());
        assertTrue(picker(c).isEmpty());
        program(true, "ENVIRONMENTAL");

        assertEquals(java.util.List.of("PROGRAM_REQUIRED"), requirements.blockers(c.getId()));
        assertTrue(requirements.labels(c.getId()).isEmpty());
        var request = new MicroCaseContextRequestForm();
        request.programId = program.getId();
        request.culturePurpose = MicroCulturePurpose.defaultFor(true);
        String writer = fixtures.createScenarioActor();
        var rejected = assertThrows(IllegalArgumentException.class, () -> context.update(c.getId(), request, writer));
        assertEquals("MICROBIOLOGY_PROGRAM_INVALID", rejected.getMessage());
    }

    private void show(Program program) {
        var stored = programs.get(program.getId());
        stored.setShowOnMicroCase(true);
        programs.update(stored);
        em.flush();
    }

    private java.util.List<org.openelisglobal.common.util.IdValuePair> picker(MicroCase c) {
        var form = new MicroCaseShellForm();
        context.compile(c, form);
        return form.programs;
    }

    private MicroCase route(String site) {
        SampleTypeRequest r = new SampleTypeRequest();
        r.setSample(order);
        r.setTypeOfSample(type);
        r.setRequestedTests(test.getId());
        r.setCreatedDate(Timestamp.valueOf("2026-01-02 10:00:00"));
        r.setCollectionLocationId(site);
        em.persist(r);
        em.flush();
        routing.routeOrder(order, actor);
        em.flush();
        return cases.getByOrder(order.getId()).getFirst();
    }

    private void orderProgram(Program program) {
        var association = new ProgramSample();
        association.setProgram(program);
        association.setSample(order);
        association.setSysUserId(actor);
        programSamples.insert(association);
    }

    private Program program(boolean visible, String domain) {
        var program = new Program();
        program.setCode("PB_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
        program.setProgramName(program.getCode());
        program.setManuallyChanged(true);
        program.setShowOnMicroCase(visible);
        program.setDomain(domain);
        program.setSysUserId(actor);
        programs.insert(program);
        return program;
    }

    private String site() {
        var site = new org.openelisglobal.vector.valueholder.VectorSamplingSite();
        site.setCode("PB_" + UUID.randomUUID().toString().substring(0, 12));
        site.setName(site.getCode());
        site.setActive(true);
        em.persist(site);
        em.flush();
        return site.getId().toString();
    }
}
