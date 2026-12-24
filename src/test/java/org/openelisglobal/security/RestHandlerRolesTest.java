package org.openelisglobal.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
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
import org.openelisglobal.address.controller.AddressHierarchyRestController;
import org.openelisglobal.calendar.controller.rest.CalendarManagementRestController;
import org.openelisglobal.common.rest.DisplayListController;
import org.openelisglobal.common.rest.provider.PatientDashBoardProvider;
import org.openelisglobal.common.rest.provider.PatientSearchPopulateRestController;
import org.openelisglobal.common.rest.provider.PatientSearchRestController;
import org.openelisglobal.common.rest.provider.SampleEntryTestsForTypeProviderRestController;
import org.openelisglobal.dataexchange.order.controller.RestElectronicOrdersController;
import org.openelisglobal.genericsample.controller.rest.GenericSampleOrderRestController;
import org.openelisglobal.image.controller.DBImageController;
import org.openelisglobal.localization.controller.rest.SupportedLocaleRestController;
import org.openelisglobal.login.controller.LoginPageController;
import org.openelisglobal.menu.controller.MenuController;
import org.openelisglobal.notifications.rest.NotificationRestController;
import org.openelisglobal.organization.controller.rest.OrganizationMenuRestController;
import org.openelisglobal.organization.controller.rest.OrganizationRestController;
import org.openelisglobal.patient.controller.rest.PatientManagementRestController;
import org.openelisglobal.provider.controller.ProviderMenuController;
import org.openelisglobal.qaevent.controller.rest.NceEnhancementRestController;
import org.openelisglobal.qaevent.controller.rest.NonConformingEventsCorrectionActionRestController;
import org.openelisglobal.qaevent.controller.rest.ReportNonConformEventsRestController;
import org.openelisglobal.qaevent.controller.rest.ViewNonConformEventsRestController;
import org.openelisglobal.reports.dataexport.controller.ReportingExportController;
import org.openelisglobal.reports.vectorsurveillance.manualentry.controller.rest.ManualEntryRestController;
import org.openelisglobal.sample.controller.rest.SampleEditRestController;
import org.openelisglobal.sample.controller.rest.SamplePatientEntryRestController;
import org.openelisglobal.sampleacceptance.controller.rest.SampleAcceptanceRestController;
import org.openelisglobal.samplebatchentry.controller.rest.SampleBatchEntryRestController;
import org.openelisglobal.sitebranding.controller.rest.SiteBrandingRestController;
import org.openelisglobal.testsupport.SliceSecurityConfig;
import org.openelisglobal.unitofmeasure.controller.rest.UnitOfMeasureRestController;
import org.openelisglobal.vector.controller.rest.VectorDictionaryRestController;
import org.openelisglobal.vector.controller.rest.VectorSampleTypeRestController;
import org.openelisglobal.vector.controller.rest.VectorSamplingSiteRestController;
import org.openelisglobal.vector.controller.rest.VectorSpeciesRestController;
import org.openelisglobal.vector.controller.rest.VectorTrapTypeRestController;
import org.openelisglobal.workplan.controller.rest.PrintWorkplanReportRestController;
import org.openelisglobal.workplan.controller.rest.WorkplanByPanelRestController;
import org.openelisglobal.workplan.controller.rest.WorkplanByPriorityRestController;
import org.openelisglobal.workplan.controller.rest.WorkplanByTestRestController;
import org.openelisglobal.workplan.controller.rest.WorkplanByTestSectionRestController;
import org.springframework.beans.factory.config.InstantiationAwareBeanPostProcessor;
import org.springframework.beans.factory.support.BeanDefinitionBuilder;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.mock.web.MockPart;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

/**
 * Which roles may call each handler that had no role check. Each role is one
 * whose screens make the call. The controllers are mocks, so an admitted
 * request changes and reads nothing; the mapping and the role check are the
 * real ones.
 */
public class RestHandlerRolesTest extends BaseWebContextSensitiveTest {

    private static final List<Class<?>> CONTROLLERS = List.of(SiteBrandingRestController.class,
            AddressHierarchyRestController.class, CalendarManagementRestController.class, DisplayListController.class,
            PatientDashBoardProvider.class, PatientSearchPopulateRestController.class,
            PatientSearchRestController.class, SampleEntryTestsForTypeProviderRestController.class,
            RestElectronicOrdersController.class, GenericSampleOrderRestController.class, DBImageController.class,
            SupportedLocaleRestController.class, LoginPageController.class, MenuController.class,
            NotificationRestController.class, OrganizationMenuRestController.class, OrganizationRestController.class,
            PatientManagementRestController.class, ProviderMenuController.class, NceEnhancementRestController.class,
            NonConformingEventsCorrectionActionRestController.class, ReportNonConformEventsRestController.class,
            ViewNonConformEventsRestController.class, ReportingExportController.class, ManualEntryRestController.class,
            SampleEditRestController.class, SamplePatientEntryRestController.class,
            SampleAcceptanceRestController.class, SampleBatchEntryRestController.class,
            UnitOfMeasureRestController.class, VectorDictionaryRestController.class,
            VectorSampleTypeRestController.class, VectorSamplingSiteRestController.class,
            VectorSpeciesRestController.class, VectorTrapTypeRestController.class,
            PrintWorkplanReportRestController.class, WorkplanByPanelRestController.class,
            WorkplanByPriorityRestController.class, WorkplanByTestRestController.class,
            WorkplanByTestSectionRestController.class);

