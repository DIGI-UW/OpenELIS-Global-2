package org.openelisglobal.compliance.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.annotation.Rollback;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * OGC-1682: the Compliance Standards list hands out the page it is asked for,
 * and searches, filters and sorts every standard on the server, so a standard
 * past the first page is still found and reachable.
 */
@Rollback
@Transactional
public class ComplianceStandardListTest extends BaseWebContextSensitiveTest {

    private final ObjectMapper json = new ObjectMapper();

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/compliance_standard_list.xml");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("admin", "N/A",
                List.of(new SimpleGrantedAuthority("ROLE_GLOBAL_ADMIN"))));
    }

    private List<String> idsListed(String... params) throws Exception {
        MockHttpServletRequestBuilder request = get("/rest/compliance/standards");
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        String body = mockMvc.perform(request).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
        List<String> ids = new ArrayList<>();
        for (JsonNode standard : json.readTree(body)) {
            ids.add(standard.get("id").asText());
        }
        return ids;
    }

    @Test
    public void aPageHoldsTheRequestedNumberOfStandardsAndTheNextPageContinues() throws Exception {
        assertEquals(List.of("40005", "40003"), idsListed("page", "0", "size", "2", "sortBy", "name"));
        assertEquals(List.of("40001", "40004"), idsListed("page", "1", "size", "2", "sortBy", "name"));
        assertEquals(List.of("40002"), idsListed("page", "2", "size", "2", "sortBy", "name"));
        assertEquals(List.of(), idsListed("page", "3", "size", "2", "sortBy", "name"));
    }

    @Test
    public void searchMatchesNameIssuingBodyRegulationNumberOrRegionIgnoringCase() throws Exception {
        assertEquals(List.of("40001", "40004"), idsListed("q", "MINISTRY"));
        assertEquals(List.of("40005", "40002"), idsListed("q", "ea-", "sortBy", "regulationNumber"));
        assertEquals(List.of("40003", "40001"), idsListed("q", "kenya", "sortBy", "name"));
        assertEquals(List.of("40003"), idsListed("q", "bottled"));
    }

    @Test
    public void searchTreatsWildcardCharactersAsText() throws Exception {
        assertEquals(List.of(), idsListed("q", "_"));
        assertEquals(List.of("40003"), idsListed("q", "100%"));
        assertEquals(List.of("40003"), idsListed("q", "%"));
    }

    @Test
    public void filtersByStatusRegionAndSampleType() throws Exception {
        assertEquals(List.of("40002"), idsListed("status", "DRAFT"));
        assertEquals(List.of("40003", "40001"), idsListed("countryRegion", "Kenya", "sortBy", "name"));
        assertEquals(List.of("40003", "40004"), idsListed("sampleType", "Food", "sortBy", "name"));
        assertEquals(List.of("40005"), idsListed("status", "ACTIVE", "countryRegion", "Uganda"));
    }

    @Test
    public void sortsByTheRequestedColumnInEitherDirection() throws Exception {
        assertEquals(List.of("40005", "40001", "40002", "40003", "40004"),
                idsListed("sortBy", "effectiveDate", "sortDir", "desc"));
        assertEquals(List.of("40001", "40005", "40003", "40002", "40004"), idsListed("sortBy", "status"));
        assertEquals(List.of("40001", "40004", "40002", "40005", "40003"),
                idsListed("sortBy", "issuingBody", "sortDir", "desc"));
        assertEquals(List.of("40002", "40004", "40001", "40003", "40005"),
                idsListed("sortBy", "name", "sortDir", "desc"));
    }

    @Test
    public void anUnknownSortColumnKeepsTheDefaultOrder() throws Exception {
        assertEquals(List.of("40003", "40005", "40002", "40001", "40004"),
                idsListed("sortBy", "id; drop table clinlims.compliance_standard"));
    }

    @Test
    public void sampleTypesListsEachDeclaredSampleTypeOnce() throws Exception {
        String body = mockMvc.perform(get("/rest/compliance/standards/sample-types")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<String> sampleTypes = new ArrayList<>();
        json.readTree(body).forEach(sampleType -> sampleTypes.add(sampleType.asText()));
        assertEquals(List.of("Food", "Wastewater", "Water"), sampleTypes);
    }
}
