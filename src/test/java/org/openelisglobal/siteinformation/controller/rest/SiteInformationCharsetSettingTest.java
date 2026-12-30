package org.openelisglobal.siteinformation.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.hamcrest.CoreMatchers;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.siteinformation.controller.SiteInformationController;
import org.openelisglobal.siteinformation.controller.SiteInformationMenuController;
import org.openelisglobal.validation.constraintvalidator.NameValidator;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.Errors;
import org.springframework.validation.ObjectError;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * OGC-1786: the Validation Configuration page took any text as the characters
 * allowed in a login name. A list Java cannot read (a range written high to low
 * such as {@code z-a}) was stored, and from then on every user save answered a
 * bare 500. Such a list is now refused with a 400 that names it, and nothing is
 * stored. The site-information controllers are left out of the shared test
 * context, so this test builds the REST controller in a child context of its
 * own.
 */
public class SiteInformationCharsetSettingTest extends BaseWebContextSensitiveTest {

    private static final String SETTING = "userNameCharset";

    private static final String READABLE = "a-z0-9 ._@-";

    private final ObjectMapper objectMapper = new ObjectMapper();

    private AnnotationConfigWebApplicationContext controllerContext;

    /**
     * The shipped row's description. Earlier tests can leave this row seeded
     * without one; the legacy page keeps the loaded form in the session, so a
     * missing description is refused as {@code NotNull} before the value is read.
     */
    private static final String SHIPPED_DESCRIPTION = "allowed characters in username fields";

    private List<String> valueBefore;

    private boolean descriptionAdded;

    private String settingId;

    private MockHttpSession session;

    @Configuration
    @EnableWebMvc
    static class TestConfig {
        @Bean
        SiteInformationRestController siteInformationRestController(ApplicationContext context) {
            return context.getParent().getAutowireCapableBeanFactory().createBean(SiteInformationRestController.class);
        }

        @Bean
        SiteInformationController siteInformationController(ApplicationContext context) {
            return context.getParent().getAutowireCapableBeanFactory().createBean(SiteInformationController.class);
        }

        @Bean
        SiteInformationMenuController siteInformationMenuController(ApplicationContext context) {
            return context.getParent().getAutowireCapableBeanFactory().createBean(SiteInformationMenuController.class);
        }
    }

