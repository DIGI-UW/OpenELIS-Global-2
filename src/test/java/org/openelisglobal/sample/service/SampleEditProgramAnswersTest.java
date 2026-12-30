package org.openelisglobal.sample.service;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hl7.fhir.r4.model.QuestionnaireResponse;
import org.hl7.fhir.r4.model.StringType;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.program.service.ProgramSampleService;
import org.openelisglobal.program.service.ProgramService;
import org.openelisglobal.program.valueholder.Program;
import org.openelisglobal.program.valueholder.ProgramSample;
import org.openelisglobal.questionnaire.service.QuestionnaireStorageService;
import org.openelisglobal.sample.bean.SampleOrderItem;
import org.openelisglobal.sample.form.SampleEditForm;
import org.openelisglobal.sample.valueholder.OrderPriority;
import org.openelisglobal.sample.valueholder.Sample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * OGC-1239: Modify Order shows an order's program questions with the stored
 * answers and lets the user change them, but its save never stored a change:
 * the page said "Successfully saved" and the order kept the answers Enter Order
 * stored.
 */
public class SampleEditProgramAnswersTest extends BaseWebContextSensitiveTest {

    private static final String DATASET_XML = "testdata/sample-edit-service.xml";
    private static final String SYS_USER_ID = "1";
    private static final String ACCESSION_NUMBER = "24-00001";
    private static final String SOURCE_OF_SMEAR = "fb8a36f1-d95d-419d-8817-73d14fc9029d";

    @Autowired
    private SampleEditService sampleEditService;

    @Autowired
    private SampleService sampleService;

    @Autowired
    private ProgramService programService;

    @Autowired
    private ProgramSampleService programSampleService;

    @Autowired
    private SamplePatientEntryService samplePatientEntryService;

    private QuestionnaireStorageService questionnaireStorage;

    private Object entryServiceTarget;

    private Object originalQuestionnaireStorage;

    private Object editServiceTarget;

    private Object originalEditQuestionnaireStorage;

    private Program program;

    private ProgramSample programSample;

    private UUID storedAnswersUuid;

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement(DATASET_XML);
        jdbcTemplate.update("DELETE FROM clinlims.sample_requester WHERE sample_id = 1");

        entryServiceTarget = AopTestUtils.getUltimateTargetObject(samplePatientEntryService);
        originalQuestionnaireStorage = ReflectionTestUtils.getField(entryServiceTarget, "questionnaireStorageService");
        questionnaireStorage = Mockito.mock(QuestionnaireStorageService.class);
        ReflectionTestUtils.setField(entryServiceTarget, "questionnaireStorageService", questionnaireStorage);
        editServiceTarget = AopTestUtils.getUltimateTargetObject(sampleEditService);
        originalEditQuestionnaireStorage = ReflectionTestUtils.getField(editServiceTarget,
                "questionnaireStorageService");
        ReflectionTestUtils.setField(editServiceTarget, "questionnaireStorageService", questionnaireStorage);

        program = new Program();
        program.setCode("W1239");
        program.setProgramName("OGC1239 Screening Survey");
        program.setManuallyChanged(false);
        program.setSysUserId(SYS_USER_ID);
        programService.insert(program);

        storedAnswersUuid = UUID.randomUUID();
        programSample = new ProgramSample();
        programSample.setProgram(program);
        programSample.setSample(sampleService.getSampleByAccessionNumber(ACCESSION_NUMBER));
        programSample.setQuestionnaireResponseUuid(storedAnswersUuid);
        programSample.setSysUserId(SYS_USER_ID);
        programSampleService.insert(programSample);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(entryServiceTarget, "questionnaireStorageService", originalQuestionnaireStorage);
        ReflectionTestUtils.setField(editServiceTarget, "questionnaireStorageService",
                originalEditQuestionnaireStorage);
        jdbcTemplate.update("DELETE FROM clinlims.program_sample WHERE program_id = CAST(? AS numeric)",
                program.getId());
        jdbcTemplate.update("DELETE FROM clinlims.program WHERE id = CAST(? AS numeric)", program.getId());
    }

    private SampleEditForm modifyOrderForm() {
        SampleEditForm form = new SampleEditForm();
        form.setAccessionNumber(ACCESSION_NUMBER);
        SampleOrderItem sampleOrderItem = new SampleOrderItem();
        sampleOrderItem.setPriority(OrderPriority.ROUTINE);
        form.setSampleOrderItems(sampleOrderItem);
        form.setExistingTests(new ArrayList<>());
        form.setPossibleTests(new ArrayList<>());
        return form;
    }

    private static QuestionnaireResponse answering(String sourceOfSmear) {
        QuestionnaireResponse answers = new QuestionnaireResponse();
        answers.addItem().setLinkId(SOURCE_OF_SMEAR).setText("Source of Smear").addAnswer()
                .setValue(new StringType(sourceOfSmear));
        return answers;
    }

    @Test
    public void editSample_storesAChangedAnswerAsTheOrdersAnswers() {
        SampleEditForm form = modifyOrderForm();
        form.getSampleOrderItems().setProgramId(program.getId());
        form.getSampleOrderItems().setAdditionalQuestions(answering("Vault"));

        sampleEditService.editSample(form, new MockHttpServletRequest(), null, false, SYS_USER_ID);

        ArgumentCaptor<QuestionnaireResponse> stored = ArgumentCaptor.forClass(QuestionnaireResponse.class);
        verify(questionnaireStorage).storeQuestionnaireResponseLocally(stored.capture());
        assertEquals(storedAnswersUuid.toString(), stored.getValue().getIdElement().getIdPart());
        assertEquals("Vault", stored.getValue().getItemFirstRep().getAnswerFirstRep().getValueStringType().getValue());
        verify(questionnaireStorage).sendQuestionnaireResponseToFhirStoreAfterCommit(stored.getValue());

        Sample sample = sampleService.getSampleByAccessionNumber(ACCESSION_NUMBER);
        List<ProgramSample> programSamples = programSampleService.getAllMatching("sample.id", sample.getId());
        assertEquals(1, programSamples.size());
        assertEquals(programSample.getId(), programSamples.get(0).getId());
        assertEquals(storedAnswersUuid, programSamples.get(0).getQuestionnaireResponseUuid());
    }

    @Test
    public void editSample_withoutProgramAnswers_leavesTheStoredAnswersAlone() {
        sampleEditService.editSample(modifyOrderForm(), new MockHttpServletRequest(), null, false, SYS_USER_ID);

        verify(questionnaireStorage, never()).storeQuestionnaireResponseLocally(any());
        verify(questionnaireStorage, never()).sendQuestionnaireResponseToFhirStoreAfterCommit(any());
        Sample sample = sampleService.getSampleByAccessionNumber(ACCESSION_NUMBER);
        List<ProgramSample> programSamples = programSampleService.getAllMatching("sample.id", sample.getId());
        assertEquals(1, programSamples.size());
        assertEquals(storedAnswersUuid, programSamples.get(0).getQuestionnaireResponseUuid());
    }
}
