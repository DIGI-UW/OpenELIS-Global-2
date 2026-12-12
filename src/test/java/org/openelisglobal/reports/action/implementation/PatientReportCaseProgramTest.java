package org.openelisglobal.reports.action.implementation;

import static org.junit.Assert.assertEquals;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.sql.Timestamp;
import java.util.UUID;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.internationalization.UiMessages;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroCaseStatus;
import org.openelisglobal.observationhistory.service.ObservationHistoryService;
import org.openelisglobal.observationhistory.service.ObservationHistoryServiceImpl.ObservationType;
import org.openelisglobal.observationhistory.valueholder.ObservationHistory;
import org.openelisglobal.program.valueholder.Program;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class PatientReportCaseProgramTest extends BaseWebContextSensitiveTest {

    @Autowired
    private MicrobiologyTestFixtures fixtures;
    @Autowired
    private MicroCaseDAO cases;
    @Autowired
    private ObservationHistoryService observations;
    @PersistenceContext
    private EntityManager em;

    @Test
    public void anOrderWithNoProgramObservationPrintsItsCaseProgram() {
        SampleItem specimen = fixtures.createSampleWithSampleItem("PRG");
        Sample order = specimen.getSample();
        caseOn(order, "Routine Testing", "2026-12-01 08:00:00");

        assertEquals("Routine Testing", printedProgram(specimen));
    }

    @Test
    public void anOrderWhoseCasesAreOnDifferentProgramsPrintsEachOnceInCaseOrder() {
        SampleItem specimen = fixtures.createSampleWithSampleItem("PRG");
        Sample order = specimen.getSample();
        caseOn(order, "Surveillance", "2026-12-01 09:00:00");
        caseOn(order, "Routine Testing", "2026-12-01 08:00:00");
        caseOn(order, "Surveillance", "2026-12-01 10:00:00");

        assertEquals("Routine Testing, Surveillance", printedProgram(specimen));
    }

    @Test
    public void anOrdersProgramObservationIsPrintedOverItsCaseProgram() {
        SampleItem specimen = fixtures.createSampleWithSampleItem("PRG");
        Sample order = specimen.getSample();
        caseOn(order, "Routine Testing", "2026-12-01 08:00:00");
        ObservationHistory observation = new ObservationHistory();
        observation.setSampleId(order.getId());
        observation.setObservationHistoryTypeId(observations.getObservationTypeIdForType(ObservationType.PROGRAM));
        observation.setValue("Antenatal clinic");
        observation.setValueType(ObservationHistory.ValueType.LITERAL);
        observation.setSysUserId(fixtures.defaultUserId());
        observations.insert(observation);
        em.flush();

        assertEquals("Antenatal clinic", printedProgram(specimen));
    }

    @Test
    public void aRejectedOrCancelledCaseDoesNotPrintItsProgram() {
        SampleItem specimen = fixtures.createSampleWithSampleItem("PRG");
        Sample order = specimen.getSample();
        caseOn(order, "Routine Testing", "2026-12-01 08:00:00");
        MicroCase rejected = caseOn(order, "Surveillance", "2026-12-01 09:00:00");
        rejected.setStatus(MicroCaseStatus.REJECTED);
        cases.update(rejected);
        MicroCase cancelled = caseOn(order, "Outbreak response", "2026-12-01 10:00:00");
        cancelled.setStatus(MicroCaseStatus.CANCELLED);
        cases.update(cancelled);
        em.flush();

        assertEquals("Routine Testing", printedProgram(specimen));
    }

    private MicroCase caseOn(Sample order, String programName, String createdAt) {
        Program program = new Program();
        program.setCode("PRG_" + UUID.randomUUID().toString().substring(0, 8));
        program.setProgramName(programName);
        program.setManuallyChanged(true);
        em.persist(program);
        MicroCase microCase = new MicroCase();
        microCase.setSampleId(order.getId());
        microCase.setProgramId(program.getId());
        microCase.setCreatedAt(Timestamp.valueOf(createdAt));
        cases.insert(microCase);
        em.flush();
        return microCase;
    }

    private String printedProgram(SampleItem specimen) {
        PatientReport report = new PatientCILNSPClinical_vreduit();
        ReflectionTestUtils.setField(report, "messages", UiMessages.current());
        ReflectionTestUtils.setField(report, "currentSample", specimen.getSample());
        ReflectionTestUtils.setField(report, "currentPatient", fixtures.createPatient("PRG"));
        specimen.setTypeOfSample(fixtures.getOrCreateActiveSampleType());
        var test = fixtures.createCatalogTest();
        test.setTestSection(fixtures.createLabUnit());
        Analysis analysis = fixtures.createAnalysis(specimen, test);
        analysis.setTestSection(test.getTestSection());
        ReflectionTestUtils.setField(report, "currentAnalysis", analysis);
        return report.buildClinicalPatientData(false).getLabOrderType();
    }
}