    private static final Set<String> EVERY_ROLE = Set.of("ADMIN", "RECEPTION", "RESULTS", "VALIDATION", "REPORTS",
            "QA_OFFICER", "PATHOLOGIST", "CYTOPATHOLOGIST", "USER_ACCOUNT_ADMIN");

    /** What the handlers insist on being sent, whichever handler asks for it. */
    private static final List<String> REQUIRED_PARAMETERS = List.of("accessionNumber", "expectedVersion", "nceNumber",
            "patientID", "providerId", "query", "refferingSiteId", "sampleType", "sampleTypeId", "search");

    private static final Set<String> ADMINISTRATOR = Set.of("ADMIN");
    private static final Set<String> FRONT_DESK = Set.of("RECEPTION", "ADMIN");
    /** Notebook pages, which the bench uses, open and save orders as well. */
    private static final Set<String> FRONT_DESK_AND_BENCH = Set.of("RECEPTION", "RESULTS", "ADMIN");
    private static final Set<String> FRONT_DESK_AND_REPORTS = Set.of("RECEPTION", "REPORTS", "ADMIN");
    private static final Set<String> BENCH = Set.of("RESULTS", "ADMIN");
    private static final Set<String> REPORTS = Set.of("REPORTS", "ADMIN");
    private static final Set<String> LAB = Set.of("RECEPTION", "RESULTS", "VALIDATION", "REPORTS", "ADMIN");
    private static final Set<String> NON_CONFORMITY = Set.of("RECEPTION", "RESULTS", "VALIDATION", "QA_OFFICER",
            "ADMIN");
    private static final Set<String> ORGANIZATIONS = Set.of("RECEPTION", "RESULTS", "VALIDATION", "REPORTS",
            "QA_OFFICER", "ADMIN");
    private static final Set<String> PATIENT_DATA = Set.of("RECEPTION", "RESULTS", "VALIDATION", "REPORTS",
            "PATHOLOGIST", "CYTOPATHOLOGIST", "ADMIN");

    private static final Map<String, Set<String>> ALLOWED = new TreeMap<>();

