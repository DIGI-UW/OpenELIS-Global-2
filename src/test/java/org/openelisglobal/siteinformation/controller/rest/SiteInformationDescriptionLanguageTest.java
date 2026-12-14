package org.openelisglobal.siteinformation.controller.rest;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * OGC-556: a setting's edit record says whether its description is in the
 * request's language, so the edit page keeps a French description from the
 * server over an English-only catalogue entry, and the catalogue's English over
 * the server's English fallback. The site-information controllers are left out
 * of the shared test context, so this test builds the REST controller in a
 * child context of its own. It reads the sortQaEvents instruction through a
 * setting row of its own: sibling fixtures replace the whole site_information
 * table, so the seeded sortQaEvents row may be gone when this class runs.
 */
public class SiteInformationDescriptionLanguageTest extends BaseWebContextSensitiveTest {

    private static final String SETTING = "ogc556DescriptionLanguage";

    private AnnotationConfigWebApplicationContext controllerContext;

    private String sortingId;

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
        jdbcTemplate.update("DELETE FROM clinlims.site_information WHERE name = ?", SETTING);
        jdbcTemplate.update(
                "INSERT INTO clinlims.site_information (id, name, value, value_type, instruction_key, lastupdated) "
                        + "VALUES (nextval('clinlims.site_information_seq'), ?, 'false', 'boolean', "
                        + "'siteInformation.instruction.sortQaEvents', now())",
                SETTING);
        sortingId = jdbcTemplate.queryForObject("SELECT id FROM clinlims.site_information WHERE name = ?", String.class,
                SETTING);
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
    }

    private JsonNode editRecord(String language) throws Exception {
        String body = mockMvc
                .perform(get("/rest/NonConformityConfiguration").param("ID", sortingId).header("Accept-Language",
                        language))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return new ObjectMapper().readTree(body);
    }

    @Test
    public void aFrenchRequestGetsTheFrenchDescriptionMarkedTranslated() throws Exception {
        JsonNode record = editRecord("fr");

        assertTrue(record.get("descriptionTranslated").asBoolean());
        assertTrue(record.get("description").asText(), record.get("description").asText().startsWith("Allumer"));
    }

    @Test
    public void anEnglishRequestIsNotMarkedTranslated() throws Exception {
        JsonNode record = editRecord("en");

        assertFalse(record.get("descriptionTranslated").asBoolean());
        assertTrue(record.get("description").asText(), record.get("description").asText().startsWith("Turning on"));
    }
}
