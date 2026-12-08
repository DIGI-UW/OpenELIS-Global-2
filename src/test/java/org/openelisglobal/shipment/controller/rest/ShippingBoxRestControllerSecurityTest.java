package org.openelisglobal.shipment.controller.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;
import static org.springframework.http.HttpStatus.CREATED;
import static org.springframework.http.HttpStatus.NOT_FOUND;
import static org.springframework.http.HttpStatus.OK;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.handler;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.junit.runners.Parameterized.Parameters;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.referral.service.ReferralService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.shipment.fhir.ShipmentFhirImportService;
import org.openelisglobal.shipment.service.BoxLabelPDFService;
import org.openelisglobal.shipment.service.BoxSampleItemService;
import org.openelisglobal.shipment.service.ManifestPDFService;
import org.openelisglobal.shipment.service.ShippingBoxService;
import org.openelisglobal.shipment.valueholder.BoxState;
import org.openelisglobal.shipment.valueholder.ShippingBox;
import org.openelisglobal.siteinformation.service.SiteInformationService;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.testsupport.SliceSecurityConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit4.rules.SpringClassRule;
import org.springframework.test.context.junit4.rules.SpringMethodRule;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@RunWith(Parameterized.class)
@WebAppConfiguration
@ContextConfiguration(classes = { SliceSecurityConfig.class, ShippingBoxRestControllerSecurityTest.TestConfig.class })
@MockitoBean(types = ShipmentFhirImportService.class)
public class ShippingBoxRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    @ClassRule
    public static final SpringClassRule SPRING_CLASS_RULE = new SpringClassRule();

    @Rule
    public final SpringMethodRule springMethodRule = new SpringMethodRule();

    private static final String BASE = "/rest/shipping-box";
    private static final int ACTOR_ID = 7;
    private static final String BOX_FORM = "{\"boxId\":\"BOX-1\",\"destinationFacilityId\":2,\"state\":\"DRAFT\"}";
    private final HttpMethod method;
    private final String path;
    private final HttpStatus expectedStatus;
    private final String body;
    private final boolean settingsOnly;

    public ShippingBoxRestControllerSecurityTest(HttpMethod method, String path, HttpStatus expectedStatus, String body,
            boolean settingsOnly) {
        this.method = method;
        this.path = path;
        this.expectedStatus = expectedStatus;
        this.body = body;
        this.settingsOnly = settingsOnly;
    }

    @Parameters(name = "{0} /rest/shipping-box{1}")
    public static Object[][] endpoints() {
        return new Object[][] { { GET, "", OK, null, false }, { GET, "/incoming", OK, null, false },
                { GET, "/1", NOT_FOUND, null, false }, { GET, "/by-state/IN_TRANSIT", OK, null, false },
                { GET, "/by-facility/2", OK, null, false }, { GET, "/generate-box-number", OK, null, false },
                { GET, "/box-label-prefix", OK, null, false }, { PUT, "/box-label-prefix", OK, "\"LAB\"", true },
                { GET, "/site-organization-uuid", OK, null, true }, { PUT, "/site-organization-uuid", OK, "2", true },
                { GET, "/fhir-mapping-config", OK, null, true },
                { PUT, "/fhir-mapping-config", OK, "{\"containerTypeCode\":\"434711009\"}", true },
                { GET, "/by-box-id/BOX-1", NOT_FOUND, null, false }, { POST, "", CREATED, BOX_FORM, false },
                { PUT, "/1", NOT_FOUND, BOX_FORM, false }, { PUT, "/1/state?newState=READY_TO_SEND", OK, null, false },
                { PUT, "/1/archive", OK, null, false }, { GET, "/1/label/pdf", NOT_FOUND, null, false },
                { GET, "/1/manifest-data", NOT_FOUND, null, false }, { GET, "/1/manifest/pdf", NOT_FOUND, null, false },
                { GET, "/statistics", OK, null, false }, { POST, "/import-from-fhir", OK, null, false } };
    }

    @Test
    public void refusesUnauthenticatedRequests() throws Exception {
        mockMvc.perform(endpointRequest()).andExpect(status().isUnauthorized());
    }

    @Test
    public void refusesDisallowedRoles() throws Exception {
        String[] roles = settingsOnly ? new String[] { "RESULTS", "VALIDATION", "REPORTS" }
                : new String[] { "VALIDATION", "REPORTS" };
        for (String role : roles) {
            mockMvc.perform(endpointRequest().with(user(role).roles(role))).andExpect(status().isForbidden());
        }
    }

    @Test
    public void allowedRolesReachTheHandler() throws Exception {
        String[] roles = settingsOnly ? new String[] { "RECEPTION", "ADMIN" }
                : new String[] { "RECEPTION", "RESULTS", "ADMIN" };
        for (String role : roles) {
            mockMvc.perform(endpointRequest().with(user(role).roles(role)))
                    .andExpect(handler().handlerType(ShippingBoxRestController.class))
                    .andExpect(status().is(expectedStatus.value()));
        }
    }

    private MockHttpServletRequestBuilder endpointRequest() {
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(ACTOR_ID);
        MockHttpServletRequestBuilder builder = request(method, BASE + path)
                .sessionAttr(IActionConstants.USER_SESSION_DATA, sessionData);
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return builder;
    }

    @Configuration
    static class TestConfig {

        @Bean
        ShippingBoxRestController shippingBoxRestController() {
            return new ShippingBoxRestController();
        }

        @Bean
        ShippingBoxService shippingBoxService() {
            ShippingBoxService service = mock(ShippingBoxService.class);
            ShippingBox box = new ShippingBox();
            box.setId(1);
            box.setBoxId("BOX-1");
            box.setState(BoxState.READY_TO_SEND);
            when(service.createBox(any(ShippingBox.class))).thenReturn(box);
            when(service.changeBoxState(1, BoxState.READY_TO_SEND, ACTOR_ID)).thenReturn(box);
            return service;
        }

        @Bean
        BoxSampleItemService boxSampleItemService() {
            return mock(BoxSampleItemService.class);
        }

        @Bean
        OrganizationService organizationService() {
            OrganizationService service = mock(OrganizationService.class);
            Organization organization = new Organization();
            organization.setFhirUuid(UUID.fromString("34b14be6-ad32-4a39-9bcb-83eb776b3047"));
            when(service.get("2")).thenReturn(organization);
            return service;
        }

        @Bean
        SystemUserService systemUserService() {
            return mock(SystemUserService.class);
        }

        @Bean
        ReferralService referralService() {
            return mock(ReferralService.class);
        }

        @Bean
        BoxLabelPDFService boxLabelPDFService() {
            return mock(BoxLabelPDFService.class);
        }

        @Bean
        ManifestPDFService manifestPDFService() {
            return mock(ManifestPDFService.class);
        }

        @Bean
        SiteInformationService siteInformationService() {
            return mock(SiteInformationService.class);
        }

    }
}
