package org.openelisglobal.admin.controller;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import org.hibernate.validator.messageinterpolation.ParameterMessageInterpolator;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.provider.validation.AlphanumAccessionValidator;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.config.ControllerSetup;
import org.openelisglobal.siteinformation.service.SiteInformationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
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

    private MockMvc labNumberMvc;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.setMessageInterpolator(new ParameterMessageInterpolator());
        validator.afterPropertiesSet();
        labNumberMvc = MockMvcBuilders.standaloneSetup(beanFactory.createBean(LabNumberManagementController.class))
                .setValidator(validator).setControllerAdvice(new ControllerSetup()).build();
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
