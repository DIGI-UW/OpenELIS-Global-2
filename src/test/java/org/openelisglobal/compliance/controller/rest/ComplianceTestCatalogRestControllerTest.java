package org.openelisglobal.compliance.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.annotation.Rollback;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.result.JsonPathResultMatchers;
import org.springframework.transaction.annotation.Transactional;

/**
 * The test catalog the Compliance Standards pages read: which tests are listed,
 * how their result type and options are described, which of them have
 * thresholds, and the sample type categories offered on a standard.
 */
@Rollback
@Transactional
public class ComplianceTestCatalogRestControllerTest extends BaseWebContextSensitiveTest {

    private static final String LEAD = "9801";
    private static final String COLIFORM = "9802";
    private static final String COLOUR = "9803";
    private static final String ODOUR = "9804";
    private static final String TURBIDITY = "9805";

    @Autowired
    private TypeOfSampleService typeOfSampleService;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/compliance-test-catalog.xml");
        typeOfSampleService.clearCache();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("admin", "N/A",
                List.of(new SimpleGrantedAuthority("ROLE_GLOBAL_ADMIN"))));
    }

    @Test
    public void catalogListsActiveTestsWithTheirDetails() throws Exception {
        ResultActions catalog = catalog().andExpect(entry(LEAD, "value").value("Lead"))
                .andExpect(entry(LEAD, "code").value("Lead in water")).andExpect(entry(LEAD, "loinc").value("9801-0"));

        assertEquals(List.of(LEAD, COLIFORM, COLOUR, ODOUR, TURBIDITY), sorted(catalog, "$[*].id"));
        assertEquals(List.of("Wastewater", "Water"), sorted(catalog, "$[?(@.id=='" + LEAD + "')].sampleTypes[*]"));
    }

    @Test
    public void dropdownResultsAreSelectAndNumbersAreNumeric() throws Exception {
        catalog().andExpect(entry(LEAD, "resultType").value("numeric"))
                .andExpect(entry(COLIFORM, "resultType").value("select"))
                .andExpect(entry(COLOUR, "resultType").value("select"))
                .andExpect(entry(ODOUR, "resultType").value("select"));
    }

    @Test
    public void optionsShowTheirTextOnceAndLeaveOutInactiveOnes() throws Exception {
        ResultActions catalog = catalog();

        assertEquals(List.of("Absent", "Present"), sorted(catalog, "$[?(@.id=='" + COLIFORM + "')].selectOptions[*]"));
        assertEquals(List.of("Clear"), sorted(catalog, "$[?(@.id=='" + COLOUR + "')].selectOptions[*]"));
    }

    @Test
    public void onlyActiveTestsWithAThresholdAreListedWithCompliance() throws Exception {
        ResultActions listed = withCompliance();

        assertEquals(List.of(LEAD, COLIFORM, COLOUR, ODOUR), sorted(listed, "$[*].id"));
    }

    @Test
    public void thresholdsAndStandardsAreCountedSeparately() throws Exception {
        withCompliance().andExpect(entry(LEAD, "thresholdCount").value(2))
                .andExpect(entry(LEAD, "standardCount").value(1)).andExpect(entry(COLIFORM, "thresholdCount").value(2))
                .andExpect(entry(COLIFORM, "standardCount").value(2));
    }

    @Test
    public void sampleTypeCategoriesAreUniqueAndSorted() throws Exception {
        ResultActions categories = mockMvc.perform(get("/rest/compliance/sample-type-categories"))
                .andExpect(status().isOk());

        assertEquals(List.of("Wastewater", "Water"), read(categories, "$[*]"));
    }

    private ResultActions catalog() throws Exception {
        return mockMvc.perform(get("/rest/compliance/test-catalog")).andExpect(status().isOk());
    }

    private ResultActions withCompliance() throws Exception {
        return mockMvc.perform(get("/rest/compliance/test-catalog/with-compliance")).andExpect(status().isOk());
    }

    private static JsonPathResultMatchers entry(String testId, String field) {
        return jsonPath("$[?(@.id=='" + testId + "')]." + field);
    }

    private static List<String> read(ResultActions response, String path) throws Exception {
        return JsonPath.read(response.andReturn().getResponse().getContentAsString(), path);
    }

    private static List<String> sorted(ResultActions response, String path) throws Exception {
        return read(response, path).stream().sorted().toList();
    }
}
