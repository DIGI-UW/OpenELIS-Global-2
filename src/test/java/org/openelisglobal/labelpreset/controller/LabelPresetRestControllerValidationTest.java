package org.openelisglobal.labelpreset.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.hibernate.validator.messageinterpolation.ParameterMessageInterpolator;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.provider.validation.AccessionNumberValidatorFactory;
import org.openelisglobal.common.provider.validation.AccessionNumberValidatorFactory.AccessionFormat;
import org.openelisglobal.common.provider.validation.IAccessionNumberValidator;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.labelpreset.controller.rest.LabelPresetRestController;
import org.openelisglobal.labelpreset.form.LabelPresetForm;
import org.openelisglobal.labelpreset.valueholder.BarcodeType;
import org.openelisglobal.labelpreset.valueholder.LabelPreset;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.aop.framework.AopProxyUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

/**
 * Integration tests for
 * {@link org.openelisglobal.labelpreset.controller.rest.LabelPresetRestController}
 * (OGC-285 M3).
 *
 * <p>
 * Uses real service + DAO + PostgreSQL via {@link BaseWebContextSensitiveTest}
 * and MockMvc. No @MockBean of code-under-test.
 *
 * <p>
 * Covers AC-2 (validation rejection), AC-3 (name collision), AC-4 (system
 * preset deactivation guard), AC-7 (duplicate creates copy).
 */
public class LabelPresetRestControllerValidationTest extends BaseWebContextSensitiveTest {

    private static final String TEST_PREFIX = "ctrl_test_";
    private static final String BASE_URL = "/api/labelPresets";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private DataSource dataSource;

    @Autowired
    private LabelPresetRestController labelPresetRestController;

    private JdbcTemplate jdbc;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        jdbc = new JdbcTemplate(dataSource);
        cleanTestData();
        executeDataSetWithStateManagement("testdata/system-user.xml");

