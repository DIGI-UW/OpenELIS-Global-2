package org.openelisglobal.admin.controller;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.InputStream;
import java.util.Map;
import org.hibernate.validator.messageinterpolation.ParameterMessageInterpolator;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.provider.validation.AlphanumAccessionValidator;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.config.ControllerSetup;
import org.openelisglobal.siteinformation.service.LabNumberSettingsConfigurationHandler;
import org.openelisglobal.siteinformation.service.SiteInformationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

/**
 * Admin > Lab Number Management (OGC-1748): Use Prefix decides whether new lab
 * numbers carry the prefix, and a prefix a site stored without the flag stays
 * in use when the page is saved unchanged.
 */
@Transactional
public class LabNumberManagementControllerIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String URL = "/rest/labnumbermanagement";

    @Autowired
    private SiteInformationService siteInformationService;

    @Autowired
    private AutowireCapableBeanFactory beanFactory;

    @Autowired
    private LabNumberSettingsConfigurationHandler labNumberSettings;

    private MockMvc labNumberMvc;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.setMessageInterpolator(new ParameterMessageInterpolator());
        validator.afterPropertiesSet();
        labNumberMvc = MockMvcBuilders.standaloneSetup(beanFactory.createBean(LabNumberManagementController.class))
                .setValidator(validator).setControllerAdvice(new ControllerSetup()).build();
        // the template row comes from the shipped lab number settings file, as on a
        // running server
        try (InputStream csv = new ClassPathResource("configuration/lab-number-settings/default.csv")
                .getInputStream()) {
            labNumberSettings.processConfiguration(csv, "default.csv");
        }
        store("ALPHANUM", "false", "");
    }

    @Test
    public void turningUsePrefixOff_storesNoPrefix_soLabNumbersCarryNone() throws Exception {
        save("{\"labNumberType\":\"ALPHANUM\",\"usePrefix\":true,\"alphanumPrefix\":\"cphl\"}");
        assertEquals("CPHL", stored(Property.ALPHANUM_ACCESSION_PREFIX));
        assertEquals("CPHL", new AlphanumAccessionValidator().getPrefix());

        labNumberMvc
                .perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"labNumberType\":\"ALPHANUM\",\"usePrefix\":false,\"alphanumPrefix\":\"CPHL\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.usePrefix").value(false))
                .andExpect(jsonPath("$.alphanumPrefix").value(""));

        assertEquals("", stored(Property.ALPHANUM_ACCESSION_PREFIX));
        assertEquals("false", stored(Property.USE_ALPHANUM_ACCESSION_PREFIX));
        assertEquals("", new AlphanumAccessionValidator().getPrefix());
        labNumberMvc.perform(get(URL)).andExpect(status().isOk()).andExpect(jsonPath("$.usePrefix").value(false))
                .andExpect(jsonPath("$.alphanumPrefix").value(""));
    }

    @Test
    public void aPrefixStoredWithoutTheFlag_showsAsInUse_andAnUnchangedSaveKeepsIt() throws Exception {
        store("ALPHANUM", "false", "CPHL");

        String shown = labNumberMvc.perform(get(URL)).andExpect(status().isOk())
                .andExpect(jsonPath("$.usePrefix").value(true)).andExpect(jsonPath("$.alphanumPrefix").value("CPHL"))
                .andReturn().getResponse().getContentAsString();
        save(shown);

        assertEquals("CPHL", stored(Property.ALPHANUM_ACCESSION_PREFIX));
        assertEquals("true", stored(Property.USE_ALPHANUM_ACCESSION_PREFIX));
        assertEquals("CPHL", new AlphanumAccessionValidator().getPrefix());
    }

    @Test
    public void noPrefixAndNoFlag_showsUsePrefixOff() throws Exception {
        labNumberMvc.perform(get(URL)).andExpect(status().isOk()).andExpect(jsonPath("$.usePrefix").value(false));
    }

    @Test
    public void theCustomFormat_storesItsTemplate_andShowsIt() throws Exception {
        save("{\"labNumberType\":\"CUSTOM\",\"usePrefix\":true,\"alphanumPrefix\":\"lab\","
                + "\"labNumberTemplate\":\" {PREFIX}-{YY}{MM}-{SEQ:4} \"}");

        assertEquals("CUSTOM", stored(Property.AccessionFormat));
        assertEquals("{PREFIX}-{YY}{MM}-{SEQ:4}", stored(Property.LAB_NUMBER_TEMPLATE));
        labNumberMvc.perform(get(URL)).andExpect(status().isOk()).andExpect(jsonPath("$.labNumberType").value("CUSTOM"))
                .andExpect(jsonPath("$.labNumberTemplate").value("{PREFIX}-{YY}{MM}-{SEQ:4}"));
    }

    @Test
    public void theCustomFormat_withAnInvalidTemplate_isRefused_andNothingIsStored() throws Exception {
        String before = stored(Property.LAB_NUMBER_TEMPLATE);

        labNumberMvc
                .perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(
                        "{\"labNumberType\":\"CUSTOM\",\"usePrefix\":false,\"labNumberTemplate\":\"{PREFIX}-{YYYY}\"}"))
                .andExpect(status().isBadRequest());

        assertEquals("ALPHANUM", stored(Property.AccessionFormat));
        assertEquals(before, stored(Property.LAB_NUMBER_TEMPLATE));
    }

    @Test
    public void theCustomFormat_withoutATemplate_isRefused() throws Exception {
        labNumberMvc
                .perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"labNumberType\":\"CUSTOM\",\"usePrefix\":false,\"labNumberTemplate\":\"\"}"))
                .andExpect(status().isBadRequest());

        assertEquals("ALPHANUM", stored(Property.AccessionFormat));
    }

    @Test
    public void anotherFormat_savedWithoutATemplate_keepsTheStoredTemplate() throws Exception {
        save("{\"labNumberType\":\"CUSTOM\",\"usePrefix\":false,\"labNumberTemplate\":\"{YYYY}{SEQ:6}\"}");
        save("{\"labNumberType\":\"ALPHANUM\",\"usePrefix\":false}");

        assertEquals("ALPHANUM", stored(Property.AccessionFormat));
        assertEquals("{YYYY}{SEQ:6}", stored(Property.LAB_NUMBER_TEMPLATE));
    }

    @Test
    public void thePreview_showsTheFirstNumber_orWhyTheTemplateIsInvalid() throws Exception {
        String year = String.valueOf(java.time.LocalDate.now().getYear());
        labNumberMvc.perform(get(URL + "/preview").param("template", "{PREFIX}-{YYYY}-{SEQ:5}").param("prefix", "lab"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.example").value("LAB-" + year + "-00001"));
        labNumberMvc.perform(get(URL + "/preview").param("template", "{PREFIX}-{YYYY}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.error").exists()).andExpect(jsonPath("$.example").doesNotExist());
    }

    @Test
    public void thePreview_acceptsATemplateWithSpacesAround_asSavingDoes() throws Exception {
        String year = String.valueOf(java.time.LocalDate.now().getYear());
        labNumberMvc
                .perform(get(URL + "/preview").param("template", " {PREFIX}-{YYYY}-{SEQ:5} ").param("prefix", "lab"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.example").value("LAB-" + year + "-00001"))
                .andExpect(jsonPath("$.error").doesNotExist());
    }

    @Test
    public void aPrefixWithCharactersOtherThanLettersAndDigits_isRefused_andNothingIsStored() throws Exception {
        store("ALPHANUM", "true", "LAB");

        for (String prefix : new String[] { "A#B", "LA/B", "L&D", "(AB)", "A B" }) {
            labNumberMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(
                    "{\"labNumberType\":\"ALPHANUM\",\"usePrefix\":true,\"alphanumPrefix\":\"" + prefix + "\"}"))
                    .andExpect(status().isBadRequest());
        }

        assertEquals("LAB", stored(Property.ALPHANUM_ACCESSION_PREFIX));
        assertEquals("LAB", new AlphanumAccessionValidator().getPrefix());
    }

    @Test
    public void spacesAroundThePrefix_areTrimmed() throws Exception {
        save("{\"labNumberType\":\"ALPHANUM\",\"usePrefix\":true,\"alphanumPrefix\":\" lab \"}");

        assertEquals("LAB", stored(Property.ALPHANUM_ACCESSION_PREFIX));
        assertEquals("LAB", new AlphanumAccessionValidator().getPrefix());
    }

    @Test
    public void aStoredBadPrefix_canBeTurnedOff() throws Exception {
        store("ALPHANUM", "true", "A#B");

        save("{\"labNumberType\":\"ALPHANUM\",\"usePrefix\":false,\"alphanumPrefix\":\"A#B\"}");

        assertEquals("", stored(Property.ALPHANUM_ACCESSION_PREFIX));
        assertEquals("false", stored(Property.USE_ALPHANUM_ACCESSION_PREFIX));
    }

    @Test
    public void aStoredBadPrefix_doesNotBlockSwitchingToLegacy() throws Exception {
        store("ALPHANUM", "true", "A#B");

        save("{\"labNumberType\":\"SITEYEARNUM\",\"usePrefix\":true,\"alphanumPrefix\":\"A#B\"}");

        assertEquals("SITEYEARNUM", stored(Property.AccessionFormat));
    }

    @Test
    public void aCustomTemplate_withABadPrefix_isRefused_andNothingIsStored() throws Exception {
        store("ALPHANUM", "true", "LAB");

        labNumberMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content("{\"labNumberType\":\"CUSTOM\",\"usePrefix\":true,\"alphanumPrefix\":\"A#B\","
                        + "\"labNumberTemplate\":\"{PREFIX}-{YYYY}-{SEQ:5}\"}"))
                .andExpect(status().isBadRequest());

        assertEquals("ALPHANUM", stored(Property.AccessionFormat));
        assertEquals("LAB", stored(Property.ALPHANUM_ACCESSION_PREFIX));
    }

    private void save(String body) throws Exception {
        labNumberMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
    }

    private void store(String format, String usePrefix, String prefix) {
        siteInformationService.updateSiteInformationByName(
                Map.of(Property.AccessionFormat.getDBName(), format, Property.USE_ALPHANUM_ACCESSION_PREFIX.getDBName(),
                        usePrefix, Property.ALPHANUM_ACCESSION_PREFIX.getDBName(), prefix));
        ConfigurationProperties.loadDBValuesIntoConfiguration();
    }

    private String stored(Property property) {
        String value = siteInformationService.getSiteInformationByName(property.getDBName()).getValue();
        return value == null ? "" : value;
    }
}
