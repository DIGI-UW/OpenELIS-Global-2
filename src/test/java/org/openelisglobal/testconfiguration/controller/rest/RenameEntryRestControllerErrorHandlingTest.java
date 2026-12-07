package org.openelisglobal.testconfiguration.controller.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Collections;
import org.hibernate.HibernateException;
import org.hibernate.ObjectNotFoundException;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.exception.LIMSDuplicateRecordException;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.panel.service.PanelService;
import org.openelisglobal.panel.valueholder.Panel;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.openelisglobal.unitofmeasure.service.UnitOfMeasureService;
import org.openelisglobal.unitofmeasure.valueholder.UnitOfMeasure;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class RenameEntryRestControllerErrorHandlingTest {

    @Mock
    private LocalizationService localizationService;
    @Mock
    private TestService testService;
    @Mock
    private TypeOfSampleService typeOfSampleService;
    @Mock
    private PanelService panelService;
    @Mock
    private TestSectionService testSectionService;
    @Mock
    private UnitOfMeasureService unitOfMeasureService;
    @Mock
    private DisplayListService displayListService;

    @InjectMocks
    private TestRenameEntryRestController testRenameController;
    @InjectMocks
    private SampleTypeRenameEntryRestController sampleTypeRenameController;
    @InjectMocks
    private PanelRenameEntryRestController panelRenameController;
    @InjectMocks
    private TestSectionRenameEntryRestController testSectionRenameController;
    @InjectMocks
    private UomRenameEntryRestController uomRenameController;

    private DisplayListService previousDisplayListService;
    private MockMvc mockMvc;
    private MockHttpSession session;

    @Before
    public void setUp() {
        previousDisplayListService = (DisplayListService) ReflectionTestUtils.getField(DisplayListService.class,
                "instance");
        ReflectionTestUtils.setField(DisplayListService.class, "instance", displayListService);

        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(1);
        session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, usd);

        mockMvc = MockMvcBuilders.standaloneSetup(testRenameController, sampleTypeRenameController,
                panelRenameController, testSectionRenameController, uomRenameController).build();
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(DisplayListService.class, "instance", previousDisplayListService);
    }

    @Test
    public void testRename_unknownIdReturns404WithoutRefreshingCache() throws Exception {
        when(testService.get("999")).thenThrow(new ObjectNotFoundException("999", "Test"));

        mockMvc.perform(post("/rest/TestRenameEntry").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"testId\":\"999\",\"nameEnglish\":\"New\",\"nameFrench\":\"Nouveau\","
                        + "\"reportNameEnglish\":\"New\",\"reportNameFrench\":\"Nouveau\"}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.error").value("notFound"));

        verify(displayListService, never()).getFreshList(any());
    }

    @Test
    public void testRename_duplicateReturns409WithoutRefreshingCache() throws Exception {
        org.openelisglobal.test.valueholder.Test test = new org.openelisglobal.test.valueholder.Test();
        test.setLocalizedTestName(new Localization());
        test.setLocalizedReportingName(new Localization());
        when(testService.get("1")).thenReturn(test);
        doThrow(new LIMSDuplicateRecordException("duplicate")).when(localizationService).updateTestNames(any(), any());

        mockMvc.perform(post("/rest/TestRenameEntry").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"testId\":\"1\",\"nameEnglish\":\"Dup\",\"nameFrench\":\"Dup\","
                        + "\"reportNameEnglish\":\"Dup\",\"reportNameFrench\":\"Dup\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("duplicate"));

        verify(displayListService, never()).getFreshList(any());
    }

    @Test
    public void testRename_hibernateFailureReturns500WithoutRefreshingCache() throws Exception {
        org.openelisglobal.test.valueholder.Test test = new org.openelisglobal.test.valueholder.Test();
        test.setLocalizedTestName(new Localization());
        test.setLocalizedReportingName(new Localization());
        when(testService.get("1")).thenReturn(test);
        doThrow(new HibernateException("db error")).when(localizationService).updateTestNames(any(), any());

        mockMvc.perform(post("/rest/TestRenameEntry").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"testId\":\"1\",\"nameEnglish\":\"New\",\"nameFrench\":\"Nouveau\","
                        + "\"reportNameEnglish\":\"New\",\"reportNameFrench\":\"Nouveau\"}"))
                .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.error").value("saveFailed"));

        verify(displayListService, never()).getFreshList(any());
    }

    @Test
    public void testRename_successReturns200AndRefreshesCache() throws Exception {
        org.openelisglobal.test.valueholder.Test test = new org.openelisglobal.test.valueholder.Test();
        test.setLocalizedTestName(new Localization());
        test.setLocalizedReportingName(new Localization());
        when(testService.get("1")).thenReturn(test);

        mockMvc.perform(post("/rest/TestRenameEntry").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"testId\":\"1\",\"nameEnglish\":\"New\",\"nameFrench\":\"Nouveau\","
                        + "\"reportNameEnglish\":\"New\",\"reportNameFrench\":\"Nouveau\"}"))
                .andExpect(status().isOk());

        verify(localizationService).updateTestNames(any(), any());
        verify(displayListService).getFreshList(DisplayListService.ListType.ALL_TESTS);
        verify(displayListService).getFreshList(DisplayListService.ListType.ORDERABLE_TESTS);
    }

    @Test
    public void sampleTypeRename_unknownIdReturns404WithoutRefreshingCache() throws Exception {
        when(typeOfSampleService.getTypeOfSampleById("999")).thenReturn(null);

        mockMvc.perform(post("/rest/SampleTypeRenameEntry").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"sampleTypeId\":\"999\",\"nameEnglish\":\"Serum\",\"nameFrench\":\"Serum\"}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.error").value("notFound"));

        verify(displayListService, never()).getFreshList(any());
    }

    @Test
    public void sampleTypeRename_duplicateAndHibernateErrorsReturn409And500() throws Exception {
        TypeOfSample tos = new TypeOfSample();
        tos.setLocalization(new Localization());
        when(typeOfSampleService.getTypeOfSampleById("1")).thenReturn(tos);

        doThrow(new LIMSDuplicateRecordException("dup")).when(localizationService).update(any());
        mockMvc.perform(post("/rest/SampleTypeRenameEntry").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"sampleTypeId\":\"1\",\"nameEnglish\":\"Serum\",\"nameFrench\":\"Serum\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("duplicate"));

        doThrow(new HibernateException("db error")).when(localizationService).update(any());
        mockMvc.perform(post("/rest/SampleTypeRenameEntry").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"sampleTypeId\":\"1\",\"nameEnglish\":\"Serum\",\"nameFrench\":\"Serum\"}"))
                .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.error").value("saveFailed"));

        verify(displayListService, never()).getFreshList(any());
    }

    @Test
    public void sampleTypeRename_successReturns200AndRefreshesCache() throws Exception {
        TypeOfSample tos = new TypeOfSample();
        tos.setLocalization(new Localization());
        when(typeOfSampleService.getTypeOfSampleById("1")).thenReturn(tos);
        when(displayListService.getList(DisplayListService.ListType.SAMPLE_TYPE_ACTIVE))
                .thenReturn(Collections.emptyList());

        mockMvc.perform(post("/rest/SampleTypeRenameEntry").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"sampleTypeId\":\"1\",\"nameEnglish\":\"Serum\",\"nameFrench\":\"Serum\"}"))
                .andExpect(status().isOk());

        verify(localizationService).update(any());
        verify(displayListService).getFreshList(DisplayListService.ListType.SAMPLE_TYPE_ACTIVE);
    }

    @Test
    public void panelRename_unknownIdReturns404WithoutRefreshingCache() throws Exception {
        when(panelService.getPanelById("999")).thenReturn(null);

        mockMvc.perform(post("/rest/PanelRenameEntry").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"panelId\":\"999\",\"nameEnglish\":\"Chemistry\",\"nameFrench\":\"Chimie\"}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.error").value("notFound"));

        verify(displayListService, never()).getFreshList(any());
    }

    @Test
    public void panelRename_duplicateAndHibernateErrorsReturn409And500() throws Exception {
        Panel panel = new Panel();
        panel.setLocalization(new Localization());
        when(panelService.getPanelById("1")).thenReturn(panel);

        doThrow(new LIMSDuplicateRecordException("dup")).when(localizationService).update(any());
        mockMvc.perform(post("/rest/PanelRenameEntry").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"panelId\":\"1\",\"nameEnglish\":\"Chemistry\",\"nameFrench\":\"Chimie\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("duplicate"));

        doThrow(new HibernateException("db error")).when(localizationService).update(any());
        mockMvc.perform(post("/rest/PanelRenameEntry").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"panelId\":\"1\",\"nameEnglish\":\"Chemistry\",\"nameFrench\":\"Chimie\"}"))
                .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.error").value("saveFailed"));

        verify(displayListService, never()).getFreshList(any());
    }

    @Test
    public void panelRename_successReturns200AndRefreshesCache() throws Exception {
        Panel panel = new Panel();
        panel.setLocalization(new Localization());
        when(panelService.getPanelById("1")).thenReturn(panel);

        mockMvc.perform(post("/rest/PanelRenameEntry").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"panelId\":\"1\",\"nameEnglish\":\"Chemistry\",\"nameFrench\":\"Chimie\"}"))
                .andExpect(status().isOk());

        verify(localizationService).update(any());
        verify(displayListService).getFreshList(DisplayListService.ListType.PANELS);
    }

    @Test
    public void testSectionRename_unknownIdReturns404WithoutRefreshingCache() throws Exception {
        when(testSectionService.getTestSectionById("999")).thenReturn(null);

        mockMvc.perform(post("/rest/TestSectionRenameEntry").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"testSectionId\":\"999\",\"nameEnglish\":\"Hematology\",\"nameFrench\":\"Hematologie\"}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.error").value("notFound"));

        verify(displayListService, never()).getFreshList(any());
    }

    @Test
    public void testSectionRename_duplicateAndHibernateErrorsReturn409And500() throws Exception {
        TestSection section = new TestSection();
        section.setLocalization(new Localization());
        when(testSectionService.getTestSectionById("1")).thenReturn(section);

        doThrow(new LIMSDuplicateRecordException("dup")).when(localizationService).update(any());
        mockMvc.perform(post("/rest/TestSectionRenameEntry").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"testSectionId\":\"1\",\"nameEnglish\":\"Hematology\",\"nameFrench\":\"Hematologie\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("duplicate"));

        doThrow(new HibernateException("db error")).when(localizationService).update(any());
        mockMvc.perform(post("/rest/TestSectionRenameEntry").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"testSectionId\":\"1\",\"nameEnglish\":\"Hematology\",\"nameFrench\":\"Hematologie\"}"))
                .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.error").value("saveFailed"));

        verify(displayListService, never()).getFreshList(any());
    }

    @Test
    public void testSectionRename_successReturns200AndRefreshesCache() throws Exception {
        TestSection section = new TestSection();
        section.setLocalization(new Localization());
        when(testSectionService.getTestSectionById("1")).thenReturn(section);

        mockMvc.perform(post("/rest/TestSectionRenameEntry").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"testSectionId\":\"1\",\"nameEnglish\":\"Hematology\",\"nameFrench\":\"Hematologie\"}"))
                .andExpect(status().isOk());

        verify(localizationService).update(any());
        verify(displayListService).getFreshList(DisplayListService.ListType.TEST_SECTION_ACTIVE);
    }

    @Test
    public void uomRename_unknownIdReturns404WithoutRefreshingCache() throws Exception {
        when(unitOfMeasureService.getUnitOfMeasureById("999")).thenReturn(null);

        mockMvc.perform(post("/rest/UomRenameEntry").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"uomId\":\"999\",\"nameEnglish\":\"mg/dL\"}")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("notFound"));

        verify(displayListService, never()).getFreshList(any());
    }

    @Test
    public void uomRename_duplicateAndHibernateErrorsReturn409And500() throws Exception {
        UnitOfMeasure uom = new UnitOfMeasure();
        when(unitOfMeasureService.getUnitOfMeasureById("1")).thenReturn(uom);

        doThrow(new LIMSDuplicateRecordException("dup")).when(unitOfMeasureService).update(any());
        mockMvc.perform(post("/rest/UomRenameEntry").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"uomId\":\"1\",\"nameEnglish\":\"mg/dL\"}")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("duplicate"));

        doThrow(new HibernateException("db error")).when(unitOfMeasureService).update(any());
        mockMvc.perform(post("/rest/UomRenameEntry").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"uomId\":\"1\",\"nameEnglish\":\"mg/dL\"}")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("saveFailed"));

        verify(displayListService, never()).getFreshList(any());
    }

    @Test
    public void uomRename_successReturns200AndRefreshesCache() throws Exception {
        UnitOfMeasure uom = new UnitOfMeasure();
        when(unitOfMeasureService.getUnitOfMeasureById("1")).thenReturn(uom);

        mockMvc.perform(post("/rest/UomRenameEntry").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"uomId\":\"1\",\"nameEnglish\":\"mg/dL\"}")).andExpect(status().isOk());

        verify(unitOfMeasureService).update(any());
        verify(displayListService).getFreshList(DisplayListService.ListType.UNIT_OF_MEASURE);
    }
}
