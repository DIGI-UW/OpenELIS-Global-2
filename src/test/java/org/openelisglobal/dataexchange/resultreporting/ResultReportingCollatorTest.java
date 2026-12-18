package org.openelisglobal.dataexchange.resultreporting;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Collections;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.dataexchange.resultreporting.beans.TestResultsXmit;
import org.openelisglobal.note.service.NoteService;
import org.openelisglobal.patientidentity.service.PatientIdentityService;
import org.openelisglobal.patientidentity.valueholder.PatientIdentity;
import org.openelisglobal.patientidentitytype.service.PatientIdentityTypeService;
import org.openelisglobal.patientidentitytype.valueholder.PatientIdentityType;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.typeoftestresult.service.TypeOfTestResultService;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

public class ResultReportingCollatorTest {

    private static final String GUID_TYPE_ID = "1";
    private static final String ST_TYPE_ID = "2";

    private Object originalFactory;
    private PatientIdentityService patientIdentityService;
    private ResultReportingCollator collator;

    @Before
    public void setUp() {
        originalFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");

        AutowireCapableBeanFactory factory = mock(AutowireCapableBeanFactory.class);
        patientIdentityService = mock(PatientIdentityService.class);
        PatientIdentityTypeService patientIdentityTypeService = mock(PatientIdentityTypeService.class);
        TypeOfTestResultService typeOfTestResultService = mock(TypeOfTestResultService.class);
        SampleHumanService sampleHumanService = mock(SampleHumanService.class);
        NoteService noteService = mock(NoteService.class);
        IStatusService statusService = mock(IStatusService.class);

        PatientIdentityType guidType = new PatientIdentityType();
        guidType.setId(GUID_TYPE_ID);
        PatientIdentityType stType = new PatientIdentityType();
        stType.setId(ST_TYPE_ID);

        when(patientIdentityTypeService.getNamedIdentityType("GUID")).thenReturn(guidType);
        when(patientIdentityTypeService.getNamedIdentityType("ST")).thenReturn(stType);
        when(typeOfTestResultService.getAll()).thenReturn(Collections.emptyList());
        when(statusService.getStatusID(AnalysisStatus.Finalized)).thenReturn("6");

        when(factory.getBean(PatientIdentityService.class)).thenReturn(patientIdentityService);
        when(factory.getBean(PatientIdentityTypeService.class)).thenReturn(patientIdentityTypeService);
        when(factory.getBean(TypeOfTestResultService.class)).thenReturn(typeOfTestResultService);
        when(factory.getBean(SampleHumanService.class)).thenReturn(sampleHumanService);
        when(factory.getBean(NoteService.class)).thenReturn(noteService);
        when(factory.getBean(IStatusService.class)).thenReturn(statusService);

        ReflectionTestUtils.setField(SpringContext.class, "factory", factory);
        collator = new ResultReportingCollator();
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", originalFactory);
    }

    @Test
    public void getResultsWrapperForPatient_setsPatientGuidWhenPreferStNumberFallsBackToGuid() {
        when(patientIdentityService.getPatitentIdentityForPatientAndType("pat-1", ST_TYPE_ID)).thenReturn(null);
        when(patientIdentityService.getPatitentIdentityForPatientAndType("pat-1", GUID_TYPE_ID))
                .thenReturn(identity("GUID-123"));

        TestResultsXmit first = collator.getResultsWrapperForPatient("pat-1", true);
        TestResultsXmit second = collator.getResultsWrapperForPatient("pat-1", true);

        assertEquals("GUID-123", first.getPatientGUID());
        assertNull(first.getPatientSTID());
        assertEquals("GUID-123", second.getPatientGUID());
        assertNull(second.getPatientSTID());
    }

    @Test
    public void getResultsWrapperForPatient_setsPatientStIdWhenStNumberExists() {
        when(patientIdentityService.getPatitentIdentityForPatientAndType("pat-2", ST_TYPE_ID))
                .thenReturn(identity("ST-456"));

        TestResultsXmit first = collator.getResultsWrapperForPatient("pat-2", true);
        TestResultsXmit second = collator.getResultsWrapperForPatient("pat-2", true);

        assertEquals("ST-456", first.getPatientSTID());
        assertNull(first.getPatientGUID());
        assertEquals("ST-456", second.getPatientSTID());
        assertNull(second.getPatientGUID());
    }

    @Test
    public void getResultsWrapperForPatient_setsPatientGuidWhenStNumberIsNotPreferred() {
        when(patientIdentityService.getPatitentIdentityForPatientAndType("pat-3", GUID_TYPE_ID))
                .thenReturn(identity("GUID-789"));

        TestResultsXmit wrapper = collator.getResultsWrapperForPatient("pat-3", false);

        assertEquals("GUID-789", wrapper.getPatientGUID());
        assertNull(wrapper.getPatientSTID());
    }

    private PatientIdentity identity(String value) {
        PatientIdentity identity = new PatientIdentity();
        identity.setIdentityData(value);
        return identity;
    }
}
