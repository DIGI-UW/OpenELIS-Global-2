package org.openelisglobal.genericsample.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.hibernate.ObjectNotFoundException;
import org.hl7.fhir.r4.model.Questionnaire;
import org.hl7.fhir.r4.model.Questionnaire.QuestionnaireItemType;
import org.hl7.fhir.r4.model.QuestionnaireResponse;
import org.hl7.fhir.r4.model.QuestionnaireResponse.QuestionnaireResponseStatus;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.provider.validation.IAccessionNumberGenerator;
import org.openelisglobal.genericsample.form.GenericSampleOrderForm;
import org.openelisglobal.notebook.service.NoteBookSampleService;
import org.openelisglobal.notebook.valueholder.NoteBookSample;
import org.openelisglobal.program.service.ProgramSampleService;
import org.openelisglobal.program.valueholder.ProgramSample;
import org.openelisglobal.questionnaire.service.QuestionnaireStorageService;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * The program and notebook path of GenericSampleOrderService: when the form
 * carries a FHIR questionnaire and its answers, the order is linked to a
 * program (or a notebook) and a QuestionnaireResponse is stored for it.
 */
public class GenericSampleOrderProgramNotebookTest extends BaseWebContextSensitiveTest {

    private static final String QUESTIONNAIRE_ID = "generic-order-questionnaire";
    private static final String PROGRAM_NAME = "Test Program Seven";

    @Autowired
    private GenericSampleOrderService genericSampleOrderService;

    @Autowired
    private SampleService sampleService;

    @Autowired
    private SampleItemService sampleItemService;

    @Autowired
    private ProgramSampleService programSampleService;

    @Autowired
    private NoteBookSampleService noteBookSampleService;

    @Autowired
    private QuestionnaireStorageService questionnaireStorageService;

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement("testdata/test-generic-sample-order.xml");
        executeDataSetWithStateManagement("testdata/test-generic-sample-order-program-notebook.xml");
        resyncSequence("sample_seq", "sample");
        resyncSequence("sample_item_seq", "sample_item");

