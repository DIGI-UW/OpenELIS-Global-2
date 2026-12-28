package org.openelisglobal.siteinformation.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.localization.service.LocalizationServiceImpl;
import org.openelisglobal.localization.service.LocalizationServiceImpl.LocalizationType;
import org.openelisglobal.localization.service.LocalizationValueService;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.siteinformation.service.SiteInformationDomainService;
import org.openelisglobal.siteinformation.service.SiteInformationService;
import org.openelisglobal.siteinformation.valueholder.SiteInformation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * A translated setting is stored as a translation, not on the setting's own
 * row, so a save from a page that loaded older text must be refused by the
 * translation's version.
 */
public class SiteInformationStaleTranslationTest extends BaseWebContextSensitiveTest {

    private static final String SETTING = "staleTranslationSetting";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private LocalizationService localizationService;
    @Autowired
    private LocalizationValueService localizationValueService;
    @Autowired
    private SiteInformationService siteInformationService;
    @Autowired
    private SiteInformationDomainService siteInformationDomainService;

    private AnnotationConfigWebApplicationContext controllerContext;
    private MockHttpSession session;
    private String localizationId;
    private String settingId;

    @Configuration
    @EnableWebMvc
    static class TestConfig {
        @Bean
        SiteInformationRestController siteInformationRestController(ApplicationContext context) {
            return context.getParent().getAutowireCapableBeanFactory().createBean(SiteInformationRestController.class);
        }
    }

    @Before
    public void init() {
        Localization localization = LocalizationServiceImpl.createNewLocalization("Heading", "Titre",
                LocalizationType.BANNER_LABEL);
        localization.setSysUserId("1");
        localizationId = localizationService.insert(localization);

        SiteInformation setting = new SiteInformation();
        setting.setName(SETTING);
        setting.setDescription("a translated setting");
        setting.setValueType("text");
        setting.setTag("localization");
        setting.setValue(localizationId);
        setting.setDomain(siteInformationDomainService.getByName("siteIdentity"));
        setting.setSysUserId("1");
        settingId = siteInformationService.insert(setting);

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
        jdbcTemplate.update("DELETE FROM clinlims.site_information WHERE name = ?", SETTING);
        jdbcTemplate.update("DELETE FROM clinlims.localization_value WHERE localization_id = CAST(? AS numeric)",
                localizationId);
        jdbcTemplate.update("DELETE FROM clinlims.localization WHERE id = CAST(? AS numeric)", localizationId);
    }

    @Test
    public void aSaveFromAnOlderPageIsRefusedAndStoresNothing() throws Exception {
        ObjectNode first = load();
        ObjectNode second = load();

        mockMvc.perform(save(first, "english", "New heading")).andExpect(status().isOk());
        mockMvc.perform(save(second, "french", "Nouveau titre")).andExpect(status().isConflict());

        assertEquals("New heading", storedValue("en"));
        assertEquals("Titre", storedValue("fr"));
    }

    @Test
    public void aSaveFromAPageOlderThanATranslationEditorChangeIsRefused() throws Exception {
        ObjectNode page = load();

        localizationValueService.setTranslation(localizationId, "en", "Editor heading", "1");
        mockMvc.perform(save(page, "french", "Nouveau titre")).andExpect(status().isConflict());

        assertEquals("Editor heading", storedValue("en"));
        assertEquals("Titre", storedValue("fr"));
    }

    private ObjectNode load() throws Exception {
        String json = mockMvc
                .perform(get("/rest/SiteInformation").param("ID", settingId).session(session)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return (ObjectNode) objectMapper.readTree(json);
    }

    private RequestBuilder save(ObjectNode form, String language, String text) throws Exception {
        ((ObjectNode) form.get("localization")).put(language, text);
        return post("/rest/SiteInformation").param("ID", settingId).session(session)
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(form));
    }

    private String storedValue(String locale) {
        return jdbcTemplate.queryForObject(
                "SELECT value FROM clinlims.localization_value"
                        + " WHERE localization_id = CAST(? AS numeric) AND locale = ?",
                String.class, localizationId, locale);
    }
}
