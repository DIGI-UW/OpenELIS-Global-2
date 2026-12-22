package org.openelisglobal.security;

import static org.junit.Assert.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.genericsample.controller.rest.GenericSampleOrderRestController;
import org.openelisglobal.login.controller.LoginPageController;
import org.openelisglobal.notifications.rest.NotificationRestController;
import org.openelisglobal.patient.controller.rest.PatientManagementRestController;
import org.openelisglobal.qaevent.controller.rest.NceEnhancementRestController;
import org.openelisglobal.qaevent.controller.rest.NonConformingEventsCorrectionActionRestController;
import org.openelisglobal.qaevent.controller.rest.ReportNonConformEventsRestController;
import org.openelisglobal.qaevent.controller.rest.ViewNonConformEventsRestController;
import org.openelisglobal.reports.dataexport.controller.ReportingExportController;
import org.openelisglobal.reports.vectorsurveillance.manualentry.controller.rest.ManualEntryRestController;
import org.openelisglobal.sample.controller.rest.SampleEditRestController;
import org.openelisglobal.sample.controller.rest.SamplePatientEntryRestController;
import org.openelisglobal.samplebatchentry.controller.rest.SampleBatchEntryRestController;
import org.openelisglobal.testsupport.SliceSecurityConfig;
import org.openelisglobal.workplan.controller.rest.PrintWorkplanReportRestController;
import org.springframework.beans.factory.config.InstantiationAwareBeanPostProcessor;
import org.springframework.beans.factory.support.BeanDefinitionBuilder;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.mock.web.MockPart;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

/**
 * Which roles may call the handlers that change orders, patients,
 * non-conformities, workplans and reports. Each role is the one whose screens
 * make the call. The controllers are mocks, so an admitted request changes
 * nothing; the mapping and the role check are the real ones.
 */
public class DataChangingHandlerRolesTest extends BaseWebContextSensitiveTest {

    private static final List<Class<?>> CONTROLLERS = List.of(GenericSampleOrderRestController.class,
            PatientManagementRestController.class, SampleBatchEntryRestController.class, SampleEditRestController.class,
            SamplePatientEntryRestController.class, NceEnhancementRestController.class,
            NonConformingEventsCorrectionActionRestController.class, ReportNonConformEventsRestController.class,
            ViewNonConformEventsRestController.class, PrintWorkplanReportRestController.class,
            ManualEntryRestController.class, ReportingExportController.class, NotificationRestController.class,
            LoginPageController.class);

    private static final String NO_LAB_ROLE = "USER_ACCOUNT_ADMIN";
    private static final Set<String> EVERY_ROLE = Set.of("ADMIN", "RECEPTION", "RESULTS", "VALIDATION", "REPORTS",
            "QA_OFFICER", "PATHOLOGIST", NO_LAB_ROLE);

    private static final Set<String> FRONT_DESK = Set.of("RECEPTION", "ADMIN");
    /** Notebook pages, which the bench uses, save orders as well. */
    private static final Set<String> FRONT_DESK_AND_BENCH = Set.of("RECEPTION", "RESULTS", "ADMIN");
    private static final Set<String> NON_CONFORMITY = Set.of("RECEPTION", "RESULTS", "VALIDATION", "QA_OFFICER",
            "ADMIN");
    private static final Set<String> BENCH = Set.of("RESULTS", "ADMIN");
    private static final Set<String> REPORTS = Set.of("REPORTS", "ADMIN");

