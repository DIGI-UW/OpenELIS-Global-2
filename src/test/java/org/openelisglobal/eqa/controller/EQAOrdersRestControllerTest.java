package org.openelisglobal.eqa.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.verifyZeroInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.eqa.controller.rest.EQAOrdersRestController;
import org.openelisglobal.eqa.service.EQALabProgramEnrollmentService;
import org.openelisglobal.eqa.service.SampleEQAService;
import org.openelisglobal.eqa.valueholder.EQALabProgramEnrollment;
import org.openelisglobal.eqa.valueholder.EQAPriority;
import org.openelisglobal.eqa.valueholder.SampleEQA;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class EQAOrdersRestControllerTest {

    @Mock
    private SampleEQAService sampleEQAService;

    @Mock
    private SampleService sampleService;

    @Mock
    private EQALabProgramEnrollmentService enrollmentService;

    @InjectMocks
    private EQAOrdersRestController controller;

    private SampleEQA sample1;
    private SampleEQA sample2;
    private SampleEQA overdueSample;

    @Before
    public void setUp() {
        EQALabProgramEnrollment enrollment = new EQALabProgramEnrollment();
        enrollment.setId(1L);
        enrollment.setProgramName("Chemistry PT");
        enrollment.setProvider("WHO");

        Sample order1 = new Sample();
        order1.setAccessionNumber("EQA-001");
        Sample order2 = new Sample();
        order2.setAccessionNumber("EQA-002");
        Sample order3 = new Sample();
        order3.setAccessionNumber("EQA-003");

        when(sampleService.get("100")).thenReturn(order1);
        when(sampleService.get("101")).thenReturn(order2);
        when(sampleService.get("102")).thenReturn(order3);
        when(enrollmentService.get(1L)).thenReturn(enrollment);

        sample1 = new SampleEQA();
        sample1.setId(1L);
        sample1.setSampleId(100L);
        sample1.setEqaProviderSampleId("EQA-001");
        sample1.setEqaEnrollmentId(1L);
        sample1.setEqaPriority(EQAPriority.STANDARD);
        sample1.setEqaDeadline(Timestamp.valueOf(LocalDate.now().plusDays(7).atStartOfDay()));
        sample1.setSysUserId("1");

        sample2 = new SampleEQA();
        sample2.setId(2L);
        sample2.setSampleId(101L);
        sample2.setEqaProviderSampleId("EQA-002");
        sample2.setEqaEnrollmentId(1L);
        sample2.setEqaPriority(EQAPriority.URGENT);
        sample2.setEqaDeadline(Timestamp.valueOf(LocalDate.now().plusDays(14).atStartOfDay()));
        sample2.setSysUserId("1");

        overdueSample = new SampleEQA();
        overdueSample.setId(3L);
        overdueSample.setSampleId(102L);
        overdueSample.setEqaProviderSampleId("EQA-003");
        overdueSample.setEqaEnrollmentId(1L);
        overdueSample.setEqaPriority(EQAPriority.STANDARD);
        overdueSample.setEqaDeadline(Timestamp.valueOf(LocalDate.now().minusDays(3).atStartOfDay()));
        overdueSample.setSysUserId("1");

        // Status derivation lives in the service; the controller only routes it.
        when(sampleEQAService.deriveOrderStatus(sample1)).thenReturn("PENDING");
        when(sampleEQAService.deriveOrderStatus(sample2)).thenReturn("PENDING");
        when(sampleEQAService.deriveOrderStatus(overdueSample)).thenReturn("OVERDUE");
    }

    @Test
    public void testListOrders_NoFilters() {
        when(sampleEQAService.findEqaSamples()).thenReturn(List.of(sample1, sample2, overdueSample));

        ResponseEntity<List<Map<String, Object>>> response =
                controller.listOrders(null, null, null, null, null, null);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(3, response.getBody().size());
    }

    @Test
    public void testListOrders_EmptyList() {
        when(sampleEQAService.findEqaSamples()).thenReturn(new ArrayList<>());

        ResponseEntity<List<Map<String, Object>>> response =
                controller.listOrders(null, null, null, null, null, null);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertTrue(response.getBody().isEmpty());
    }

    @Test
    public void testListOrders_FilterByEnrollmentId() {
        SampleEQA otherSample = new SampleEQA();
        otherSample.setId(4L);
        otherSample.setSampleId(103L);
        otherSample.setEqaEnrollmentId(99L);
        otherSample.setEqaDeadline(Timestamp.valueOf(LocalDate.now().plusDays(5).atStartOfDay()));
        otherSample.setSysUserId("1");

        when(sampleEQAService.findEqaSamples()).thenReturn(List.of(sample1, otherSample));

        ResponseEntity<List<Map<String, Object>>> response = controller.listOrders(null, 1L, null, null, null, null);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(1, response.getBody().size());
        assertEquals("EQA-001", response.getBody().get(0).get("labNumber"));
    }

    @Test
    public void testListOrders_FilterByPriority() {
        when(sampleEQAService.findEqaSamples()).thenReturn(List.of(sample1, sample2));

        ResponseEntity<List<Map<String, Object>>> response =
                controller.listOrders(null, null, "URGENT", null, null, null);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(1, response.getBody().size());
        assertEquals("URGENT", response.getBody().get(0).get("priority"));
    }

    @Test
    public void testListOrders_FilterByStatus_Overdue() {
        when(sampleEQAService.findEqaSamples()).thenReturn(List.of(sample1, overdueSample));

        ResponseEntity<List<Map<String, Object>>> response =
                controller.listOrders("OVERDUE", null, null, null, null, null);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(1, response.getBody().size());
        assertEquals("OVERDUE", response.getBody().get(0).get("status"));
    }

    @Test
    public void testListOrders_FilterBySearch() {
        when(sampleEQAService.findEqaSamples()).thenReturn(List.of(sample1, sample2));

        ResponseEntity<List<Map<String, Object>>> response =
                controller.listOrders(null, null, null, null, null, "EQA-001");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(1, response.getBody().size());
    }

    @Test
    public void testListOrders_FilterByDateRange() {
        when(sampleEQAService.findEqaSamples()).thenReturn(List.of(sample1, sample2, overdueSample));

        String from = LocalDate.now().toString();
        String to = LocalDate.now().plusDays(10).toString();

        ResponseEntity<List<Map<String, Object>>> response =
                controller.listOrders(null, null, null, from, to, null);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(1, response.getBody().size());
    }

    @Test
    public void testListOrders_WithMalformedFromDate_Returns400() throws Exception {
        ResponseEntity<List<Map<String, Object>>> response = controller.listOrders(null, null, null, "not-a-date", null,
                null);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        verifyZeroInteractions(sampleEQAService);

        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        mockMvc.perform(get("/rest/eqa/orders").param("from", "not-a-date")).andExpect(status().isBadRequest());
        verifyZeroInteractions(sampleEQAService);
    }

    @Test
    public void testListOrders_WithMalformedToDate_Returns400() throws Exception {
        ResponseEntity<List<Map<String, Object>>> response = controller.listOrders(null, null, null, null, "2026-13-40",
                null);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        verifyZeroInteractions(sampleEQAService);

        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        mockMvc.perform(get("/rest/eqa/orders").param("to", "2026-13-40")).andExpect(status().isBadRequest());
        verifyZeroInteractions(sampleEQAService);
    }

    @Test
    public void testListOrders_DtoShape() {
        when(sampleEQAService.findEqaSamples()).thenReturn(List.of(sample1));

        ResponseEntity<List<Map<String, Object>>> response =
                controller.listOrders(null, null, null, null, null, null);

        Map<String, Object> dto = response.getBody().get(0);
        assertNotNull(dto.get("id"));
        assertNotNull(dto.get("sampleId"));
        assertEquals("EQA-001", dto.get("labNumber"));
        assertEquals("Chemistry PT", dto.get("programName"));
        assertEquals("WHO", dto.get("providerName"));
        assertNotNull(dto.get("status"));
        assertNotNull(dto.get("deadline"));
        assertEquals("STANDARD", dto.get("priority"));
    }

    @Test
    public void testGetSummary() {
        when(sampleEQAService.findEqaSamples()).thenReturn(List.of(sample1, sample2, overdueSample));

        ResponseEntity<Map<String, Object>> response = controller.getSummary();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        Map<String, Object> summary = response.getBody();
        assertEquals(2L, summary.get("pending"));
        assertEquals(0L, summary.get("inProgress"));
        assertEquals(1L, summary.get("overdue"));
        assertEquals(0L, summary.get("completedThisMonth"));
    }

    @Test
    public void testGetSummary_CompletedCountsOnlyThisMonth() {
        sample1.setLastupdated(new Timestamp(System.currentTimeMillis()));
        sample2.setLastupdated(Timestamp.valueOf(LocalDate.now().minusMonths(2).atStartOfDay()));
        when(sampleEQAService.deriveOrderStatus(sample1)).thenReturn("COMPLETED");
        when(sampleEQAService.deriveOrderStatus(sample2)).thenReturn("COMPLETED");
        when(sampleEQAService.findEqaSamples()).thenReturn(List.of(sample1, sample2));

        ResponseEntity<Map<String, Object>> response = controller.getSummary();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        Map<String, Object> summary = response.getBody();
        assertEquals(1L, summary.get("completedThisMonth"));
        assertEquals(0L, summary.get("pending"));
        assertEquals(0L, summary.get("inProgress"));
        assertEquals(0L, summary.get("overdue"));
    }

    @Test
    public void testGetSummary_EmptyList() {
        when(sampleEQAService.findEqaSamples()).thenReturn(new ArrayList<>());

        ResponseEntity<Map<String, Object>> response = controller.getSummary();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(0L, response.getBody().get("pending"));
        assertEquals(0L, response.getBody().get("overdue"));
    }
}