    @Before
    public void init() {
        valueBefore = jdbcTemplate.queryForList("SELECT value FROM clinlims.site_information WHERE name = ?",
                String.class, SETTING);
        ensureSiteInformation(SETTING, READABLE);
        jdbcTemplate.update("UPDATE clinlims.site_information SET value = ? WHERE name = ?", READABLE, SETTING);
        descriptionAdded = jdbcTemplate.update(
                "UPDATE clinlims.site_information SET description = ? WHERE name = ? AND description IS NULL",
                SHIPPED_DESCRIPTION, SETTING) > 0;
        settingId = jdbcTemplate.queryForObject("SELECT id FROM clinlims.site_information WHERE name = ?", String.class,
                SETTING);
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(1);
        sessionData.setAdmin(true);
        session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, sessionData);
        controllerContext = new AnnotationConfigWebApplicationContext();
        controllerContext.setParent(webApplicationContext);
        controllerContext.setServletContext(webApplicationContext.getServletContext());
        controllerContext.register(TestConfig.class);
        controllerContext.refresh();
        mockMvc = MockMvcBuilders.webAppContextSetup(controllerContext).build();
    }

    @After
    public void tearDown() {
        if (controllerContext != null) {
            controllerContext.close();
        }
        if (valueBefore.isEmpty()) {
            jdbcTemplate.update("DELETE FROM clinlims.site_information WHERE name = ?", SETTING);
        } else {
            jdbcTemplate.update("UPDATE clinlims.site_information SET value = ? WHERE name = ?", valueBefore.get(0),
                    SETTING);
            if (descriptionAdded) {
                jdbcTemplate.update("UPDATE clinlims.site_information SET description = NULL WHERE name = ?", SETTING);
            }
        }
        new NameValidator().refreshConfiguration();
    }

    @Test
    public void aRangeWrittenHighToLowIsRefusedNamingItAndNothingIsStored() throws Exception {
        mockMvc.perform(save("z-a")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value("error.SiteInformation.charset.unreadable"))
                .andExpect(jsonPath("$.error").value(CoreMatchers.containsString("z-a")));

        assertEquals(READABLE, storedValue());
    }

    @Test
    public void anEmptyListIsRefused() throws Exception {
        mockMvc.perform(save("")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value("error.SiteInformation.charset.unreadable"));

        assertEquals(READABLE, storedValue());
    }

    @Test
    public void aReadableListIsStored() throws Exception {
        mockMvc.perform(save("a-z0-9._")).andExpect(status().isOk());

        assertEquals("a-z0-9._", storedValue());
    }

    /**
     * The legacy settings page (Legacy Admin) refuses the same list. A refused save
     * there redirected to the page with neither the setting nor the reason, so the
     * admin saw an empty form; it now returns to the setting and names why.
     */
    @Test
    public void theLegacyPageRefusesAnUnreadableListAndReturnsToTheSettingNamingWhy() throws Exception {
        mockMvc.perform(get("/ValidationConfiguration").param("ID", settingId).session(session));

        MvcResult result = mockMvc.perform(post("/ValidationConfiguration").param("ID", settingId).session(session)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).param("paramName", SETTING).param("value", "z-a"))
                .andReturn();

        assertEquals(302, result.getResponse().getStatus());
        assertEquals("/ValidationConfiguration?ID=" + settingId, result.getResponse().getRedirectedUrl());
        Errors refused = (Errors) result.getFlashMap().get(Constants.REQUEST_ERRORS);
        assertNotNull("the reason is carried to the page", refused);
        assertEquals(List.of("error.SiteInformation.charset.unreadable"),
                refused.getAllErrors().stream().map(ObjectError::getCode).collect(Collectors.toList()));
        assertEquals(READABLE, storedValue());
    }

    /**
     * A legacy save that is accepted returns to the Validation Configuration list.
     * That list was titled with a message key that does not exist, so the page
     * showed {@code validationConfig.browse.title}; it now uses the title of its
     * Admin menu entry.
     */
    @Test
    public void theLegacyListTheSaveReturnsToShowsItsTitle() throws Exception {
        MvcResult result = mockMvc.perform(
                get("/ValidationConfigurationMenu").servletPath("/ValidationConfigurationMenu").session(session))
                .andReturn();

        assertEquals(200, result.getResponse().getStatus());
        assertEquals("Field Validation Configuration",
                result.getRequest().getAttribute(IActionConstants.PAGE_TITLE_KEY));
    }

    /**
     * A legacy setting page outside Site Information and Result Configuration had
     * no title, so the browser showed the site's name; it now carries the title of
     * the list it belongs to.
     */
    @Test
    public void theLegacySettingPageShowsTheTitleOfItsList() throws Exception {
        MvcResult result = mockMvc.perform(get("/ValidationConfiguration").servletPath("/ValidationConfiguration")
                .param("ID", settingId).session(session)).andReturn();

        assertEquals(200, result.getResponse().getStatus());
        assertEquals("Field Validation Configuration",
                result.getRequest().getAttribute(IActionConstants.PAGE_TITLE_KEY));
    }

    /**
     * The legacy list describes each name-character setting through the row's
     * description key. The seeded rows name keys that no message file defined, so
     * the list showed the keys themselves.
     */
    @Test
    public void theLegacyListDescribesEachNameCharacterSetting() {
        for (String key : List.of("siteInfo.validationConfig.firstname", "siteInfo.validationConfig.lastname",
                "siteInfo.validationConfig.patientid", "siteInfo.validationConfig.username")) {
            String english = MessageUtil.getMessage(key, Locale.ENGLISH);
            assertNotEquals(key, english);
            assertNotEquals(key + " in French", english, MessageUtil.getMessage(key, Locale.FRENCH));
        }
    }

    private org.springframework.test.web.servlet.RequestBuilder save(String value) throws Exception {
        String json = mockMvc
                .perform(get("/rest/ValidationConfiguration").param("ID", settingId).session(session)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        Map<String, Object> form = objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {
        });
        form.put("value", value);
        return post("/rest/ValidationConfiguration").param("ID", settingId).session(session)
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(form));
    }

    private String storedValue() {
        return jdbcTemplate.queryForObject("SELECT value FROM clinlims.site_information WHERE name = ?", String.class,
                SETTING);
    }
}
