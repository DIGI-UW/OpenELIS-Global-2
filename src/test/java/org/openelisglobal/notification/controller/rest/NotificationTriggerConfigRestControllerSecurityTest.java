package org.openelisglobal.notification.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.List;
import org.junit.Test;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.notification.service.NotificationLogService;
import org.openelisglobal.notification.service.NotificationPayloadTemplateService;
import org.openelisglobal.notification.service.NotificationTriggerConfigService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * Only an administrator may read or change notification triggers and templates.
 */
@WebAppConfiguration
@ContextConfiguration(classes = { NotificationTriggerConfigRestControllerSecurityTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class NotificationTriggerConfigRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    private static final String BASE = "/rest/NotificationTriggerConfig";

    @Test
    public void anonymousIsRefused() throws Exception {
        for (MockHttpServletRequestBuilder request : requests()) {
            MvcResult result = mockMvc.perform(request).andReturn();
            assertEquals(describe(result), 401, result.getResponse().getStatus());
        }
    }

    @Test
    public void nonAdminIsRefused() throws Exception {
        for (MockHttpServletRequestBuilder request : requests()) {
            MvcResult result = mockMvc.perform(request.with(user("results").roles("RESULTS"))).andReturn();
            assertEquals(describe(result), 403, result.getResponse().getStatus());
        }
    }

    @Test
    public void adminIsAllowed() throws Exception {
        // Listing templates reads the site language and the message bundle; this
        // context has neither.
        Object previousFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        Object previousMessages = ReflectionTestUtils.getField(MessageUtil.class, "instance");
        ReflectionTestUtils.setField(SpringContext.class, "factory", mock(AutowireCapableBeanFactory.class));
        MessageUtil.setMessageSource(mock(MessageSource.class));
        try {
            for (MockHttpServletRequestBuilder request : requests()) {
                MvcResult result = mockMvc.perform(request.with(user("admin").roles("ADMIN"))).andReturn();
                int status = result.getResponse().getStatus();
                assertTrue(describe(result), status != 401 && status != 403);
            }
        } finally {
            ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
            ReflectionTestUtils.setField(MessageUtil.class, "instance", previousMessages);
        }
    }

    private static List<MockHttpServletRequestBuilder> requests() {
        return List.of(get(BASE), json(post(BASE)), get(BASE + "/templates"),
                json(put(BASE + "/templates/REFERRAL_OUT")));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request) {
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(1);
        return request.sessionAttr(IActionConstants.USER_SESSION_DATA, sessionData)
                .contentType(MediaType.APPLICATION_JSON).content("{}").with(csrf());
    }

    private static String describe(MvcResult result) {
        return result.getRequest().getMethod() + " " + result.getRequest().getRequestURI();
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity(prePostEnabled = true)
    static class TestConfig {
        @Bean
        SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
            http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated()).httpBasic(Customizer.withDefaults());
            return http.build();
        }

        @Bean
        NotificationTriggerConfigService notificationTriggerConfigService() {
            return mock(NotificationTriggerConfigService.class);
        }

        @Bean
        NotificationPayloadTemplateService notificationPayloadTemplateService() {
            return mock(NotificationPayloadTemplateService.class);
        }

        @Bean
        NotificationLogService notificationLogService() {
            return mock(NotificationLogService.class);
        }

        @Bean
        NotificationTriggerConfigRestController notificationTriggerConfigRestController() {
            return new NotificationTriggerConfigRestController();
        }
    }
}
