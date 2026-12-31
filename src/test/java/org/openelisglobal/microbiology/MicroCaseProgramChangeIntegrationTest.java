package org.openelisglobal.microbiology;

import static org.junit.Assert.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.sql.Date;
import java.sql.Timestamp;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.microbiology.dao.MicroCaseActivityDAO;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.microbiology.form.MicroCaseContextRequestForm;
import org.openelisglobal.microbiology.service.MicroCaseContextService;
import org.openelisglobal.microbiology.service.MicroOrderRoutingService;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.program.service.ProgramService;
import org.openelisglobal.program.valueholder.Program;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampletyperequest.valueholder.SampleTypeRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class MicroCaseProgramChangeIntegrationTest extends BaseWebContextSensitiveTest {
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
    private MicroCaseActivityDAO activities;
    @Autowired
    private ProgramService programs;
    @Autowired
    private MicroCaseContextService context;

    @Test
    public void aProgramChangeIsRecordedOnTheTimelineByProgramName() throws Exception {
        String actor = fixtures.createScenarioActor();
        MicroCase c = clinicalCase(actor);
        Program first = program(actor);
        Program second = program(actor);

        change(c, first, actor);
        change(c, second, actor);

        var recorded = activities.getByCaseId(c.getId()).stream()
                .filter(a -> "PROGRAM_CHANGED_REEXPORT_REQUIRED".equals(a.getActivityType()))
                .map(a -> structured(a.getStructuredData())).collect(Collectors.toSet());
        assertEquals(Set.of(Map.of("before", "", "after", first.getProgramName()),
                Map.of("before", first.getProgramName(), "after", second.getProgramName())), recorded);
    }

    private void change(MicroCase c, Program program, String actor) {
        var request = new MicroCaseContextRequestForm();
        request.culturePurpose = "DIAGNOSTIC";
        request.programId = program.getId();
        context.update(c.getId(), request, actor);
        em.flush();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> structured(String json) {
        try {
            return new ObjectMapper().readValue(json, Map.class);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private MicroCase clinicalCase(String actor) {
        var order = new Sample();
        order.setAccessionNumber("PC-" + UUID.randomUUID().toString().substring(0, 12));
        order.setEnteredDate(Date.valueOf("2026-01-02"));
        order.setStatusId(fixtures.ensureSampleEnteredStatus());
        order.setSysUserId(actor);
        orders.insert(order);
        var test = em.find(org.openelisglobal.test.valueholder.Test.class, fixtures.createCatalogTest().getId());
        test.setTestSection(fixtures.createLabUnit());
        test.setOpensMicrobiologyCase(true);
        test.setMicrobiologyCaseRole("DIRECT");
        var request = new SampleTypeRequest();
        request.setSample(order);
        request.setTypeOfSample(fixtures.getOrCreateActiveSampleType());
        request.setRequestedTests(test.getId());
        request.setCreatedDate(Timestamp.valueOf("2026-01-02 10:00:00"));
        em.persist(request);
        em.flush();
        routing.routeOrder(order, actor);
        em.flush();
        return cases.getByOrder(order.getId()).getFirst();
    }

    private Program program(String actor) {
        var program = new Program();
        program.setCode("PC_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
        program.setProgramName("Program " + program.getCode());
        program.setManuallyChanged(true);
        program.setShowOnMicroCase(true);
        program.setDomain("CLINICAL");
        program.setSysUserId(actor);
        programs.insert(program);
        return program;
    }
}