        AtomicInteger counter = new AtomicInteger(1);
        String twoDigitYear = String.valueOf(java.time.Year.now().getValue() % 100);
        IAccessionNumberGenerator generator = mock(IAccessionNumberGenerator.class);
        when(generator.getNextAccessionNumber(any(), anyBoolean()))
                .thenAnswer(inv -> twoDigitYear + String.format("%06d", counter.getAndIncrement()));
        when(generator.getNextAvailableAccessionNumber(any(), anyBoolean()))
                .thenAnswer(inv -> twoDigitYear + String.format("%06d", counter.getAndIncrement()));
        ReflectionTestUtils.setField(genericSampleOrderService, "accessionNumberGenerator", generator);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(genericSampleOrderService, "accessionNumberGenerator", null);
    }

    @Test
    public void saveGenericSampleOrder_withQuestionnaireAnswers_linksTheSampleToProgramSevenAndStoresTheResponse()
            throws Exception {
        GenericSampleOrderForm form = buildForm("ACC-PROG-001", "1");
        withAnswers(form, null);

        Map<String, Object> result = genericSampleOrderService.saveGenericSampleOrderInternal(form, TEST_SYS_USER_ID);

        assertEquals(Boolean.TRUE, result.get("success"));
        Sample sample = sampleService.getSampleByAccessionNumber("ACC-PROG-001");
        ProgramSample programSample = programSampleService.getProgrammeSampleBySample(Integer.valueOf(sample.getId()),
                PROGRAM_NAME);
        assertEquals("7", programSample.getProgram().getId());
        assertEquals(sample.getId(), programSample.getSample().getId());

        QuestionnaireResponse stored = questionnaireStorageService
                .getQuestionnaireResponse(programSample.getQuestionnaireResponseUuid()).orElseThrow(
                        () -> new AssertionError("The program sample should point at a stored QuestionnaireResponse"));
        assertEquals(QuestionnaireResponseStatus.COMPLETED, stored.getStatus());
        assertEquals("Questionnaire/" + QUESTIONNAIRE_ID, stored.getQuestionnaire());
        assertEquals(1, stored.getItem().size());
        assertEquals("reason", stored.getItem().get(0).getLinkId());
        assertEquals("Routine screening", stored.getItem().get(0).getAnswerFirstRep().getValueStringType().getValue());
    }

    @Test
    public void saveGenericSampleOrder_withNoQuestionnaireAnswers_createsNoProgramOrNotebookLink() throws Exception {
        GenericSampleOrderForm form = buildForm("ACC-PROG-NONE-001", "1");
        form.setFhirQuestionnaire(questionnaire());
        form.setNotebookId(7001);

        Map<String, Object> result = genericSampleOrderService.saveGenericSampleOrderInternal(form, TEST_SYS_USER_ID);

        assertEquals(Boolean.TRUE, result.get("success"));
        Sample sample = sampleService.getSampleByAccessionNumber("ACC-PROG-NONE-001");
        assertNull(programSampleService.getProgrammeSampleBySample(Integer.valueOf(sample.getId()), PROGRAM_NAME));
        assertTrue(noteBookSampleService.getNotebookSamplesBySampleItemId(firstItemId(sample)).isEmpty());
    }

    @Test
    public void saveGenericSampleOrder_withANotebook_linksTheSampleItemToTheNotebookInsteadOfAProgram()
            throws Exception {
        GenericSampleOrderForm form = buildForm("ACC-NB-001", "1");
        withAnswers(form, 7001);

        Map<String, Object> result = genericSampleOrderService.saveGenericSampleOrderInternal(form, TEST_SYS_USER_ID);

        assertEquals(Boolean.TRUE, result.get("success"));
        Sample sample = sampleService.getSampleByAccessionNumber("ACC-NB-001");
        List<NoteBookSample> links = noteBookSampleService.getNotebookSamplesBySampleItemId(firstItemId(sample));
        assertEquals(1, links.size());
        assertEquals(Integer.valueOf(7001), links.get(0).getNotebook().getId());
        assertEquals(String.valueOf(firstItemId(sample)), links.get(0).getSampleItem().getId());
        assertNull("A notebook order must not also be linked to a program",
                programSampleService.getProgrammeSampleBySample(Integer.valueOf(sample.getId()), PROGRAM_NAME));

        UUID responseUuid = links.get(0).getQuestionnaireResponseUuid();
        QuestionnaireResponse stored = questionnaireStorageService.getQuestionnaireResponse(responseUuid)
                .orElseThrow(() -> new AssertionError("The notebook link should point at a stored response"));
        assertEquals(QuestionnaireResponseStatus.COMPLETED, stored.getStatus());
        assertEquals("Routine screening", stored.getItem().get(0).getAnswerFirstRep().getValueStringType().getValue());
    }

    @Test
    public void saveGenericSampleOrder_withANotebookButNoSampleType_fallsBackToTheProgramLink() throws Exception {
        GenericSampleOrderForm form = buildForm("ACC-NB-NOITEM-001", null);
        withAnswers(form, 7001);

        Map<String, Object> result = genericSampleOrderService.saveGenericSampleOrderInternal(form, TEST_SYS_USER_ID);

        assertEquals(Boolean.TRUE, result.get("success"));
        Sample sample = sampleService.getSampleByAccessionNumber("ACC-NB-NOITEM-001");
        assertEquals("With no sample item there is nothing to link to the notebook, so the program link is used", "7",
                programSampleService.getProgrammeSampleBySample(Integer.valueOf(sample.getId()), PROGRAM_NAME)
                        .getProgram().getId());
        assertTrue(sampleItemService.getSampleItemsBySampleId(sample.getId()).isEmpty());
    }

    @Test
    public void saveGenericSampleOrder_withAnUnknownNotebook_refusesTheOrderAndSavesNoSample() throws Exception {
        GenericSampleOrderForm form = buildForm("ACC-NB-MISSING-001", "1");
        withAnswers(form, 99999);

        try {
            genericSampleOrderService.saveGenericSampleOrderInternal(form, TEST_SYS_USER_ID);
            fail("An unknown notebook should refuse the order");
        } catch (ObjectNotFoundException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("NoteBook#99999"));
        }

        assertNull("The refused order must not leave a sample behind",
                sampleService.getSampleByAccessionNumber("ACC-NB-MISSING-001"));
    }

    @Test
    public void saveGenericSampleOrder_withoutProgramSeven_refusesTheOrderAndSavesNoSample() throws Exception {
        cleanRowsInCurrentConnection(new String[] { "program" });
        GenericSampleOrderForm form = buildForm("ACC-PROG-MISSING-001", "1");
        withAnswers(form, null);

        try {
            genericSampleOrderService.saveGenericSampleOrderInternal(form, TEST_SYS_USER_ID);
            fail("Without program 7 the order should be refused");
        } catch (ObjectNotFoundException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("Program#7"));
        }

        assertNull("The refused order must not leave a sample behind",
                sampleService.getSampleByAccessionNumber("ACC-PROG-MISSING-001"));
    }

    private Integer firstItemId(Sample sample) {
        List<SampleItem> items = sampleItemService.getSampleItemsBySampleId(sample.getId());
        assertEquals("Exactly one sample item expected", 1, items.size());
        return Integer.valueOf(items.get(0).getId());
    }

    private Questionnaire questionnaire() {
        Questionnaire questionnaire = new Questionnaire();
        questionnaire.setId(QUESTIONNAIRE_ID);
        questionnaire.addItem().setLinkId("reason").setText("Reason for the order")
                .setType(QuestionnaireItemType.STRING);
        return questionnaire;
    }

    private void withAnswers(GenericSampleOrderForm form, Integer notebookId) {
        Map<String, Object> answers = new HashMap<>();
        answers.put("reason", "Routine screening");
        form.setFhirQuestionnaire(questionnaire());
        form.setFhirResponses(answers);
        form.setNotebookId(notebookId);
    }

    private GenericSampleOrderForm buildForm(String labNo, String sampleTypeId) {
        GenericSampleOrderForm form = new GenericSampleOrderForm();
        GenericSampleOrderForm.DefaultFields fields = new GenericSampleOrderForm.DefaultFields();
        fields.setLabNo(labNo);
        fields.setSampleTypeId(sampleTypeId);
        fields.setNumOrderLabels(1);
        fields.setNumSpecimenLabels(1);
        form.setDefaultFields(fields);
        return form;
    }
}
