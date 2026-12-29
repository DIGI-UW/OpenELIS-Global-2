package org.openelisglobal.dictionary.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.configuration.service.CatalogImportService.FilePlan;
import org.openelisglobal.configuration.service.CatalogImportService.ImportPlan;
import org.openelisglobal.configuration.service.CatalogImportService.RowPlan;
import org.openelisglobal.configuration.service.CatalogImportServiceImpl;
import org.openelisglobal.configuration.service.CsvLoadSummary;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.mock.web.MockMultipartFile;

/**
 * Catalog Import previews a dictionaries file like the other catalog files, so
 * a lab can load a list such as its clinical findings (OGC-1686) from the Admin
 * page: the preview keeps nothing and counts what the apply then does, the
 * codes of an answer-terminology file in the same upload included.
 */
public class DictionaryConfigurationPreviewTest extends BaseWebContextSensitiveTest {

    private static final String CATEGORY = "Preview1686 Findings";
    private static final String FILE = "category,dictEntry,localAbbreviation,isActive,sortOrder,localization:en,localization:fr\n" //
            + CATEGORY + ",Fever1686,F1686,Y,1,Fever1686,Fievre1686\n" //
            + CATEGORY + ",Cough1686,C1686,Y,2,Cough1686,Toux1686\n" //
            + CATEGORY + ",Fever1686,F1686,N,3,Fever1686,Fievre1686\n" //
            + CATEGORY + ",Chills1686,F1686,Y,4,Chills1686,Frissons1686\n";

    private static final String ENTRIES = "category,dictEntry,localAbbreviation,isActive,sortOrder\n" //
            + CATEGORY + ",Fever1686,F1686,Y,1\n" //
            + CATEGORY + ",Cough1686,C1686,Y,2\n" //
            + CATEGORY + ",Chills1686,F1686,Y,3\n" //
            + CATEGORY + ",Headache1686,H1686,Y,4\n" //
            + CATEGORY + ",Nausea1686,N1686,Y,5\n";
    private static final String CODES = "category,dictEntry,source,code,relationship,displayName\n" //
            + CATEGORY + ",Fever1686,SNOMED,386661006,,Pyrexia1686\n" //
            + CATEGORY + ",Fever1686,SNOMED,386661006,,\n" //
            + CATEGORY + ",Cough1686,SNOMED,49727002,,\n" //
            + CATEGORY + ",Chills1686,SNOMED,43724002,,\n" //
            + CATEGORY + ",Rash1686,SNOMED,271807003,,\n" //
            + CATEGORY + ",Headache1686,SNOMED," + "9".repeat(81) + ",,\n" //
            + CATEGORY + ",Headache1686,SNOMED,25064002,,\n" //
            + CATEGORY + ",Headache1686,SNOMED,422587007,," + "n".repeat(256) + "\n" //
            + CATEGORY + ",Nausea1686,SNOMED,422587007,,\n";
    private static final String DISPLAY_KEY = "dictionary.preview1686.sore";

    private final List<String> importRuns = new ArrayList<>();

    @Autowired
    @Qualifier("dictionaryConfigurationHandler")
    private DomainConfigurationHandler dictionaries;

    @Autowired
    @Qualifier("answerTerminologyConfigurationHandler")
    private DomainConfigurationHandler answerTerminology;

    @Before
    public void setUp() {
        cleanup();
    }

    @After
    public void tearDown() {
        cleanup();
    }

    @Test
    public void aPreviewKeepsNothingAndCountsWhatTheApplyDoes() throws Exception {
        dictionaries.processConfiguration(bytes(FILE), "dictionaries-preview1686.csv", true);
        String preview = dictionaries.getLastSummary().toLine();

        assertEquals(Integer.valueOf(0), count("dictionary_category", "name = '" + CATEGORY + "'"));
        assertEquals(Integer.valueOf(0), count("dictionary", "dict_entry LIKE '%1686'"));
        assertEquals("SUMMARY file=dictionaries-preview1686.csv domain=dictionaries created=2 updated=1 skipped=1",
                preview);

        dictionaries.processConfiguration(bytes(FILE), "dictionaries-preview1686.csv");

        assertEquals(preview, dictionaries.getLastSummary().toLine());
        assertEquals(Integer.valueOf(2), count("dictionary", "dict_entry LIKE '%1686'"));
        assertEquals(Integer.valueOf(1), count("dictionary", "dict_entry = 'Fever1686' AND is_active = 'N'"));
    }

