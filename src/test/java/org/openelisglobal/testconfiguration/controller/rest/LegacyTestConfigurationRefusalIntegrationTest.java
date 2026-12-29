package org.openelisglobal.testconfiguration.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import javax.sql.DataSource;
import org.hamcrest.CoreMatchers;
import org.hibernate.validator.messageinterpolation.ParameterMessageInterpolator;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.method.service.MethodService;
import org.openelisglobal.testconfiguration.controller.MethodCreateController;
import org.springframework.aop.framework.AopProxyUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

/**
 * OGC-1234: the legacy test-management endpoints answered 200 with the form
 * when they refused a save (invalid input, or a failure the service threw), so
 * every one of those screens reported success. A refusal for invalid input is
 * now a 400 naming the fields, a collision with an existing record a 409, and
 * nothing is written.
 *
 * <p>
 * The shared test web context has no Jakarta EL, so {@code @Valid} never fires
 * there; the controllers run through a standalone MockMvc with an EL-free
 * validator, against the same beans and database.
 */
public class LegacyTestConfigurationRefusalIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String UOM_PREFIX = "LTCRIT";
    private static final String METHOD_NAME = "LTCRIT Method";
    /** Ids for the Results and Validation roles if this test must seed them. */
    private static final long RESULTS_ROLE_ID = 95501L;
    private static final long VALIDATION_ROLE_ID = 95502L;

    @Autowired
    private DataSource dataSource;
    @Autowired
    private UomCreateRestController uomCreateRestController;
    @Autowired
    private MethodCreateRestController methodCreateRestController;
    @Autowired
    private MethodCreateController methodCreateController;
    @Autowired
    private MethodService methodService;
    @Autowired
    private MethodRenameEntryRestController methodRenameEntryRestController;
    @Autowired
    private TestSectionRenameEntryRestController testSectionRenameEntryRestController;
    @Autowired
    private TestSectionOrderRestController testSectionOrderRestController;

    private JdbcTemplate jdbc;
    private MockMvc validatingMvc;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        jdbc = new JdbcTemplate(dataSource);
        cleanup();
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.setMessageInterpolator(new ParameterMessageInterpolator());
        validator.afterPropertiesSet();
        validatingMvc = MockMvcBuilders
                .standaloneSetup(target(uomCreateRestController), target(methodCreateRestController),
                        target(methodRenameEntryRestController), target(testSectionRenameEntryRestController),
                        target(testSectionOrderRestController), target(methodCreateController))
                .setValidator(validator).build();
    }

    @After
    public void tearDown() {
        cleanup();
    }

    @Test
    public void uomCreate_withMarkupInTheName_is400WithTheField_andCreatesNothing() throws Exception {
        postJson("/rest/UomCreate", "{\"uomEnglishName\":\"" + UOM_PREFIX + "<b>x</b>\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("validation"))
                .andExpect(jsonPath("$.fieldErrors[*].field", CoreMatchers.hasItem("uomEnglishName")));

        assertEquals(Integer.valueOf(0), uomCount());
    }

    @Test
    public void uomCreate_isCreatedOnce_andTheSameNameAgainIs409() throws Exception {
        postJson("/rest/UomCreate", "{\"uomEnglishName\":\"" + UOM_PREFIX + "mL\"}").andExpect(status().isOk());
        postJson("/rest/UomCreate", "{\"uomEnglishName\":\"" + UOM_PREFIX + "mL\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("duplicate"));

        assertEquals(Integer.valueOf(1), uomCount());
    }

    @Test
    public void methodRename_withABlankEnglishName_is400WithTheField() throws Exception {
        postJson("/rest/MethodRenameEntry", "{\"methodId\":\"1\",\"nameEnglish\":\"\",\"nameFrench\":\"Methode\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[*].field", CoreMatchers.hasItem("nameEnglish")));
    }

    @Test
    public void testSectionRename_withMarkupInTheName_is400WithTheField() throws Exception {
        postJson("/rest/TestSectionRenameEntry",
                "{\"testSectionId\":\"1\",\"nameEnglish\":\"<script>x</script>\",\"nameFrench\":\"Unite\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[*].field", CoreMatchers.hasItem("nameEnglish")));
    }

    @Test
    public void testSectionOrder_withNoChangeList_is400() throws Exception {
        postJson("/rest/TestSectionOrder", "{\"jsonChangeList\":\"\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation"));
    }

    /**
     * Manage Methods is the only method page left; a taken name used to come back
     * 200 with nothing written, so the page reported success.
     */
    @Test
    public void methodCreate_isCreatedOnce_andTheSameNameAgainIs409() throws Exception {
        ensureRole(RESULTS_ROLE_ID, Constants.ROLE_RESULTS);
        ensureRole(VALIDATION_ROLE_ID, Constants.ROLE_VALIDATION);
        String body = "{\"methodEnglishName\":\"" + METHOD_NAME + "\",\"methodFrenchName\":\"" + METHOD_NAME
                + " FR\",\"methodCode\":\"refusal-1\"}";
        postJson("/rest/MethodCreate", body).andExpect(status().isOk());
        postJson("/rest/MethodCreate", body).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("duplicate"));

        assertEquals(Integer.valueOf(1),
                jdbc.queryForObject("SELECT count(*) FROM clinlims.method WHERE name = ?", Integer.class, METHOD_NAME));
        assertEquals("REFUSAL-1",
                jdbc.queryForObject("SELECT code FROM clinlims.method WHERE name = ?", String.class, METHOD_NAME));
    }

    /**
     * #3481: a deleted method leaves its modules, and its name can be used again.
     */
    @Test
    public void methodCreate_afterTheMethodWasDeleted_savesTheSameNameAgain() throws Exception {
        ensureRole(RESULTS_ROLE_ID, Constants.ROLE_RESULTS);
        ensureRole(VALIDATION_ROLE_ID, Constants.ROLE_VALIDATION);
        String body = "{\"methodEnglishName\":\"" + METHOD_NAME + "\",\"methodFrenchName\":\"" + METHOD_NAME
                + " FR\",\"methodCode\":\"%s\"}";
        postJson("/rest/MethodCreate", String.format(body, "REFUSAL-1")).andExpect(status().isOk());
        methodService.deleteUserMethod(jdbc.queryForObject(
                "SELECT CAST(id AS varchar) FROM clinlims.method WHERE name = ?", String.class, METHOD_NAME), "1");

        postJson("/rest/MethodCreate", String.format(body, "REFUSAL-2")).andExpect(status().isOk());

        assertEquals("REFUSAL-2",
                jdbc.queryForObject("SELECT code FROM clinlims.method WHERE name = ?", String.class, METHOD_NAME));
        assertEquals("each module is still there once", Integer.valueOf(3), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.system_module WHERE name LIKE ?", Integer.class, "%:" + METHOD_NAME));
    }

    /** #3481: the shipped data holds some lab units' modules twice. */
    @Test
    public void methodCreate_withAModuleNameStoredTwice_isSaved() throws Exception {
        ensureRole(RESULTS_ROLE_ID, Constants.ROLE_RESULTS);
        ensureRole(VALIDATION_ROLE_ID, Constants.ROLE_VALIDATION);
        for (int i = 0; i < 2; i++) {
            jdbc.update(
                    "INSERT INTO clinlims.system_module (id, name, description)"
                            + " VALUES (nextval('clinlims.system_module_seq'), ?, 'LTCRIT')",
                    "Workplan:" + METHOD_NAME);
        }

        postJson("/rest/MethodCreate", "{\"methodEnglishName\":\"" + METHOD_NAME + "\",\"methodFrenchName\":\""
                + METHOD_NAME + " FR\",\"methodCode\":\"REFUSAL-1\"}").andExpect(status().isOk());
    }

    /** #3481: the older page saves the code too, and refuses one already taken. */
    @Test
    public void legacyMethodCreate_savesTheCode_andRefusesATakenOne() throws Exception {
        ensureRole(RESULTS_ROLE_ID, Constants.ROLE_RESULTS);
        ensureRole(VALIDATION_ROLE_ID, Constants.ROLE_VALIDATION);

        postLegacyMethod(METHOD_NAME, "refusal-1").andExpect(redirectedUrl("/MethodCreate"));
        assertEquals("REFUSAL-1",
                jdbc.queryForObject("SELECT code FROM clinlims.method WHERE name = ?", String.class, METHOD_NAME));

        String second = METHOD_NAME + " Two";
        postLegacyMethod(second, "Refusal-1").andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "methodCode"));
        postLegacyMethod(second, "").andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "methodCode"));
        assertEquals(Integer.valueOf(0),
                jdbc.queryForObject("SELECT count(*) FROM clinlims.method WHERE name = ?", Integer.class, second));
    }

    private ResultActions postLegacyMethod(String name, String code) throws Exception {
        return validatingMvc.perform(post("/MethodCreate").param("methodEnglishName", name)
                .param("methodFrenchName", name + " FR").param("methodCode", code).session(adminSession()));
    }

    /**
     * A method create grants the Results and Validation roles on the method's
     * modules by role name, so both must exist; other fixtures truncate the shared
     * role seed, so they are seeded here when absent rather than assumed.
     */
    private void ensureRole(long id, String name) {
        Integer present = jdbc.queryForObject("SELECT count(*) FROM clinlims.system_role WHERE trim(name) = ?",
                Integer.class, name);
        if (present == 0) {
            jdbc.update(
                    "INSERT INTO clinlims.system_role (id, name, description, is_grouping_role, display_key,"
                            + " active, editable) VALUES (?, ?, ?, false, ?, true, false)",
                    id, name, name + " role", "role." + name.toLowerCase());
        }
    }

    /**
     * Manage Methods renames a method through MethodRenameEntry. A name another
     * method already has used to be written anyway, and an unknown method was a
     * 500; both are now refused and nothing is changed.
     */
    @Test
    public void methodRename_refusesATakenName_andAnUnknownMethod_andRenamesOtherwise() throws Exception {
        ensureRole(RESULTS_ROLE_ID, Constants.ROLE_RESULTS);
        ensureRole(VALIDATION_ROLE_ID, Constants.ROLE_VALIDATION);
        String second = METHOD_NAME + " Two";
        postJson("/rest/MethodCreate", "{\"methodEnglishName\":\"" + METHOD_NAME + "\",\"methodFrenchName\":\""
                + METHOD_NAME + " FR\",\"methodCode\":\"REFUSAL-1\"}").andExpect(status().isOk());
        postJson("/rest/MethodCreate", "{\"methodEnglishName\":\"" + second + "\",\"methodFrenchName\":\"" + second
                + " FR\",\"methodCode\":\"REFUSAL-2\"}").andExpect(status().isOk());
        String firstId = jdbc.queryForObject("SELECT CAST(id AS varchar) FROM clinlims.method WHERE name = ?",
                String.class, METHOD_NAME);

        postJson("/rest/MethodRenameEntry",
                "{\"methodId\":\"" + firstId + "\",\"nameEnglish\":\"" + second + "\",\"nameFrench\":\"Autre\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("duplicate"));
        assertEquals(METHOD_NAME, englishNameOf(firstId));

        postJson("/rest/MethodRenameEntry",
                "{\"methodId\":\"99999999\",\"nameEnglish\":\"Nowhere\",\"nameFrench\":\"Nulle part\"}")
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.error").value("notFound"));

        postJson("/rest/MethodRenameEntry", "{\"methodId\":\"" + firstId + "\",\"nameEnglish\":\"" + METHOD_NAME
                + " Renamed\",\"nameFrench\":\"Renommee\"}").andExpect(status().isOk());
        assertEquals(METHOD_NAME + " Renamed", englishNameOf(firstId));
    }

    private String englishNameOf(String methodId) {
        return jdbc.queryForObject("SELECT lv.value FROM clinlims.method m JOIN clinlims.localization_value lv"
                + " ON lv.localization_id = m.name_localization_id AND lv.locale = 'en' WHERE m.id = CAST(? AS numeric)",
                String.class, methodId);
    }

    private ResultActions postJson(String url, String body) throws Exception {
        return validatingMvc
                .perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body).session(adminSession()));
    }

    private Integer uomCount() {
        return jdbc.queryForObject("SELECT count(*) FROM clinlims.unit_of_measure WHERE name LIKE ?", Integer.class,
                UOM_PREFIX + "%");
    }

    private void cleanup() {
        jdbc.update("DELETE FROM clinlims.unit_of_measure WHERE name LIKE ?", UOM_PREFIX + "%");
        jdbc.update("DELETE FROM clinlims.system_role_module WHERE system_module_id IN (SELECT id FROM"
                + " clinlims.system_module WHERE name LIKE ?)", "%:" + METHOD_NAME + "%");
        jdbc.update("DELETE FROM clinlims.system_module WHERE name LIKE ?", "%:" + METHOD_NAME + "%");
        jdbc.update("DELETE FROM clinlims.localization_value WHERE localization_id IN (SELECT name_localization_id"
                + " FROM clinlims.method WHERE name LIKE ?)", METHOD_NAME + "%");
        jdbc.update(
                "WITH removed AS (DELETE FROM clinlims.method WHERE name LIKE ? RETURNING name_localization_id)"
                        + " DELETE FROM clinlims.localization WHERE id IN (SELECT name_localization_id FROM removed)",
                METHOD_NAME + "%");
    }

    private static Object target(Object bean) {
        Object target = AopProxyUtils.getSingletonTarget(bean);
        return target != null ? target : bean;
    }

    private static MockHttpSession adminSession() {
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(1);
        sessionData.setAdmin(true);
        MockHttpSession httpSession = new MockHttpSession();
        httpSession.setAttribute(IActionConstants.USER_SESSION_DATA, sessionData);
        return httpSession;
    }
}
