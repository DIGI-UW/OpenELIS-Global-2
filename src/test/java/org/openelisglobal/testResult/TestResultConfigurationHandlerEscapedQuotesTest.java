package org.openelisglobal.testResult;

import static org.junit.Assert.assertEquals;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;

public class TestResultConfigurationHandlerEscapedQuotesTest extends BaseWebContextSensitiveTest {

    private static final String CATEGORY = "Escaped Quote Answers";
    private static final String IN_CATEGORY = " IN (SELECT CAST(d.id AS VARCHAR) FROM clinlims.dictionary d"
            + " JOIN clinlims.dictionary_category c ON c.id = d.dictionary_category_id WHERE c.name = ?)";

    @Autowired
    @Qualifier("dictionaryConfigurationHandler")
    private DomainConfigurationHandler dictionaries;

    @Autowired
    @Qualifier("testResultConfigurationHandler")
    private DomainConfigurationHandler testResults;

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement("testdata/test-result.xml");
    }

    @After
    public void tearDown() {
        jdbcTemplate.update("DELETE FROM clinlims.test_result WHERE value" + IN_CATEGORY, CATEGORY);
        jdbcTemplate.update("DELETE FROM clinlims.dictionary WHERE CAST(id AS VARCHAR)" + IN_CATEGORY, CATEGORY);
        jdbcTemplate.update("DELETE FROM clinlims.dictionary_category WHERE name = ?", CATEGORY);
    }

    @Test
    public void aResultRowFindsTheAnswerTheDictionaryFileStoredWithAnEscapedQuote() throws Exception {
        load(dictionaries, "category,dictEntry\n" + CATEGORY + ",\"Tube 5\"\"\"\n");
        load(testResults, "testName,resultType,resultValue,dictionaryCategory\n" + "Blood Test,D,\"Tube 5\"\"\","
                + CATEGORY + "\n");

        String answerId = jdbcTemplate.queryForObject(
                "SELECT CAST(id AS VARCHAR) FROM clinlims.dictionary WHERE dict_entry = ? AND dictionary_category_id ="
                        + " (SELECT id FROM clinlims.dictionary_category WHERE name = ?)",
                String.class, "Tube 5\"", CATEGORY);
        assertEquals(List.of(answerId), jdbcTemplate.queryForList(
                "SELECT value FROM clinlims.test_result WHERE test_id = 1 AND value = ?", String.class, answerId));
    }

    private static void load(DomainConfigurationHandler handler, String csv) throws Exception {
        handler.processConfiguration(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)),
                "escaped-quotes.csv");
    }
}