    @Test
    public void theCatalogImportOffersDictionariesAndLoadsThemBeforeTheirCodes() {
        assertTrue("the Catalog import page offers the domains that can be previewed", dictionaries.supportsDryRun());
        assertTrue(dictionaries.getLoadOrder() < answerTerminology.getLoadOrder());
    }

    @Test
    public void aPreviewFindsTheEntriesItsDictionariesFileAddsAndCountsTheirCodesAsTheApplyDoes() throws Exception {
        ImportPlan plan = preview(file("dictionaries-batch1686.csv", ENTRIES),
                file("answer-terminology-batch1686.csv", CODES));

        FilePlan codes = plan.files().get(1);
        assertEquals("answer-terminology", codes.domain());
        assertEquals(null, codes.error());
        assertEquals(
                List.of("2 CREATED null", "3 UPDATED null", "4 CREATED null",
                        "5 SKIPPED answer 'Chills1686' not found in category '" + CATEGORY + "'",
                        "6 SKIPPED answer 'Rash1686' not found in category '" + CATEGORY + "'",
                        "7 SKIPPED line 7 has a code longer than 80 characters",
                        "8 SKIPPED line 7 has a code longer than 80 characters",
                        "9 SKIPPED line 9 has a display name longer than 255 characters", "10 CREATED null"),
                outcomes(codes.rows()));
        assertEquals(Integer.valueOf(0), count("dictionary", "dict_entry LIKE '%1686'"));
        assertEquals(Integer.valueOf(0), mappings());

        dictionaries.processConfiguration(bytes(ENTRIES), "dictionaries-batch1686.csv");
        answerTerminology.processConfiguration(bytes(CODES), "answer-terminology-batch1686.csv");

        assertEquals(outcomes(codes.rows()), applied(answerTerminology.getLastSummary()));
        assertEquals(Integer.valueOf(3), mappings());
    }

    @Test
    public void anEntryMatchedByItsDisplayKeyKeepsItsNameInThePreviewAsInTheApply() throws Exception {
        dictionaries.processConfiguration(bytes("category,dictEntry,localAbbreviation,isActive,sortOrder,displayKey\n"
                + CATEGORY + ",Sore1686,S1686,Y,1," + DISPLAY_KEY + "\n"), "dictionaries-sore1686.csv");
        String sameKey = "category,dictEntry,localAbbreviation,isActive,sortOrder,displayKey\n" + CATEGORY
                + ",Sore throat1686,S1686,Y,1," + DISPLAY_KEY + "\n";
        String codes = "category,dictEntry,source,code,relationship,displayName\n" //
                + CATEGORY + ",Sore throat1686,SNOMED,267102003,,\n" //
                + CATEGORY + ",Sore1686,SNOMED,162397003,,\n";

        ImportPlan plan = preview(file("dictionaries-key1686.csv", sameKey),
                file("answer-terminology-key1686.csv", codes));

        List<String> previewed = outcomes(plan.files().get(1).rows());
        assertEquals(List.of("2 SKIPPED answer 'Sore throat1686' not found in category '" + CATEGORY + "'",
                "3 CREATED null"), previewed);
        assertEquals(Integer.valueOf(0), mappings());

        dictionaries.processConfiguration(bytes(sameKey), "dictionaries-key1686.csv");
        answerTerminology.processConfiguration(bytes(codes), "answer-terminology-key1686.csv");

        assertEquals(previewed, applied(answerTerminology.getLastSummary()));
    }

