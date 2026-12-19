package org.openelisglobal.shipment.controller.rest;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;
import static org.springframework.http.HttpStatus.CREATED;
import static org.springframework.http.HttpStatus.GONE;
import static org.springframework.http.HttpStatus.NO_CONTENT;
import static org.springframework.http.HttpStatus.OK;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.handler;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.junit.runners.Parameterized.Parameters;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.shipment.service.BoxSampleItemService;
import org.openelisglobal.shipment.service.ShipmentReceptionService;
import org.openelisglobal.shipment.valueholder.BoxSampleItem;
import org.openelisglobal.shipment.valueholder.ReceptionStatus;
import org.openelisglobal.testsupport.SliceSecurityConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.rules.SpringClassRule;
import org.springframework.test.context.junit4.rules.SpringMethodRule;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@RunWith(Parameterized.class)
@WebAppConfiguration
@ContextConfiguration(classes = { SliceSecurityConfig.class, BoxSampleRestControllerSecurityTest.TestConfig.class })
public class BoxSampleRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    @ClassRule
    public static final SpringClassRule SPRING_CLASS_RULE = new SpringClassRule();

    @Rule
    public final SpringMethodRule springMethodRule = new SpringMethodRule();

    private static final String BASE = "/rest/box-sample";
    private static final int ACTOR_ID = 7;
    private final HttpMethod method;
    private final String path;
    private final HttpStatus expectedStatus;
    private final String body;

    public BoxSampleRestControllerSecurityTest(HttpMethod method, String path, HttpStatus expectedStatus, String body) {
        this.method = method;
        this.path = path;
        this.expectedStatus = expectedStatus;
        this.body = body;
    }

    @Parameters(name = "{0} /rest/box-sample{1}")
    public static Object[][] endpoints() {
        return new Object[][] { { GET, "/by-box/1", GONE, null }, { GET, "/1", GONE, null },
                { GET, "/by-sample/2", GONE, null }, { GET, "/by-box/1/status/RECEIVED_GOOD", GONE, null },
                { POST, "", GONE, "{}" }, { POST, "/1/remove", GONE, null }, { DELETE, "/1", GONE, null },
                { PUT, "/1/reception-status?status=RECEIVED_GOOD", GONE, null }, { GET, "/check-sample/2", GONE, null },
                { GET, "/count-by-box/1", GONE, null }, { GET, "/items/by-box/1", OK, null },
                { POST, "/items", CREATED, "{\"shippingBoxId\":1,\"sampleItemId\":\"2\"}" },
                { POST, "/items/1/remove", OK, null }, { DELETE, "/items/1", NO_CONTENT, null },
                { PUT, "/items/1/reception-status?status=RECEIVED_GOOD", OK, null },
                { POST, "/items/reconcile-shipment/1", OK, null }, { GET, "/items/check/2", OK, null },
                { GET, "/items/count-by-box/1", OK, null } };
    }

    @Test
    public void refusesUnauthenticatedRequests() throws Exception {
        mockMvc.perform(endpointRequest()).andExpect(status().isUnauthorized());
    }

    @Test
    public void refusesDisallowedRoles() throws Exception {
        for (String role : new String[] { "VALIDATION", "REPORTS" }) {
            mockMvc.perform(endpointRequest().with(user(role).roles(role))).andExpect(status().isForbidden());
        }
    }

    @Test
    public void allowedRolesReachTheHandler() throws Exception {
        for (String role : new String[] { "RECEPTION", "RESULTS", "ADMIN" }) {
            mockMvc.perform(endpointRequest().with(user(role).roles(role)))
                    .andExpect(handler().handlerType(BoxSampleRestController.class))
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
        BoxSampleRestController boxSampleRestController() {
            return new BoxSampleRestController();
        }

        @Bean
        BoxSampleItemService boxSampleItemService() {
            BoxSampleItemService service = mock(BoxSampleItemService.class);
            BoxSampleItem item = new BoxSampleItem();
            item.setId(1);
            when(service.addSampleItemToBox(1, "2", ACTOR_ID)).thenReturn(item);
            when(service.updateReceptionStatus(1, ReceptionStatus.RECEIVED_GOOD, null, ACTOR_ID)).thenReturn(item);
            return service;
        }

        @Bean
        ShipmentReceptionService shipmentReceptionService() {
            return mock(ShipmentReceptionService.class);
        }
    }
}
