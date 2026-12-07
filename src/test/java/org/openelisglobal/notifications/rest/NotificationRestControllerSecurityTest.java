package org.openelisglobal.notifications.rest;

import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.notifications.dao.NotificationDAO;
import org.openelisglobal.notifications.dao.NotificationSubscriptionDAO;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.testsupport.SliceSecurityConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.rules.SpringClassRule;
import org.springframework.test.context.junit4.rules.SpringMethodRule;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@RunWith(Parameterized.class)
@WebAppConfiguration
@ContextConfiguration(classes = { SliceSecurityConfig.class, NotificationRestController.class,
        NotificationRestControllerSecurityTest.TestConfig.class })
public class NotificationRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    @ClassRule
    public static final SpringClassRule SPRING_CLASS_RULE = new SpringClassRule();

    @Rule
    public final SpringMethodRule springMethodRule = new SpringMethodRule();

    @Parameterized.Parameters(name = "{0}")
    public static List<String> principals() {
        return List.of("anonymous", "no roles", "ADMIN", "REPORTS", "RECEPTION", "RESULTS", "VALIDATION");
    }

    @Parameterized.Parameter
    public String principal;

    private void assertRoleAccess(MockHttpServletRequestBuilder request, HttpStatus handlerStatus,
            String... allowedRoles) throws Exception {
        assertAccess(request, handlerStatus, List.of(allowedRoles).contains(principal));
    }

    private void assertAuthenticatedAccess(MockHttpServletRequestBuilder request, HttpStatus handlerStatus)
            throws Exception {
        assertAccess(request, handlerStatus, true);
    }

    private void assertAccess(MockHttpServletRequestBuilder request, HttpStatus handlerStatus, boolean allowed)
            throws Exception {
        if ("anonymous".equals(principal)) {
            mockMvc.perform(request).andExpect(status().isUnauthorized());
            return;
        }
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(1);
        String[] roles = "no roles".equals(principal) ? new String[0] : new String[] { principal };
        mockMvc.perform(
                request.with(user("staff").roles(roles)).sessionAttr(IActionConstants.USER_SESSION_DATA, sessionData))
                .andExpect(status().is(allowed ? handlerStatus.value() : HttpStatus.FORBIDDEN.value()));
    }

    @Test
    public void allNotifications() throws Exception {
        assertRoleAccess(get("/rest/notifications/all"), HttpStatus.OK, "ADMIN");
    }

    @Test
    public void notifications() throws Exception {
        assertAuthenticatedAccess(get("/rest/notifications"), HttpStatus.OK);
    }

    @Test
    public void sendNotification() throws Exception {
        assertRoleAccess(
                post("/rest/notification/1").contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"test\"}"),
                HttpStatus.NOT_FOUND, "ADMIN");
    }

    @Test
    public void subscriptionDetails() throws Exception {
        assertAuthenticatedAccess(get("/rest/notification/pnconfig"), HttpStatus.NOT_FOUND);
    }

    @Test
    public void markAsRead() throws Exception {
        assertAuthenticatedAccess(put("/rest/notification/markasread/1"), HttpStatus.NOT_FOUND);
    }

    @Test
    public void markAllAsRead() throws Exception {
        assertAuthenticatedAccess(put("/rest/notification/markasread/all"), HttpStatus.OK);
    }

    @Test
    public void systemUsers() throws Exception {
        assertRoleAccess(get("/rest/systemusers"), HttpStatus.OK, "ADMIN");
    }

    @Test
    public void publicKey() throws Exception {
        assertAuthenticatedAccess(get("/rest/notification/public_key"), HttpStatus.OK);
    }

    @Test
    public void subscribe() throws Exception {
        assertAuthenticatedAccess(
                post("/rest/notification/subscribe").contentType(MediaType.APPLICATION_JSON).content("{}"),
                HttpStatus.NOT_FOUND);
    }

    @Test
    public void unsubscribe() throws Exception {
        assertAuthenticatedAccess(put("/rest/notification/unsubscribe"), HttpStatus.NOT_FOUND);
    }

    @Configuration
    static class TestConfig {
        @Bean
        NotificationDAO notificationDAO() {
            return mock(NotificationDAO.class);
        }

        @Bean
        NotificationSubscriptionDAO notificationSubscriptionDAO() {
            return mock(NotificationSubscriptionDAO.class);
        }

        @Bean
        SystemUserService systemUserService() {
            return mock(SystemUserService.class);
        }
    }
}
