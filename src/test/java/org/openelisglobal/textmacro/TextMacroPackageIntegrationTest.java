package org.openelisglobal.textmacro;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.textmacro.form.TextMacroAdminForm;
import org.openelisglobal.textmacro.form.TextMacroAdminQueryForm;
import org.openelisglobal.textmacro.form.TextMacroBulkRequestForm;
import org.openelisglobal.textmacro.service.TextMacroPackageConfigurationHandler;
import org.openelisglobal.textmacro.service.TextMacroService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class TextMacroPackageIntegrationTest extends BaseWebContextSensitiveTest {
    private static final String READING = "MICROBIOLOGY_CULTURE_READING";

    @Autowired
    private TextMacroService service;
    @Autowired
    private TextMacroPackageConfigurationHandler packages;
    @PersistenceContext
    private EntityManager entityManager;

    private final String suffix = lastEight(Long.toUnsignedString(System.nanoTime(), 36));

    private static String lastEight(String value) {
        return value.substring(value.length() - 8);
    }

    private void loadPackage(String version, String... phrases) throws Exception {
        StringBuilder csv = new StringBuilder("package,version,code,expansion_text,category,contexts\n");
        for (String phrase : phrases) {
            csv.append("Reviewed test package,").append(version).append(',').append(phrase).append('\n');
        }
        packages.processConfiguration(new ByteArrayInputStream(csv.toString().getBytes(StandardCharsets.UTF_8)),
                "reviewed-test-package.csv");
    }

    private TextMacroAdminForm local(String code, String text) {
        TextMacroAdminForm request = new TextMacroAdminForm();
        request.code = code;
        request.expansionText = text;
        request.category = "CULTURE";
        request.contexts = Set.of(READING);
        return service.save(null, request, TEST_SYS_USER_ID);
    }

    private int packageRows(String id) {
        entityManager.flush();
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM clinlims.text_macro_package WHERE macro_id = ?",
                Integer.class, Long.valueOf(id));
    }

    private TextMacroAdminForm phrase(String code) {
        TextMacroAdminQueryForm query = new TextMacroAdminQueryForm();
        query.setQ(code);
        query.setStatus("all");
        return service.searchAdmin(query).items.stream().filter(item -> item.code.equals(code)).findFirst()
                .orElseThrow();
    }

    @Test
    public void aPackageAddsItsPhrasesAsPackagedWithItsNameAndVersion() throws Exception {
        String code = ".p" + suffix;

        loadPackage("2026.1", code + ",Packaged text,CULTURE," + READING);

        TextMacroAdminForm added = phrase(code);
        assertEquals("PACKAGED", added.source);
        assertEquals("Reviewed test package", added.packageName);
        assertEquals("2026.1", added.packageVersion);
        assertEquals("Packaged text", added.expansionText);
        assertEquals(1, packages.getLastSummary().getCreated());
        assertEquals(1, packageRows(added.id));
    }

    @Test
    public void thePackageTableIsCreatedByItsChangeset() {
        assertEquals(Integer.valueOf(1),
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM databasechangelog WHERE id = '20261230T1020-OGC-1658-text-macro-package'",
                        Integer.class));
    }

    @Test
    public void aLocalPhraseWithAPackagedCodeIsKeptAndReportedAsACollision() throws Exception {
        String code = ".l" + suffix;
        local(code, "Our own text");

        loadPackage("2026.1", code + ",Packaged text,CULTURE," + READING);

        TextMacroAdminForm kept = phrase(code);
        assertEquals("LOCAL", kept.source);
        assertEquals("Our own text", kept.expansionText);
        assertEquals(1, packages.getLastSummary().getSkipped());
        assertTrue(packages.getLastSummary().getRows().get(0).reason().contains(code));
        assertEquals(0, packageRows(kept.id));
    }

    @Test
    public void aPackagedPhraseEditedHereBecomesLocalAndANewerPackageKeepsIt() throws Exception {
        String edited = ".e" + suffix, untouched = ".u" + suffix;
        loadPackage("2026.1", edited + ",First text,CULTURE," + READING, untouched + ",First text,CULTURE," + READING);
        TextMacroAdminForm change = phrase(edited);
        assertEquals(1, packageRows(change.id));
        change.expansionText = "Our edit";
        service.save(change.id, change, TEST_SYS_USER_ID);
        assertEquals(0, packageRows(change.id));

        loadPackage("2026.2", edited + ",Second text,CULTURE," + READING,
                untouched + ",Second text,CULTURE," + READING);

        assertEquals("LOCAL", phrase(edited).source);
        assertEquals("Our edit", phrase(edited).expansionText);
        assertEquals("Second text", phrase(untouched).expansionText);
        assertEquals("2026.2", phrase(untouched).packageVersion);
        assertEquals(1, packages.getLastSummary().getUpdated());
        assertEquals(1, packages.getLastSummary().getSkipped());
    }

    @Test
    public void aPackagedPhraseTurnedOffHereStaysPackagedAndOffWhenANewerPackageLoads() throws Exception {
        String code = ".a" + suffix;
        loadPackage("2026.1", code + ",First text,CULTURE," + READING);
        TextMacroAdminForm off = phrase(code);
        off.active = false;
        service.save(off.id, off, TEST_SYS_USER_ID);

        loadPackage("2026.2", code + ",Second text,CULTURE," + READING);

        TextMacroAdminForm updated = phrase(code);
        assertEquals("PACKAGED", updated.source);
        assertEquals("Second text", updated.expansionText);
        assertEquals("2026.2", updated.packageVersion);
        assertFalse(updated.active);
    }

    @Test
    public void theLibraryFiltersBySource() throws Exception {
        String ours = ".o" + suffix, theirs = ".t" + suffix;
        local(ours, "Our own text");
        loadPackage("2026.1", theirs + ",Packaged text,CULTURE," + READING);
        TextMacroAdminQueryForm query = new TextMacroAdminQueryForm();
        query.setQ(suffix);
        query.setStatus("all");

        query.setSource("local");
        assertEquals(List.of(ours), service.searchAdmin(query).items.stream().map(item -> item.code).toList());
        query.setSource("packaged");
        assertEquals(List.of(theirs), service.searchAdmin(query).items.stream().map(item -> item.code).toList());
    }

    @Test
    public void removingLocalPhrasesLeavesPackagedOnes() throws Exception {
        String ours = ".o" + suffix, theirs = ".t" + suffix;
        String ourId = local(ours, "Our own text").id;
        loadPackage("2026.1", theirs + ",Packaged text,CULTURE," + READING);
        TextMacroBulkRequestForm remove = new TextMacroBulkRequestForm();
        remove.action = "DELETE_LOCAL";
        remove.ids = List.of(ourId, phrase(theirs).id);

        assertEquals(1, service.bulk(remove, TEST_SYS_USER_ID).affectedCount);
        assertEquals("PACKAGED", phrase(theirs).source);
        assertEquals(1, packageRows(phrase(theirs).id));
    }
}
