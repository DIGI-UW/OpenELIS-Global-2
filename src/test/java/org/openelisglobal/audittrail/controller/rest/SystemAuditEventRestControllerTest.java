package org.openelisglobal.audittrail.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.hibernate.ObjectNotFoundException;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.audittrail.service.AuditEntitySnapshotService;
import org.openelisglobal.audittrail.valueholder.History;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.common.util.PdfExportSupport;
import org.openelisglobal.history.service.HistoryService;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.person.valueholder.Person;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.openelisglobal.testsupport.PdfText;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class SystemAuditEventRestControllerTest {

    private static final String PATIENT_TABLE_ID = "10";
    private static final String PERSON_TABLE_ID = "20";
    private static final String DICTIONARY_TABLE_ID = "30";

    @Mock
    private HistoryService historyService;

    @Mock
    private SystemUserService systemUserService;

    @Mock
    private PatientService patientService;

    @Mock
    private AuditEntitySnapshotService snapshotService;

    @Mock
    private AutowireCapableBeanFactory beanFactory;

    @Mock
    private DefaultConfigurationProperties configurationProperties;

    @InjectMocks
    private SystemAuditEventRestController controller;

    private MockMvc mockMvc;
    private Object previousFactory;
    private Object previousMessageUtil;

    @Before
    public void setUp() {
        previousFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        previousMessageUtil = ReflectionTestUtils.getField(MessageUtil.class, "instance");

        Map<String, String> refTables = new LinkedHashMap<>();
        refTables.put("PATIENT", PATIENT_TABLE_ID);
        refTables.put("PERSON", PERSON_TABLE_ID);
        refTables.put("DICTIONARY", DICTIONARY_TABLE_ID);
        when(historyService.getSystemAuditReferenceTableIds()).thenReturn(refTables);
        ReflectionTestUtils.invokeMethod(controller, "initRefTableCache");

        StaticMessageSource messages = new StaticMessageSource();
        for (Locale locale : List.of(Locale.ENGLISH, LocaleContextHolder.getLocale())) {
            messages.addMessage("auditTrail.activity.insert", locale, "Insert");
            messages.addMessage("auditTrail.activity.update", locale, "Update");
            messages.addMessage("auditTrail.activity.delete", locale, "Delete");
            messages.addMessage("auditTrail.export.title.systemAuditEvents", locale, "System Audit Events");
            messages.addMessage("auditTrail.export.header.timestamp", locale, "Timestamp");
            messages.addMessage("auditTrail.export.header.user", locale, "User");
            messages.addMessage("auditTrail.export.header.entityType", locale, "Entity Type");
            messages.addMessage("auditTrail.export.header.entityId", locale, "Entity ID");
            messages.addMessage("auditTrail.export.header.action", locale, "Action");
            messages.addMessage("auditTrail.export.header.oldValue", locale, "Old Value");
            messages.addMessage("auditTrail.export.header.newValue", locale, "New Value");
        }
        MessageUtil.setMessageSource(messages);

        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
        ReflectionTestUtils.setField(MessageUtil.class, "instance", previousMessageUtil);
    }

    private void enablePdfSupportMocks() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", beanFactory);
        when(beanFactory.getBean(DefaultConfigurationProperties.class)).thenReturn(configurationProperties);
    }

    private Patient buildPatient(String patientId, String personId) {
        Patient patient = new Patient();
        patient.setId(patientId);
        patient.setGender("F");
        if (personId != null) {
            Person person = new Person();
            person.setId(personId);
            person.setFirstName("Ada");
            person.setLastName("Lovelace");
            patient.setPerson(person);
        }
        return patient;
    }

    private History buildHistory(String id, String tableId, String refId, String activity, String field,
            String oldValue) {
        History history = new History();
        history.setId(id);
        history.setReferenceTable(tableId);
        history.setReferenceId(refId);
        history.setSysUserId("1");
        history.setActivity(activity);
        history.setTimestamp(Timestamp.from(Instant.parse("2026-06-01T12:00:00Z")));
        history.setChanges(("<" + field + ">" + oldValue + "</" + field + ">").getBytes(StandardCharsets.UTF_8));
        return history;
    }

    private SystemUser buildUser(String firstName, String lastName) {
        SystemUser user = new SystemUser();
        user.setFirstName(firstName);
        user.setLastName(lastName);
        return user;
    }

    @Test
    public void getSystemAuditEvents_patientScopedBeyond10k_usesDbPaginationAndSinglePatientLookup() throws Exception {
        Patient patient = buildPatient("42", "108");
        when(patientService.get("42")).thenReturn(patient);
        when(systemUserService.getUserById("1")).thenReturn(buildUser("Admin", "User"));

        Map<String, String> expectedTargets = new LinkedHashMap<>();
        expectedTargets.put(PATIENT_TABLE_ID, "42");
        expectedTargets.put(PERSON_TABLE_ID, "108");

        List<History> pageTwoEvents = List.of(buildHistory("502", PATIENT_TABLE_ID, "42", "U", "gender", "M"),
                buildHistory("501", PERSON_TABLE_ID, "108", "U", "firstName", "Grace"));
        when(historyService.getSystemEventHistory(isNull(), isNull(), isNull(), eq(expectedTargets), isNull(), isNull(),
                eq(2), eq(25))).thenReturn(pageTwoEvents);
        when(historyService.getSystemEventHistoryCount(isNull(), isNull(), isNull(), eq(expectedTargets), isNull(),
                isNull())).thenReturn(15000L);

        mockMvc.perform(get("/rest/systemAuditEvents").param("patientId", "42").param("entityType", "PATIENT")
                .param("page", "2").param("pageSize", "25").accept(MediaType.APPLICATION_JSON_VALUE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.pageSize").value(25))
                .andExpect(jsonPath("$.totalItems").value(15000))
                .andExpect(jsonPath("$.totalPages").value(600))
                .andExpect(jsonPath("$.events.length()").value(2))
                .andExpect(jsonPath("$.events[0].id").value("502"))
                .andExpect(jsonPath("$.events[0].entityType").value("PATIENT"))
                .andExpect(jsonPath("$.events[0].entityId").value("42"))
                .andExpect(jsonPath("$.events[0].action").value("Update"))
                .andExpect(jsonPath("$.events[0].user").value("Admin User"))
                .andExpect(jsonPath("$.events[0].changes.gender.old").value("M"))
                .andExpect(jsonPath("$.events[0].changes.gender.new").value("F"))
                .andExpect(jsonPath("$.events[1].id").value("501"))
                .andExpect(jsonPath("$.events[1].entityType").value("PERSON"))
                .andExpect(jsonPath("$.events[1].entityId").value("108"))
                .andExpect(jsonPath("$.events[1].changes.firstName.old").value("Grace"))
                .andExpect(jsonPath("$.events[1].changes.firstName.new").value("Ada"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> targetsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(historyService).getSystemEventHistory(isNull(), isNull(), isNull(), targetsCaptor.capture(), isNull(),
                isNull(), eq(2), eq(25));
        assertEquals(List.of(PATIENT_TABLE_ID, PERSON_TABLE_ID), List.copyOf(targetsCaptor.getValue().keySet()));

        verify(patientService, times(1)).get("42");
        verify(historyService, never()).getSystemEventHistory(any(), any(), any(), anyList(), any(), any(), any(),
                anyInt(), anyInt());
        verify(historyService, never()).getSystemEventHistoryCount(any(), any(), any(), anyList(), any(), any(), any());
    }

    @Test
    public void getSystemAuditEvents_patientNotFound_preservesPatientTargetFallback() throws Exception {
        when(patientService.get("77")).thenThrow(new ObjectNotFoundException("77", Patient.class.getName()));
        when(systemUserService.getUserById("1")).thenReturn(buildUser("Audit", "User"));
        when(snapshotService.loadFieldValues(eq("PATIENT"), eq("77"), anySet()))
                .thenReturn(new HashMap<>(Map.of("gender", "F")));

        Map<String, String> expectedTargets = Collections.singletonMap(PATIENT_TABLE_ID, "77");
        when(historyService.getSystemEventHistory(isNull(), isNull(), isNull(), eq(expectedTargets), isNull(), isNull(),
                eq(1), eq(30))).thenReturn(List.of(buildHistory("601", PATIENT_TABLE_ID, "77", "U", "gender", "M")));
        when(historyService.getSystemEventHistoryCount(isNull(), isNull(), isNull(), eq(expectedTargets), isNull(),
                isNull())).thenReturn(1L);

        mockMvc.perform(get("/rest/systemAuditEvents").param("patientId", "77")
                .accept(MediaType.APPLICATION_JSON_VALUE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(1))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.events.length()").value(1))
                .andExpect(jsonPath("$.events[0].entityType").value("PATIENT"))
                .andExpect(jsonPath("$.events[0].entityId").value("77"))
                .andExpect(jsonPath("$.events[0].changes.gender.old").value("M"))
                .andExpect(jsonPath("$.events[0].changes.gender.new").value("F"));

        verify(patientService, times(1)).get("77");
    }

    @Test
    public void getSystemAuditEvents_patientWithoutPerson_queriesPatientTargetOnly() throws Exception {
        Patient patientWithoutPerson = buildPatient("88", null);
        when(patientService.get("88")).thenReturn(patientWithoutPerson);
        when(systemUserService.getUserById("1")).thenReturn(buildUser("Audit", "User"));

        Map<String, String> expectedTargets = Collections.singletonMap(PATIENT_TABLE_ID, "88");
        when(historyService.getSystemEventHistory(isNull(), isNull(), isNull(), eq(expectedTargets), isNull(), isNull(),
                eq(1), eq(30))).thenReturn(List.of(buildHistory("701", PATIENT_TABLE_ID, "88", "U", "gender", "M")));
        when(historyService.getSystemEventHistoryCount(isNull(), isNull(), isNull(), eq(expectedTargets), isNull(),
                isNull())).thenReturn(1L);

        mockMvc.perform(get("/rest/systemAuditEvents").param("patientId", "88")
                .accept(MediaType.APPLICATION_JSON_VALUE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(1))
                .andExpect(jsonPath("$.events.length()").value(1))
                .andExpect(jsonPath("$.events[0].changes.gender.new").value("F"));

        verify(patientService, times(1)).get("88");
    }

    @Test
    public void getSystemAuditEvents_invalidPatientId_shortCircuitsWithoutDbOrUnscopedFallback() throws Exception {
        mockMvc.perform(get("/rest/systemAuditEvents").param("patientId", "not-a-number")
                .accept(MediaType.APPLICATION_JSON_VALUE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.pageSize").value(30))
                .andExpect(jsonPath("$.totalItems").value(0))
                .andExpect(jsonPath("$.totalPages").value(0))
                .andExpect(jsonPath("$.events.length()").value(0));

        verify(patientService, never()).get(anyString());
        verify(historyService, never()).getSystemEventHistory(any(), any(), any(), anyMap(), any(), any(), anyInt(),
                anyInt());
        verify(historyService, never()).getSystemEventHistoryCount(any(), any(), any(), anyMap(), any(), any());
        verify(historyService, never()).getSystemEventHistory(any(), any(), any(), anyList(), any(), any(), any(),
                anyInt(), anyInt());
        verify(historyService, never()).getSystemEventHistoryCount(any(), any(), any(), anyList(), any(), any(), any());
    }

    @Test
    public void getSystemAuditEvents_whitespaceOrOverflowPatientId_shortCircuitsWithoutDbOrUnscopedFallback()
            throws Exception {
        for (String badId : List.of("   ", "999999999999999")) {
            mockMvc.perform(get("/rest/systemAuditEvents").param("patientId", badId)
                    .accept(MediaType.APPLICATION_JSON_VALUE))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalItems").value(0))
                    .andExpect(jsonPath("$.totalPages").value(0))
                    .andExpect(jsonPath("$.events.length()").value(0));
        }

        verify(patientService, never()).get(anyString());
        verify(historyService, never()).getSystemEventHistory(any(), any(), any(), anyMap(), any(), any(), anyInt(),
                anyInt());
        verify(historyService, never()).getSystemEventHistoryCount(any(), any(), any(), anyMap(), any(), any());
        verify(historyService, never()).getSystemEventHistory(any(), any(), any(), anyList(), any(), any(), any(),
                anyInt(), anyInt());
    }

    @Test
    public void getSystemAuditEvents_targetsEmptyWhenRefTablesMissing_shortCircuitsWithoutQuery() throws Exception {
        when(historyService.getSystemAuditReferenceTableIds())
                .thenReturn(Collections.singletonMap("DICTIONARY", DICTIONARY_TABLE_ID));
        ReflectionTestUtils.invokeMethod(controller, "initRefTableCache");
        when(patientService.get("42")).thenReturn(buildPatient("42", "108"));

        mockMvc.perform(get("/rest/systemAuditEvents").param("patientId", "42")
                .accept(MediaType.APPLICATION_JSON_VALUE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(0))
                .andExpect(jsonPath("$.totalPages").value(0))
                .andExpect(jsonPath("$.events.length()").value(0));

        verify(patientService, times(1)).get("42");
        verify(historyService, never()).getSystemEventHistory(any(), any(), any(), anyMap(), any(), any(), anyInt(),
                anyInt());
        verify(historyService, never()).getSystemEventHistoryCount(any(), any(), any(), anyMap(), any(), any());
        verify(historyService, never()).getSystemEventHistory(any(), any(), any(), anyList(), any(), any(), any(),
                anyInt(), anyInt());
    }

    @Test
    public void exportCsv_patientScoped_resolvesPatientOnceAndCapsAtMaxExportRows() throws Exception {
        Patient patient = buildPatient("42", "108");
        when(patientService.get("42")).thenReturn(patient);
        when(systemUserService.getUserById("1")).thenReturn(buildUser("Admin", "User"));

        Map<String, String> expectedTargets = new LinkedHashMap<>();
        expectedTargets.put(PATIENT_TABLE_ID, "42");
        expectedTargets.put(PERSON_TABLE_ID, "108");
        when(historyService.getSystemEventHistory(isNull(), isNull(), isNull(), eq(expectedTargets), isNull(), isNull(),
                eq(1), eq(PdfExportSupport.MAX_EXPORT_ROWS)))
                .thenReturn(List.of(buildHistory("502", PATIENT_TABLE_ID, "42", "U", "gender", "M"),
                        buildHistory("501", PERSON_TABLE_ID, "108", "U", "firstName", "Grace")));

        MockHttpServletResponse response = mockMvc.perform(get("/rest/systemAuditEvents/export").param("patientId", "42"))
                .andExpect(status().isOk()).andReturn().getResponse();

        assertEquals("text/csv", response.getContentType());
        String csv = response.getContentAsString();
        assertTrue(csv, csv.contains("Timestamp,User,Entity Type,Entity ID,Action,Old Value,New Value"));
        assertTrue(csv, csv.contains("Admin User,PATIENT,42,Update,gender: M,gender: F"));
        assertTrue(csv, csv.contains("Admin User,PERSON,108,Update,firstName: Grace,firstName: Ada"));

        verify(patientService, times(1)).get("42");
        verify(historyService).getSystemEventHistory(isNull(), isNull(), isNull(), eq(expectedTargets), isNull(),
                isNull(), eq(1), eq(PdfExportSupport.MAX_EXPORT_ROWS));
        verify(historyService, never()).getSystemEventHistory(any(), any(), any(), anyList(), any(), any(), any(),
                anyInt(), anyInt());
    }

    @Test
    public void exportCsv_invalidAndOverflowPatientId_writesHeaderOnlyWithoutUnscopedFallback() throws Exception {
        for (String badId : List.of("bad-id", "   ", "999999999999999")) {
            MockHttpServletResponse response = mockMvc
                    .perform(get("/rest/systemAuditEvents/export").param("patientId", badId))
                    .andExpect(status().isOk()).andReturn().getResponse();

            assertEquals("text/csv", response.getContentType());
            String[] lines = response.getContentAsString().trim().split("\\R");
            assertEquals(1, lines.length);
            assertEquals("Timestamp,User,Entity Type,Entity ID,Action,Old Value,New Value", lines[0]);
        }

        verify(patientService, never()).get(anyString());
        verify(historyService, never()).getSystemEventHistory(any(), any(), any(), anyMap(), any(), any(), anyInt(),
                anyInt());
        verify(historyService, never()).getSystemEventHistory(any(), any(), any(), anyList(), any(), any(), any(),
                anyInt(), anyInt());
    }

    @Test
    public void exportPdf_patientScoped_resolvesPatientOnceAndCapsAtMaxExportRows() throws Exception {
        enablePdfSupportMocks();
        Patient patient = buildPatient("42", "108");
        when(patientService.get("42")).thenReturn(patient);
        when(systemUserService.getUserById("1")).thenReturn(buildUser("Admin", "User"));

        Map<String, String> expectedTargets = new LinkedHashMap<>();
        expectedTargets.put(PATIENT_TABLE_ID, "42");
        expectedTargets.put(PERSON_TABLE_ID, "108");
        when(historyService.getSystemEventHistory(isNull(), isNull(), isNull(), eq(expectedTargets), isNull(), isNull(),
                eq(1), eq(PdfExportSupport.MAX_EXPORT_ROWS)))
                .thenReturn(List.of(buildHistory("502", PATIENT_TABLE_ID, "42", "U", "gender", "M")));

        MockHttpServletResponse response = mockMvc
                .perform(get("/rest/systemAuditEvents/exportPdf").param("patientId", "42")).andExpect(status().isOk())
                .andReturn().getResponse();

        assertEquals("application/pdf", response.getContentType());
        String pdfText = PdfText.of(response.getContentAsByteArray());
        assertTrue(pdfText, pdfText.contains("System Audit Events"));
        assertTrue(pdfText, pdfText.contains("Admin User"));
        assertTrue(pdfText, pdfText.contains("PATIENT"));
        assertTrue(pdfText, pdfText.contains("gender: M"));
        assertTrue(pdfText, pdfText.contains("gender: F"));

        verify(patientService, times(1)).get("42");
        verify(historyService).getSystemEventHistory(isNull(), isNull(), isNull(), eq(expectedTargets), isNull(),
                isNull(), eq(1), eq(PdfExportSupport.MAX_EXPORT_ROWS));
        verify(historyService, never()).getSystemEventHistory(any(), any(), any(), anyList(), any(), any(), any(),
                anyInt(), anyInt());
    }

    @Test
    public void exportPdf_invalidAndOverflowPatientId_writesEmptyReportWithout500OrUnscopedFallback() throws Exception {
        enablePdfSupportMocks();

        for (String badId : List.of("bad-id", "   ", "999999999999999")) {
            MockHttpServletResponse response = mockMvc
                    .perform(get("/rest/systemAuditEvents/exportPdf").param("patientId", badId))
                    .andExpect(status().isOk()).andReturn().getResponse();

            assertEquals("application/pdf", response.getContentType());
            String pdfText = PdfText.of(response.getContentAsByteArray());
            assertTrue(pdfText, pdfText.contains("System Audit Events"));
            assertFalse(pdfText, pdfText.contains("Update"));
        }

        verify(patientService, never()).get(anyString());
        verify(historyService, never()).getSystemEventHistory(any(), any(), any(), anyMap(), any(), any(), anyInt(),
                anyInt());
        verify(historyService, never()).getSystemEventHistory(any(), any(), any(), anyList(), any(), any(), any(),
                anyInt(), anyInt());
    }

    @Test
    public void getSystemAuditEvents_unscoped_delegatesToReferenceTableListOverload() throws Exception {
        when(historyService.getSystemEventHistory(isNull(), isNull(), isNull(), eq(List.of(DICTIONARY_TABLE_ID)),
                isNull(), isNull(), isNull(), eq(1), eq(30)))
                .thenReturn(List.of(buildHistory("801", DICTIONARY_TABLE_ID, "99", "I", "dictEntry", "ignored")));
        when(historyService.getSystemEventHistoryCount(isNull(), isNull(), isNull(), eq(List.of(DICTIONARY_TABLE_ID)),
                isNull(), isNull(), isNull())).thenReturn(1L);
        when(systemUserService.getUserById("1")).thenReturn(buildUser("Config", "User"));

        mockMvc.perform(get("/rest/systemAuditEvents").param("entityType", "DICTIONARY")
                .accept(MediaType.APPLICATION_JSON_VALUE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(1))
                .andExpect(jsonPath("$.events.length()").value(1))
                .andExpect(jsonPath("$.events[0].id").value("801"))
                .andExpect(jsonPath("$.events[0].entityType").value("DICTIONARY"))
                .andExpect(jsonPath("$.events[0].action").value("Insert"));

        verify(patientService, never()).get(anyString());
        verify(historyService, never()).getSystemEventHistory(any(), any(), any(), anyMap(), any(), any(), anyInt(),
                anyInt());
    }
}