    @Test
    public void theEntriesOneDictionariesPreviewAddsAreForgottenWhenThatPreviewEnds() throws Exception {
        preview(file("dictionaries-batch1686.csv", ENTRIES), file("answer-terminology-batch1686.csv", CODES));

        ImportPlan codesAlone = preview(file("answer-terminology-batch1686.csv", CODES));

        assertEquals("2 SKIPPED answer 'Fever1686' not found in category '" + CATEGORY + "'",
                outcomes(codesAlone.files().get(0).rows()).get(0));
    }

    @Test
    public void anAnswerTerminologyDryRunOutsideAPreviewDoesNotFindWhatAnotherDryRunAdded() throws Exception {
        dictionaries.processConfiguration(bytes(ENTRIES), "dictionaries-batch1686.csv", true);

        answerTerminology.processConfiguration(bytes(CODES), "answer-terminology-batch1686.csv", true);

        assertEquals("2 SKIPPED answer 'Fever1686' not found in category '" + CATEGORY + "'",
                applied(answerTerminology.getLastSummary()).get(0));
    }

    private ImportPlan preview(MockMultipartFile... files) {
        CatalogImportServiceImpl catalogImport = new CatalogImportServiceImpl();
        applicationContext.getAutowireCapableBeanFactory().autowireBean(catalogImport);
        ImportPlan plan = catalogImport.preview(List.of(files), null, "1");
        importRuns.add(plan.importRunId());
        return plan;
    }

    private static MockMultipartFile file(String name, String csv) {
        return new MockMultipartFile("files", name, "text/csv", csv.getBytes(StandardCharsets.UTF_8));
    }

    private static List<String> outcomes(List<RowPlan> rows) {
        return rows.stream().sorted(Comparator.comparingInt(RowPlan::lineNumber))
                .map(row -> row.lineNumber() + " " + row.outcome() + " " + row.reason()).toList();
    }

    private static List<String> applied(CsvLoadSummary summary) {
        return summary.getRows().stream().sorted(Comparator.comparingInt(CsvLoadSummary.RowOutcome::lineNumber))
                .map(row -> row.lineNumber() + " " + row.outcome() + " " + row.reason()).toList();
    }

    private Integer mappings() {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM clinlims.dictionary_terminology_mapping m"
                        + " JOIN clinlims.dictionary d ON d.id = m.dictionary_id"
                        + " JOIN clinlims.dictionary_category c ON c.id = d.dictionary_category_id WHERE c.name = ?",
                Integer.class, CATEGORY);
    }

    private ByteArrayInputStream bytes(String csv) {
        return new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8));
    }

    private Integer count(String table, String where) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims." + table + " WHERE " + where, Integer.class);
    }

    private void cleanup() {
        String ours = " FROM clinlims.dictionary WHERE dictionary_category_id IN"
                + " (SELECT id FROM clinlims.dictionary_category WHERE name = ?)";
        jdbcTemplate.update(
                "DELETE FROM clinlims.dictionary_terminology_mapping WHERE dictionary_id IN (SELECT id" + ours + ")",
                CATEGORY);
        for (String run : importRuns) {
            jdbcTemplate.update("DELETE FROM clinlims.configuration_import_run WHERE id = ?", run);
        }
        importRuns.clear();
        List<Long> localizations = jdbcTemplate.queryForList(
                "SELECT name_localization_id" + ours + " AND name_localization_id IS NOT NULL", Long.class, CATEGORY);
        jdbcTemplate.update("DELETE" + ours, CATEGORY);
        jdbcTemplate.update("DELETE FROM clinlims.dictionary_category WHERE name = ?", CATEGORY);
        for (Long localization : localizations) {
            jdbcTemplate.update("DELETE FROM clinlims.localization_value WHERE localization_id = ?", localization);
            jdbcTemplate.update("DELETE FROM clinlims.localization WHERE id = ?", localization);
        }
    }
}
