package org.openelisglobal.common.rest;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * OGC-1786: the user form learns from {@code /rest/configuration-properties}
 * which characters the site allows in a login name, so it states and checks the
 * rule the server applies on save.
 */
public class DisplayListControllerLoginNameCharsetTest extends BaseWebContextSensitiveTest {

    private static final String ENDPOINT = "/rest/configuration-properties";

    private static final String SHIPPED_CHARSET = "a-zàâçéèêëîïôûùüÿñæœ ._@-";

    private final ObjectMapper objectMapper = new ObjectMapper();

    private AnnotationConfigWebApplicationContext controllerContext;

    private JdbcTemplate jdbc;

    private List<String> charsetBefore;

    private Long bannerLocalizationAdded;

    @Autowired
    private DataSource dataSource;

    @Configuration
    @EnableWebMvc
    static class TestConfig {
        @Bean
        DisplayListController displayListController(ApplicationContext context) {
            return context.getParent().getAutowireCapableBeanFactory().createBean(DisplayListController.class);
        }
    }

    @Before
    public void init() throws Exception {
        jdbc = new JdbcTemplate(dataSource);
        charsetBefore = jdbc.queryForList("SELECT value FROM clinlims.site_information WHERE name = 'userNameCharset'",
                String.class);
        ensureSiteInformation("userNameCharset", SHIPPED_CHARSET);
        ensureBannerLocalization();
        controllerContext = new AnnotationConfigWebApplicationContext();
        controllerContext.setParent(webApplicationContext);
        controllerContext.setServletContext(webApplicationContext.getServletContext());
        controllerContext.register(TestConfig.class);
        controllerContext.refresh();
        mockMvc = MockMvcBuilders.webAppContextSetup(controllerContext).build();
    }

    /**
     * Puts the setting back as it was found: an earlier test in the suite can
     * truncate site_information, and then the row this test added is removed again,
     * as is the banner heading row when this test added it.
     */
    @After
    public void tearDown() {
        if (charsetBefore.isEmpty()) {
            jdbc.update("DELETE FROM clinlims.site_information WHERE name = 'userNameCharset'");
        } else {
            setUserNameCharset(charsetBefore.get(0));
        }
        if (bannerLocalizationAdded != null) {
            jdbc.update("DELETE FROM clinlims.localization WHERE id = ?", bannerLocalizationAdded);
        }
        if (controllerContext != null) {
            controllerContext.close();
        }
    }

    @Test
    public void theSitesLoginNameCharactersReachTheBrowser() throws Exception {
        setUserNameCharset("a-z0-9._");

        assertEquals("a-z0-9._", configs().get(DisplayListController.USER_NAME_CHARSET));
    }

    @Test
    public void theShippedLoginNameCharactersAllowLettersSpacesAndDotUnderscoreAtHyphen() throws Exception {
        setUserNameCharset(SHIPPED_CHARSET);

        assertEquals(SHIPPED_CHARSET, configs().get(DisplayListController.USER_NAME_CHARSET));
    }

    /**
     * A stored list that cannot be read (a range written high to low) is not what
     * the server checks: it applies its own default list, and the browser is told
     * that list.
     */
    @Test
    public void anUnreadableSettingSendsTheCharactersTheServerApplies() throws Exception {
        setUserNameCharset("z-a");

        assertEquals("0-9a-z .'_@-", configs().get(DisplayListController.USER_NAME_CHARSET));
    }

    /**
     * The endpoint also returns the banner heading by its localization id; an
     * earlier test in the suite can leave that row missing, so it is put back.
     */
    private void ensureBannerLocalization() {
        String id = ConfigurationProperties.getInstance().getPropertyValue(Property.BANNER_TEXT);
        if (id == null || id.isBlank()) {
            return;
        }
        Integer present = jdbc.queryForObject("SELECT count(*) FROM clinlims.localization WHERE id = ?", Integer.class,
                Long.valueOf(id));
        if (present != null && present > 0) {
            return;
        }
        jdbc.update("INSERT INTO clinlims.localization (id, description, lastupdated) VALUES (?, ?, NOW())",
                Long.valueOf(id), "banner heading");
        bannerLocalizationAdded = Long.valueOf(id);
    }

    private void setUserNameCharset(String value) {
        jdbc.update("UPDATE clinlims.site_information SET value = ? WHERE name = 'userNameCharset'", value);
    }

    private Map<String, Object> configs() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(get(ENDPOINT)).andReturn().getResponse();
        assertEquals(HttpStatus.OK.value(), response.getStatus());
        return objectMapper.readValue(response.getContentAsString(StandardCharsets.UTF_8),
                new TypeReference<Map<String, Object>>() {
                });
    }
}
