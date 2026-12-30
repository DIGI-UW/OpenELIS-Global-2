package org.openelisglobal.qaevent.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * View NCE offers the active NCE categories and types, plus the event's own
 * category and type when they have since been deactivated: the saved values
 * still show and save, and the other retired entries cannot be picked.
 *
 * <p>
 * The fixture's event 1744721660206 is saved with category 1 and type 1. Both
 * are deactivated here, together with category 2 and type 2, which the event
 * does not use; category 3 and type 3 stay active.
 */
public class ViewNonConformEventsCatalogTest extends BaseWebContextSensitiveTest {

    private static final String NCE_NUMBER = "1744721660206";

    @Autowired
    private DataSource dataSource;

    private final ObjectMapper mapper = new ObjectMapper();

    @Before
    public void retireTheSavedEntriesAndOneOther() throws Exception {
        executeDataSetWithStateManagement("testdata/nc-event.xml");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("UPDATE clinlims.nce_category SET active = false WHERE id IN (1, 2)");
        jdbc.update("UPDATE clinlims.nce_type SET active = false WHERE id IN (1, 2)");
    }

    @Test
    public void theCategoryListHoldsTheActiveCategoriesAndTheEventsOwn() throws Exception {
        assertEquals(List.of("1", "3"), ids(view().get("nceCategories")));
    }

    @Test
    public void theTypeListHoldsTheActiveTypesAndTheEventsOwn() throws Exception {
        assertEquals(List.of("1", "3"), ids(view().get("nceTypes")));
    }

    private JsonNode view() throws Exception {
        String body = mockMvc.perform(get("/rest/viewNonConformEvents").param("labNumber", "")
                .param("nceNumber", NCE_NUMBER).param("status", "")).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString();
        return mapper.readTree(body);
    }

    private static List<String> ids(JsonNode pairs) {
        List<String> ids = new ArrayList<>();
        pairs.forEach(pair -> ids.add(pair.get("id").asText()));
        ids.sort(null);
        return ids;
    }
}