    private static final Map<String, Set<String>> ALLOWED = Map.ofEntries(
            Map.entry("POST /rest/GenericSampleOrder", FRONT_DESK_AND_BENCH),
            Map.entry("PUT /rest/GenericSampleOrder/7", FRONT_DESK),
            Map.entry("POST /rest/GenericSampleOrder/validate", FRONT_DESK),
            Map.entry("POST /rest/GenericSampleOrder/import", FRONT_DESK),
            Map.entry("POST /rest/PatientManagement", FRONT_DESK),
            Map.entry("PUT /rest/patient-id-documents/7", FRONT_DESK),
            Map.entry("DELETE /rest/patient-id-documents/7", FRONT_DESK),
            Map.entry("POST /rest/SampleBatchEntry", FRONT_DESK),
            Map.entry("POST /rest/SamplePatientEntryBatch", FRONT_DESK),
            Map.entry("POST /rest/SampleEdit", FRONT_DESK_AND_BENCH),
            Map.entry("POST /rest/SamplePatientEntry", FRONT_DESK), Map.entry("POST /rest/nce/history", NON_CONFORMITY),
            Map.entry("POST /rest/nce/assign", NON_CONFORMITY),
            Map.entry("POST /rest/NCECorrectiveAction", NON_CONFORMITY),
            Map.entry("POST /rest/reportnonconformingevent", NON_CONFORMITY),
            Map.entry("POST /rest/reportnonconformingevent/with-attachments", NON_CONFORMITY),
            Map.entry("POST /rest/viewNonConformEvents", NON_CONFORMITY),
            Map.entry("POST /rest/PrintWorkplanReport", BENCH),
            Map.entry("POST /rest/reports/vector-surveillance/manual-entry/submit", REPORTS),
            Map.entry("POST /rest/reports/data-export/saved-configs", REPORTS),
            Map.entry("PUT /rest/reports/data-export/saved-configs/7", REPORTS),
            Map.entry("DELETE /rest/reports/data-export/saved-configs/7", REPORTS),
            Map.entry("POST /rest/reports/data-export/jobs", REPORTS),
            Map.entry("POST /rest/reports/data-export/jobs/7/retry", REPORTS),
            Map.entry("POST /rest/reports/data-export/jobs/7/cancel", REPORTS),
            Map.entry("PUT /rest/notification/markasread/7", EVERY_ROLE),
            Map.entry("PUT /rest/notification/markasread/all", EVERY_ROLE),
            Map.entry("POST /rest/notification/subscribe", EVERY_ROLE),
            Map.entry("PUT /rest/notification/unsubscribe", EVERY_ROLE),
            Map.entry("POST /rest/setUserLoginLabUnit/7", EVERY_ROLE));

    private AnnotationConfigWebApplicationContext securityContext;

    @Before
    public void mapTheControllers() {
        securityContext = new AnnotationConfigWebApplicationContext();
        securityContext.setParent(webApplicationContext);
        securityContext.setServletContext(webApplicationContext.getServletContext());
        securityContext.register(SliceSecurityConfig.class);
        securityContext.addBeanFactoryPostProcessor(beans -> {
            beans.addBeanPostProcessor(new LeaveMocksUnwired());
            CONTROLLERS.forEach(controller -> registerMock((BeanDefinitionRegistry) beans, controller));
        });
        securityContext.refresh();
        mockMvc = MockMvcBuilders.webAppContextSetup(securityContext).apply(springSecurity()).build();
    }

    private static <T> void registerMock(BeanDefinitionRegistry beans, Class<T> controller) {
        beans.registerBeanDefinition(controller.getName(), BeanDefinitionBuilder
                .genericBeanDefinition(controller, () -> Mockito.mock(controller)).getBeanDefinition());
    }

    /** A mock never uses its collaborators, so the context need not have them. */
    private static class LeaveMocksUnwired implements InstantiationAwareBeanPostProcessor {
        @Override
        public boolean postProcessAfterInstantiation(Object bean, String beanName) {
            return !Mockito.mockingDetails(bean).isMock();
        }
    }

    @After
    public void closeContext() {
        securityContext.close();
    }

    @Test
    public void onlyTheRolesWhoseScreensMakeTheCall_areAdmitted() throws Exception {
        Map<String, Set<String>> admitted = new TreeMap<>();
        for (String endpoint : ALLOWED.keySet()) {
            Set<String> roles = new TreeSet<>();
            for (String role : EVERY_ROLE) {
                int status = statusFor(endpoint, role);
                if (status != 403) {
                    assertEquals(role + " on " + endpoint, 200, status);
                    roles.add(role);
                }
            }
            admitted.put(endpoint, roles);
        }
        assertEquals(new TreeMap<>(ALLOWED), admitted);
    }

    private int statusFor(String endpoint, String role) throws Exception {
        String[] parts = endpoint.split(" ");
        return mockMvc.perform(requestFor(HttpMethod.valueOf(parts[0]), parts[1]).with(user("someone").roles(role)))
                .andReturn().getResponse().getStatus();
    }

    /** A request each handler can read, so that the role alone decides. */
    private MockHttpServletRequestBuilder requestFor(HttpMethod method, String path) {
        if (path.startsWith("/rest/GenericSampleOrder/") && method == HttpMethod.POST) {
            return multipart(path).file(new MockMultipartFile("file", "orders.csv", "text/csv", new byte[] { 1 }));
        }
        if (path.endsWith("/with-attachments")) {
            return multipart(path).part(new MockPart("nceData", "{}".getBytes()));
        }
        return MockMvcRequestBuilders.request(method, path).param("expectedVersion", "1")
                .contentType(MediaType.APPLICATION_JSON).content("{}");
    }
}
