package org.openelisglobal.textmacro.service;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.stream.Collectors;
import org.openelisglobal.configuration.service.AbstractCatalogCsvHandler;
import org.openelisglobal.configuration.service.CsvLoadSummary;
import org.openelisglobal.configuration.service.CsvRow;
import org.openelisglobal.configuration.service.RowTransactionRunner;
import org.openelisglobal.textmacro.form.TextMacroAdminForm;
import org.springframework.stereotype.Component;

@Component
public class TextMacroPackageConfigurationHandler extends AbstractCatalogCsvHandler {
    private final TextMacroService phrases;

    public TextMacroPackageConfigurationHandler(TextMacroService phrases) {
        this.phrases = phrases;
    }

    @Override
    public String getDomainName() {
        return "text-macro-packages";
    }

    @Override
    public int getLoadOrder() {
        return 900;
    }

    @Override
    protected String[] requiredColumns() {
        return new String[] { "package", "version", "code", "expansion_text", "category", "contexts" };
    }

    @Override
    protected void load(List<CsvRow> rows, RowTransactionRunner transaction, CsvLoadSummary summary, String fileName) {
        for (CsvRow row : rows) {
            TextMacroAdminForm phrase = new TextMacroAdminForm();
            phrase.code = row.get("code");
            phrase.expansionText = row.get("expansion_text");
            phrase.category = row.get("category");
            phrase.contexts = Arrays.stream(row.get("contexts").split("\\|")).map(String::trim)
                    .filter(context -> !context.isEmpty()).collect(Collectors.toCollection(LinkedHashSet::new));
            phrase.active = row.flag("active", true);
            try {
                summary.record(transaction
                        .run(() -> phrases.adoptPackaged(row.get("package"), row.get("version"), phrase, SYS_USER_ID)),
                        getClass().getSimpleName(), row.lineNumber());
            } catch (RuntimeException e) {
                summary.skipped(getClass().getSimpleName(), row.lineNumber(), rowError(row.lineNumber(), e));
            }
        }
    }
}