        // The backend test classpath has no Jakarta EL implementation, so
        // Spring's OptionalValidatorFactoryBean silently degrades to a no-op and
        // @Valid @RequestBody validation never fires in the shared web context
        // (Tomcat supplies EL in production). Build an EL-free bean validator
        // (Hibernate Validator's ParameterMessageInterpolator) and wire it into
        // an ISOLATED standalone MockMvc, so these tests exercise the
        // controller's real @Valid -> BindingResult -> 422 + buildErrorBody
        // path end-to-end. Unwrap the security CGLIB proxy so @PreAuthorize does
        // not reject the request (auth ordering is covered elsewhere; this class
        // verifies validation). The unwrapped target keeps its real autowired
        // service + DAO + PostgreSQL, so the happy-path/DB cases below are
        // unaffected.
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.setMessageInterpolator(new ParameterMessageInterpolator());
        validator.afterPropertiesSet();
        LabelPresetRestController target = (LabelPresetRestController) AopProxyUtils
                .getSingletonTarget(labelPresetRestController);
        mockMvc = MockMvcBuilders.standaloneSetup(target != null ? target : labelPresetRestController)
                .setValidator(validator).build();
    }

    @After
    public void tearDown() {
        cleanTestData();
        if (originalAccessionFormat != null) {
            ConfigurationProperties.getInstance().setPropertyValue(Property.AccessionFormat, originalAccessionFormat);
            Mockito.reset(SpringContext.getBean(AccessionNumberValidatorFactory.class));
        }
    }

    private String originalAccessionFormat;

    /**
     * Configures the site's lab number format; the test context's validator factory
     * is a mock, so it answers with a validator of that format's prefix and length.
     */
    private void useLabNumbers(String format, String prefix, int maxLength) throws Exception {
        if (originalAccessionFormat == null) {
            originalAccessionFormat = ConfigurationProperties.getInstance().getPropertyValue(Property.AccessionFormat);
        }
        ConfigurationProperties.getInstance().setPropertyValue(Property.AccessionFormat, format);
        IAccessionNumberValidator validator = Mockito.mock(IAccessionNumberValidator.class);
        Mockito.when(validator.getPrefix()).thenReturn(prefix);
        Mockito.when(validator.getMaxAccessionLength()).thenReturn(maxLength);
        Mockito.when(SpringContext.getBean(AccessionNumberValidatorFactory.class)
                .getValidator(AccessionFormat.valueOf(format))).thenReturn(validator);
    }

    private void cleanTestData() {
        jdbc.execute("DELETE FROM clinlims.label_preset_field WHERE preset_id IN "
                + "(SELECT id FROM clinlims.label_preset WHERE name LIKE '" + TEST_PREFIX + "%')");
        jdbc.execute("DELETE FROM clinlims.label_preset WHERE name LIKE '" + TEST_PREFIX + "%'");
    }

    // ── AC-2: field validation rejections ────────────────────────────────────

    @Test
    public void post_missingName_returns422() throws Exception {
        LabelPresetForm form = buildValidForm(null);
        form.setName(null);
        mockMvc.perform(post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(form)))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    public void post_blankName_returns422() throws Exception {
        LabelPresetForm form = buildValidForm(null);
        form.setName("  ");
        mockMvc.perform(post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(form)))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    public void post_nameTooLong_returns422() throws Exception {
        LabelPresetForm form = buildValidForm(null);
        form.setName("a".repeat(121));
        mockMvc.perform(post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(form)))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    public void post_heightOutOfRange_returns422() throws Exception {
        LabelPresetForm form = buildValidForm(TEST_PREFIX + "height_bad");
        form.setHeightMm(3); // below min=5
        mockMvc.perform(post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(form)))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    public void post_widthOutOfRange_returns422() throws Exception {
        LabelPresetForm form = buildValidForm(TEST_PREFIX + "width_bad");
        form.setWidthMm(250); // above max=200
        mockMvc.perform(post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(form)))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    public void post_noBarcodeType_returns422() throws Exception {
        LabelPresetForm form = buildValidForm(TEST_PREFIX + "no_barcode_type");
        form.setBarcodeType(null);
        mockMvc.perform(post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(form)))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    public void post_noScopeSelected_returns422() throws Exception {
        LabelPresetForm form = buildValidForm(TEST_PREFIX + "no_scope");
        form.setPrintsPerOrder(false);
        form.setPrintsPerSample(false);
        MvcResult result = mockMvc
                .perform(post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(form)))
                .andExpect(status().isUnprocessableEntity()).andReturn();

        Map<String, Object> body = JSON.readValue(result.getResponse().getContentAsString(),
                new TypeReference<Map<String, Object>>() {
                });
        // Either fieldErrors or globalErrors should contain the scope violation
        @SuppressWarnings("unchecked")
        List<Object> globalErrors = (List<Object>) body.get("globalErrors");
        @SuppressWarnings("unchecked")
        List<Object> fieldErrors = (List<Object>) body.get("fieldErrors");
        assertTrue("Should report a scope violation",
                (globalErrors != null && !globalErrors.isEmpty()) || (fieldErrors != null && !fieldErrors.isEmpty()));
    }

    @Test
    public void post_maxPerSampleLessThanDefault_returns422() throws Exception {
        LabelPresetForm form = buildValidForm(TEST_PREFIX + "max_lt_default");
        form.setPrintsPerSample(true);
        form.setDefaultPerSample(10);
        form.setMaxPerSample(5); // max < default — invalid
        mockMvc.perform(post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(form)))
                .andExpect(status().isUnprocessableEntity());
    }

    // ── AC-3: name collision ──────────────────────────────────────────────────

    @Test
    public void post_duplicateNormalizedName_returns422() throws Exception {
        LabelPresetForm form1 = buildValidForm(TEST_PREFIX + "collision1");
        MvcResult r1 = mockMvc
                .perform(post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(form1)))
                .andExpect(status().isCreated()).andReturn();
        assertNotNull(JSON.readValue(r1.getResponse().getContentAsString(), LabelPreset.class).getId());

        // Same name with different case — should collide
        LabelPresetForm form2 = buildValidForm(TEST_PREFIX.toUpperCase() + "COLLISION1");
        mockMvc.perform(post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(form2)))
                .andExpect(status().isUnprocessableEntity());
    }

    // ── Happy path — create + get ─────────────────────────────────────────────

    @Test
    public void post_validForm_returns201WithId() throws Exception {
        LabelPresetForm form = buildValidForm(TEST_PREFIX + "created_ok");
        mockMvc.perform(post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(form)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(org.hamcrest.CoreMatchers.notNullValue()))
                .andExpect(jsonPath("$.name").value(TEST_PREFIX + "created_ok"))
                .andExpect(jsonPath("$.heightMm").value(20)).andExpect(jsonPath("$.widthMm").value(40))
                .andExpect(jsonPath("$.barcodeType").value("CODE_128"))
                .andExpect(jsonPath("$.printsPerSample").value(true));
    }

    @Test
    public void getById_existingPreset_returns200() throws Exception {
        LabelPresetForm form = buildValidForm(TEST_PREFIX + "get_by_id");
        MvcResult postResult = mockMvc
                .perform(post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(form)))
                .andExpect(status().isCreated()).andReturn();
        LabelPreset created = JSON.readValue(postResult.getResponse().getContentAsString(), LabelPreset.class);

        mockMvc.perform(get(BASE_URL + "/" + created.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(TEST_PREFIX + "get_by_id"));
    }

    @Test
    public void getById_nonExistentPreset_returns404() throws Exception {
        mockMvc.perform(get(BASE_URL + "/9999999")).andExpect(status().isNotFound());
    }

    // ── AC-4: system preset deactivation guard ────────────────────────────────

    @Test
    public void patch_activate_systemPreset_deactivate_returns422() throws Exception {
        // Get any system preset
        MvcResult listResult = mockMvc.perform(get(BASE_URL)).andExpect(status().isOk()).andReturn();
        List<LabelPreset> presets = JSON.readValue(listResult.getResponse().getContentAsString(),
                new TypeReference<List<LabelPreset>>() {
                });
        LabelPreset systemPreset = presets.stream().filter(p -> Boolean.TRUE.equals(p.getIsSystem())).findFirst()
                .orElse(null);
        assertNotNull("System presets (5 seeded) must be present for the deactivation-guard test", systemPreset);

        String body = "{\"isActive\": false}";
        MvcResult result = mockMvc.perform(patch(BASE_URL + "/" + systemPreset.getId() + "/activate")
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
        // Should be 422 due to system preset guard
        assertEquals("System preset deactivation should return 422", 422, result.getResponse().getStatus());
    }

    // ── AC-7: duplicate ───────────────────────────────────────────────────────

    @Test
    public void duplicate_createsNewNonSystemActivePreset() throws Exception {
        LabelPresetForm form = buildValidForm(TEST_PREFIX + "dup_source");
        MvcResult postResult = mockMvc
                .perform(post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(form)))
                .andExpect(status().isCreated()).andReturn();
        LabelPreset source = JSON.readValue(postResult.getResponse().getContentAsString(), LabelPreset.class);
        assertNotNull("Source should have an id", source.getId());

        String dupBody = "{\"name\": \"" + TEST_PREFIX + "dup_copy\"}";
        MvcResult dupResult = mockMvc
                .perform(post(BASE_URL + "/" + source.getId() + "/duplicate").contentType(MediaType.APPLICATION_JSON)
                        .content(dupBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(org.hamcrest.CoreMatchers.notNullValue()))
                .andExpect(jsonPath("$.name").value(TEST_PREFIX + "dup_copy"))
                .andExpect(jsonPath("$.isSystem").value(false)).andExpect(jsonPath("$.isActive").value(true))
                .andReturn();

        LabelPreset copy = JSON.readValue(dupResult.getResponse().getContentAsString(), LabelPreset.class);
        assertNotNull("Copy should have an id", copy.getId());
        assertTrue("Copy id should differ from source", !copy.getId().equals(source.getId()));

        MvcResult getSourceResult = mockMvc.perform(get(BASE_URL + "/" + source.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(source.getId()))
                .andExpect(jsonPath("$.name").value(TEST_PREFIX + "dup_source"))
                .andExpect(jsonPath("$.isSystem").value(false)).andExpect(jsonPath("$.isActive").value(true))
                .andReturn();
        LabelPreset reReadSource = JSON.readValue(getSourceResult.getResponse().getContentAsString(),
                LabelPreset.class);
        assertEquals("Source id must remain unchanged", source.getId(), reReadSource.getId());
        assertEquals("Source name must remain unchanged", TEST_PREFIX + "dup_source", reReadSource.getName());
        assertEquals("Source isSystem must remain unchanged", Boolean.FALSE, reReadSource.getIsSystem());
        assertEquals("Source isActive must remain unchanged", Boolean.TRUE, reReadSource.getIsActive());
    }

    // ── PUT update ────────────────────────────────────────────────────────────

    @Test
    public void put_updateExistingPreset_returns200() throws Exception {
        LabelPresetForm form = buildValidForm(TEST_PREFIX + "update_me");
        MvcResult createResult = mockMvc
                .perform(post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(form)))
                .andExpect(status().isCreated()).andReturn();
        LabelPreset created = JSON.readValue(createResult.getResponse().getContentAsString(), LabelPreset.class);

        LabelPresetForm updateForm = buildValidForm(TEST_PREFIX + "update_me");
        updateForm.setHeightMm(30);
        mockMvc.perform(put(BASE_URL + "/" + created.getId()).contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(updateForm))).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(TEST_PREFIX + "update_me"))
                .andExpect(jsonPath("$.heightMm").value(30));
    }

    @Test
    public void put_nonExistentPreset_returns404() throws Exception {
        LabelPresetForm form = buildValidForm(TEST_PREFIX + "nonexistent_put");
        mockMvc.perform(put(BASE_URL + "/9999999").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(form))).andExpect(status().isNotFound());
    }

    // ── OGC-1227: the editor's payload, re-saves and partial updates ─────────

    @Test
    public void put_fieldsEchoedFromGet_withUnknownProperties_returns200() throws Exception {
        LabelPreset created = createWithLabNumber(TEST_PREFIX + "echo_fields");
        String body = "{\"name\":\"" + TEST_PREFIX + "echo_fields\",\"heightMm\":30,\"widthMm\":40,"
                + "\"barcodeType\":\"CODE_128\",\"printsPerOrder\":false,\"printsPerSample\":true,"
                + "\"defaultPerOrder\":0,\"maxPerOrder\":10,\"defaultPerSample\":1,\"maxPerSample\":5,"
                + "\"isActive\":true,\"isSystem\":false,\"isUniversal\":false,\"lastupdated\":1789153178046,"
                + "\"fields\":[{\"lastupdated\":1789153178046,\"id\":" + created.getFields().get(0).getId()
                + ",\"fieldKey\":\"LAB_NUMBER\",\"sourceType\":\"SYSTEM\",\"isRequired\":true,\"displayOrder\":1}]}";

        MvcResult result = mockMvc
                .perform(put(BASE_URL + "/" + created.getId()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn();

        LabelPreset updated = JSON.readValue(result.getResponse().getContentAsString(), LabelPreset.class);
        assertEquals(Integer.valueOf(30), updated.getHeightMm());
        assertEquals(1, updated.getFields().size());
        assertEquals("LAB_NUMBER", updated.getFields().get(0).getFieldKey());
    }

    @Test
    public void put_secondSaveWithSameFields_returns200() throws Exception {
        LabelPreset created = createWithLabNumber(TEST_PREFIX + "resave");
        LabelPresetForm form = buildValidForm(TEST_PREFIX + "resave");
        form.setFields(List.of(fieldEntry("LAB_NUMBER", true, 1)));

        form.setHeightMm(31);
        mockMvc.perform(put(BASE_URL + "/" + created.getId()).contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(form))).andExpect(status().isOk());
        form.setHeightMm(32);
        mockMvc.perform(put(BASE_URL + "/" + created.getId()).contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(form))).andExpect(status().isOk());

        assertEquals(Integer.valueOf(1),
                jdbc.queryForObject("SELECT COUNT(*) FROM clinlims.label_preset_field WHERE preset_id = ?",
                        Integer.class, created.getId()));
        assertEquals(Integer.valueOf(32), jdbc.queryForObject(
                "SELECT height_mm FROM clinlims.label_preset WHERE id = ?", Integer.class, created.getId()));
    }

    @Test
    public void put_withoutFieldsKey_keepsStoredFields() throws Exception {
        LabelPreset created = createWithLabNumber(TEST_PREFIX + "partial");
        String body = "{\"name\":\"" + TEST_PREFIX + "partial\",\"heightMm\":30,\"widthMm\":40,"
                + "\"barcodeType\":\"CODE_128\",\"printsPerOrder\":false,\"printsPerSample\":true,"
                + "\"defaultPerOrder\":0,\"maxPerOrder\":10,\"defaultPerSample\":1,\"maxPerSample\":5,\"isActive\":true}";

        mockMvc.perform(put(BASE_URL + "/" + created.getId()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());

        MvcResult getResult = mockMvc.perform(get(BASE_URL + "/" + created.getId())).andExpect(status().isOk())
                .andReturn();
        LabelPreset after = JSON.readValue(getResult.getResponse().getContentAsString(), LabelPreset.class);
        assertEquals(Integer.valueOf(30), after.getHeightMm());
        assertEquals(1, after.getFields().size());
        assertEquals("LAB_NUMBER", after.getFields().get(0).getFieldKey());
    }

    @Test
    public void put_duplicateFieldKey_returns422() throws Exception {
        LabelPreset created = createWithLabNumber(TEST_PREFIX + "dup_key");
        LabelPresetForm form = buildValidForm(TEST_PREFIX + "dup_key");
        form.setFields(List.of(fieldEntry("LAB_NUMBER", true, 1), fieldEntry("LAB_NUMBER", false, 2)));

        MvcResult result = mockMvc
                .perform(put(BASE_URL + "/" + created.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(form)))
                .andExpect(status().isUnprocessableEntity()).andReturn();

        assertTrue("422 names the rule", result.getResponse().getContentAsString().contains("fields.unique"));
        assertEquals(Integer.valueOf(1),
                jdbc.queryForObject("SELECT COUNT(*) FROM clinlims.label_preset_field WHERE preset_id = ?",
                        Integer.class, created.getId()));
    }

    @Test
    public void put_duplicateDisplayOrder_returns422() throws Exception {
        LabelPreset created = createWithLabNumber(TEST_PREFIX + "dup_order");
        LabelPresetForm form = buildValidForm(TEST_PREFIX + "dup_order");
        form.setFields(List.of(fieldEntry("LAB_NUMBER", true, 1), fieldEntry("PATIENT_NAME", false, 1)));

        mockMvc.perform(put(BASE_URL + "/" + created.getId()).contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(form))).andExpect(status().isUnprocessableEntity());
    }

    @Test
    public void put_nullFieldEntry_returns422AndKeepsStoredFields() throws Exception {
        LabelPreset created = createWithLabNumber(TEST_PREFIX + "null_entry");
        String body = "{\"name\":\"" + TEST_PREFIX + "null_entry\",\"heightMm\":30,\"widthMm\":40,"
                + "\"barcodeType\":\"CODE_128\",\"printsPerOrder\":false,\"printsPerSample\":true,"
                + "\"defaultPerOrder\":0,\"maxPerOrder\":10,\"defaultPerSample\":1,\"maxPerSample\":5,"
                + "\"isActive\":true,\"fields\":[null]}";

        MvcResult result = mockMvc
                .perform(put(BASE_URL + "/" + created.getId()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnprocessableEntity()).andReturn();

        assertTrue("422 names the rule", result.getResponse().getContentAsString().contains("field.required"));
        assertEquals(Integer.valueOf(1),
                jdbc.queryForObject("SELECT COUNT(*) FROM clinlims.label_preset_field WHERE preset_id = ?",
                        Integer.class, created.getId()));
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private LabelPreset createWithLabNumber(String name) throws Exception {
        LabelPresetForm form = buildValidForm(name);
        form.setFields(List.of(fieldEntry("LAB_NUMBER", true, 1)));
        MvcResult result = mockMvc
                .perform(post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(form)))
                .andExpect(status().isCreated()).andReturn();
        return JSON.readValue(result.getResponse().getContentAsString(), LabelPreset.class);
    }

    // ── OGC-1445: Code 128 bar width for a label width ──────────────────────

    @Test
    public void code128Fit_saysTheNarrowestLabelWhoseBarsPrint() throws Exception {
        useLabNumbers("SITEYEARNUM", "DEV01", 20);
        JsonNode narrow = code128Fit(40, true);
        int minimumWidthMm = narrow.get("minimumWidthMm").asInt();

        assertTrue(narrow.get("code").asText(), narrow.get("code").asText().matches("DEV01\\d{15}\\.1"));
        assertEquals(0.25, narrow.get("minimumBarWidthMm").asDouble(), 0.0001);
        assertEquals(false, narrow.get("fits").asBoolean());
        assertTrue("bars on 40 mm are under the minimum", narrow.get("barWidthMm").asDouble() < 0.25);
        assertTrue("the label it names is wider", minimumWidthMm > 40);
        assertEquals(false, code128Fit(minimumWidthMm - 1, true).get("fits").asBoolean());
        JsonNode atMinimum = code128Fit(minimumWidthMm, true);
        assertEquals(true, atMinimum.get("fits").asBoolean());
        assertTrue(atMinimum.get("barWidthMm").asDouble() >= 0.25);
    }

    @Test
    public void code128Fit_aShortLabNumberFitsTheSameLabel() throws Exception {
        useLabNumbers("YEARNUM_SIX", null, 8);
        JsonNode shortNumber = code128Fit(40, true);

        assertTrue(shortNumber.get("code").asText(), shortNumber.get("code").asText().matches("\\d{8}\\.1"));
        assertEquals(true, shortNumber.get("fits").asBoolean());
    }

    @Test
    public void code128Fit_anOrderLabelCarriesTheBareLabNumber() throws Exception {
        useLabNumbers("SITEYEARNUM", "DEV01", 20);
        JsonNode orderLabel = code128Fit(40, false);
        JsonNode specimenLabel = code128Fit(40, true);

        assertEquals(specimenLabel.get("code").asText(), orderLabel.get("code").asText() + ".1");
        assertTrue("fewer characters print wider bars",
                orderLabel.get("barWidthMm").asDouble() > specimenLabel.get("barWidthMm").asDouble());
    }

    @Test
    public void code128Fit_refusesAWidthTheEditorRefuses() throws Exception {
        mockMvc.perform(get(BASE_URL + "/code128Fit").param("widthMm", "4")).andExpect(status().isBadRequest());
        mockMvc.perform(get(BASE_URL + "/code128Fit").param("widthMm", "201")).andExpect(status().isBadRequest());
    }

    @Test
    public void containerCode128Fit_aContainerCodeIsTooLongForCode128AtAnySize() throws Exception {
        JsonNode cryovial = containerCode128Fit(40, 15);
        JsonNode largest = containerCode128Fit(200, 200);

        assertTrue(cryovial.get("code").asText(),
                cryovial.get("code").asText().matches("PLT-[0-9a-f-]{36}-[0-9a-f-]{36}"));
        assertEquals(0.25, cryovial.get("minimumBarWidthMm").asDouble(), 0.0001);
        assertEquals(false, cryovial.get("fits").asBoolean());
        assertTrue("bars on 40 x 15 mm are under 0.05 mm", cryovial.get("barWidthMm").asDouble() < 0.05);
        assertFalse("no label width reaches the minimum", cryovial.hasNonNull("minimumWidthMm"));
        assertEquals(false, largest.get("fits").asBoolean());
        assertTrue("a larger label prints wider bars",
                largest.get("barWidthMm").asDouble() > cryovial.get("barWidthMm").asDouble());
    }

    @Test
    public void containerCode128Fit_refusesASizeTheEditorRefuses() throws Exception {
        for (String[] size : new String[][] { { "4", "15" }, { "201", "15" }, { "40", "4" }, { "40", "201" } }) {
            mockMvc.perform(get(BASE_URL + "/containerCode128Fit").param("widthMm", size[0]).param("heightMm", size[1]))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(get(BASE_URL + "/containerCode128Fit").param("widthMm", "40"))
                .andExpect(status().isBadRequest());
    }

    private JsonNode containerCode128Fit(int widthMm, int heightMm) throws Exception {
        MvcResult result = mockMvc.perform(get(BASE_URL + "/containerCode128Fit")
                .param("widthMm", String.valueOf(widthMm)).param("heightMm", String.valueOf(heightMm)))
                .andExpect(status().isOk()).andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode code128Fit(int widthMm, boolean perSample) throws Exception {
        MvcResult result = mockMvc.perform(get(BASE_URL + "/code128Fit").param("widthMm", String.valueOf(widthMm))
                .param("perSample", String.valueOf(perSample))).andExpect(status().isOk()).andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private LabelPresetForm.FieldEntry fieldEntry(String key, boolean required, int order) {
        LabelPresetForm.FieldEntry entry = new LabelPresetForm.FieldEntry();
        entry.setFieldKey(key);
        entry.setIsRequired(required);
        entry.setDisplayOrder(order);
        return entry;
    }

    private LabelPresetForm buildValidForm(String name) {
        LabelPresetForm form = new LabelPresetForm();
        form.setName(name != null ? name : TEST_PREFIX + "default_form");
        form.setHeightMm(20);
        form.setWidthMm(40);
        form.setBarcodeType(BarcodeType.CODE_128);
        form.setPrintsPerSample(true);
        form.setPrintsPerOrder(false);
        form.setDefaultPerSample(1);
        form.setMaxPerSample(5);
        form.setDefaultPerOrder(0);
        form.setMaxPerOrder(10);
        form.setIsActive(true);
        return form;
    }

    // ── OGC-1218: content field keys come from the catalogue ────────────────

    @Test
    public void post_unknownFieldKey_returns422NamingTheRule() throws Exception {
        LabelPresetForm form = buildValidForm(null);
        LabelPresetForm.FieldEntry known = new LabelPresetForm.FieldEntry();
        known.setFieldKey("PATIENT_NAME");
        known.setIsRequired(false);
        known.setDisplayOrder(2);
        LabelPresetForm.FieldEntry unknown = new LabelPresetForm.FieldEntry();
        unknown.setFieldKey("FAVOURITE_COLOUR");
        unknown.setIsRequired(false);
        unknown.setDisplayOrder(3);
        form.setFields(List.of(known, unknown));

        MvcResult result = mockMvc
                .perform(post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(form)))
                .andExpect(status().isUnprocessableEntity()).andReturn();
        assertTrue(result.getResponse().getContentAsString().contains("{error.labelpreset.field.key.unknown}"));
    }

    @Test
    public void post_cataloguedFieldKeys_areStoredWithLabNumberFirst() throws Exception {
        LabelPresetForm form = buildValidForm(null);
        form.setName(TEST_PREFIX + "catalogued_fields");
        LabelPresetForm.FieldEntry tests = new LabelPresetForm.FieldEntry();
        tests.setFieldKey("TESTS");
        tests.setIsRequired(true);
        tests.setDisplayOrder(4);
        LabelPresetForm.FieldEntry specimenType = new LabelPresetForm.FieldEntry();
        specimenType.setFieldKey("SPECIMEN_TYPE");
        specimenType.setIsRequired(false);
        specimenType.setDisplayOrder(2);
        form.setFields(List.of(tests, specimenType));

        mockMvc.perform(post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(form)))
                .andExpect(status().isCreated());

        List<String> stored = jdbc.queryForList(
                "SELECT field_key FROM clinlims.label_preset_field WHERE preset_id = "
                        + "(SELECT id FROM clinlims.label_preset WHERE name = ?) ORDER BY display_order",
                String.class, TEST_PREFIX + "catalogued_fields");
        assertEquals(List.of("LAB_NUMBER", "SPECIMEN_TYPE", "TESTS"), stored);
    }

    @Test
    public void post_withoutUserContext_returns401() throws Exception {
        SecurityContextHolder.clearContext();
        LabelPresetForm form = buildValidForm(TEST_PREFIX + "no_auth");

        mockMvc.perform(post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(form)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message").value("Authentication required"));
    }

    @Test
    public void post_withSecurityContextOnly_recordsActualAdminSysUserId() throws Exception {
        authenticateAs("jdoe");
        LabelPresetForm form = buildValidForm(TEST_PREFIX + "stateless_user");

        mockMvc.perform(post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(form)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.sysUserId").value("3"));
    }
}