    static {
        allow(ADMINISTRATOR, "GET /ProviderMenu", "GET /dbImage/siteInformation/logo", "GET /rest/CancelOrganization",
                "GET /rest/NextPreviousOrganization", "GET /rest/Organization", "GET /rest/OrganizationExport",
                "GET /rest/OrganizationMenu", "GET /rest/SearchOrganizationMenu", "GET /rest/calendar/holidays",
                "GET /rest/calendar/holidays/export", "GET /rest/calendar/weekends", "GET /rest/menu/7",
                "GET /rest/systemroles", "GET /rest/systemroles-testsections", "GET /rest/test-display-beans",
                "GET /rest/test-display-beans-map");
        allow(FRONT_DESK, "PUT /rest/GenericSampleOrder/7", "POST /rest/GenericSampleOrder/validate",
                "POST /rest/GenericSampleOrder/import", "POST /rest/PatientManagement",
                "PUT /rest/patient-id-documents/7", "DELETE /rest/patient-id-documents/7",
                "POST /rest/SampleBatchEntry", "POST /rest/SamplePatientEntryBatch", "POST /rest/SamplePatientEntry",
                "GET /rest/ElectronicOrders", "GET /rest/SamplePatientEntry", "GET /rest/address-hierarchy/children",
                "GET /rest/address-hierarchy/level/7", "GET /rest/address-hierarchy/levels",
                "GET /rest/address-hierarchy/path/7", "GET /rest/address-hierarchy/search",
                "GET /rest/patient-id-documents/7", "GET /rest/patient-id-documents/7/7/full",
                "GET /rest/patientByLabNumer", "GET /rest/practitioner", "GET /rest/user-programs");
        allow(FRONT_DESK_AND_BENCH, "POST /rest/GenericSampleOrder", "POST /rest/SampleEdit",
                "GET /rest/GenericSampleOrder", "GET /rest/SampleEdit", "GET /rest/admin/vector/sample-types",
                "GET /rest/admin/vector/sample-types/active", "GET /rest/admin/vector/sampling-sites",
                "GET /rest/admin/vector/sampling-sites/7", "GET /rest/admin/vector/sampling-sites/active",
                "GET /rest/admin/vector/sampling-sites/search", "GET /rest/admin/vector/species",
                "GET /rest/admin/vector/species/7", "GET /rest/admin/vector/species/lifecycle-stages",
                "GET /rest/admin/vector/trap-types", "GET /rest/admin/vector/trap-types/7",
                "GET /rest/sample-acceptance-checklist/config", "GET /rest/sample-acceptance-checklist/enforcement",
                "GET /rest/sample-acceptance-checklist/order/7/items",
                "GET /rest/sample-acceptance-checklist/sample-item/7",
                "GET /rest/sample-acceptance-checklist/sample-item/7/nce-prefill",
                "GET /rest/sample-acceptance-checklist/sample/7/gate", "GET /rest/uom",
                "GET /rest/vector/dictionary/env-collection-methods", "GET /rest/vector/dictionary/env-weather",
                "GET /rest/vector/dictionary/environmental-zones", "GET /rest/vector/dictionary/lifecycle-categories",
                "GET /rest/vector/dictionary/lifecycle-stages", "GET /rest/vector/dictionary/pathogen-categories",
                "GET /rest/vector/dictionary/pathogens", "GET /rest/vector/dictionary/sample-containers",
                "GET /rest/vector/dictionary/sampling-site-types");
        allow(FRONT_DESK_AND_REPORTS, "GET /rest/departments-for-site");
        allow(BENCH, "POST /rest/PrintWorkplanReport", "GET /rest/WorkPlanByPanel", "GET /rest/WorkPlanByPriority",
                "GET /rest/WorkPlanByTest", "GET /rest/WorkPlanByTestSection");
        allow(REPORTS, "POST /rest/reports/vector-surveillance/manual-entry/submit",
                "POST /rest/reports/data-export/saved-configs", "PUT /rest/reports/data-export/saved-configs/7",
                "DELETE /rest/reports/data-export/saved-configs/7", "POST /rest/reports/data-export/jobs",
                "POST /rest/reports/data-export/jobs/7/retry", "POST /rest/reports/data-export/jobs/7/cancel",
                "GET /rest/projects", "GET /rest/reports/vector-surveillance/manual-entry", "GET /rest/studyprojects",
                "GET /rest/trendsprojects");
        allow(LAB, "GET /rest/environmental-sample-types", "GET /rest/sample-type-tests", "GET /rest/user-sample-types",
                "GET /rest/vector-sample-types");
        allow(NON_CONFORMITY, "POST /rest/nce/history", "POST /rest/nce/assign", "POST /rest/NCECorrectiveAction",
                "POST /rest/reportnonconformingevent", "POST /rest/reportnonconformingevent/with-attachments",
                "POST /rest/viewNonConformEvents", "GET /rest/NCECorrectiveAction",
                "GET /rest/nce/attachments/7/download", "GET /rest/nce/categories", "GET /rest/nce/dashboard",
                "GET /rest/nce/generate-number", "GET /rest/nce/users", "GET /rest/nonconformevents",
                "GET /rest/nonconformingcorrectiveaction", "GET /rest/reportnonconformingevent",
                "GET /rest/viewNonConformEvents");
        allow(ORGANIZATIONS, "GET /rest/organization-list", "GET /rest/organization/7",
                "GET /rest/organization/7/summary", "GET /rest/organization/search", "GET /rest/organization/types");
        allow(PATIENT_DATA, "GET /rest/home-dashboard/ORDERS_IN_PROGRESS", "GET /rest/patient-details",
                "GET /rest/patient-photos/7/true", "GET /rest/patient-search", "GET /rest/patient-search-results");
        allow(EVERY_ROLE, "GET /rest/supportedlocales", "GET /rest/supportedlocales/fallback",
                "GET /rest/supportedlocales/7", "PUT /rest/notification/markasread/7",
                "PUT /rest/notification/markasread/all", "POST /rest/notification/subscribe",
                "PUT /rest/notification/unsubscribe", "POST /rest/setUserLoginLabUnit/7");
    }

    private static void allow(Set<String> roles, String... endpoints) {
        for (String endpoint : endpoints) {
            ALLOWED.put(endpoint, new TreeSet<>(roles));
        }
    }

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
                    roles.add(status == 200 ? role : role + " got " + status);
                }
            }
            admitted.put(endpoint, roles);
        }
        assertEquals(ALLOWED, admitted);
    }

    @Test
    public void whatTheSignInPageReads_staysOpenBeforeSignIn() {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken("key", "anonymous",
                AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
        try {
            securityContext.getBean(DisplayListController.class).getOpenConfigurationProperties();
            securityContext.getBean(SupportedLocaleRestController.class).getActiveLocales();
            securityContext.getBean(SiteBrandingRestController.class).getBranding();
            assertThrows(AccessDeniedException.class,
                    () -> securityContext.getBean(DisplayListController.class).getConfigurationProperties());
        } finally {
            SecurityContextHolder.clearContext();
        }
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
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, path)
                .contentType(MediaType.APPLICATION_JSON).content("{}");
        for (String parameter : REQUIRED_PARAMETERS) {
            request.param(parameter, "1");
        }
        return request.param("periodStart", "2026-01-01").param("periodEnd", "2026-01-31");
    }
}
