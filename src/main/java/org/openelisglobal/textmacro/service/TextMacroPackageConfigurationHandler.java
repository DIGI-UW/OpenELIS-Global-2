package org.openelisglobal.textmacro.service;

import java.util.List;
import org.openelisglobal.configuration.service.AbstractCatalogCsvHandler;
import org.openelisglobal.configuration.service.CsvLoadSummary;
import org.openelisglobal.configuration.service.CsvRow;
import org.openelisglobal.configuration.service.RowTransactionRunner;
import org.springframework.stereotype.Component;

@Component
public class TextMacroPackageConfigurationHandler extends AbstractCatalogCsvHandler {

    public String getDomainName() {
        return "text-macro-packages";
    }

    public int getLoadOrder() {
        return 900;
    }

    protected String[] requiredColumns() {
        return new String[] { "package", "version", "code", "expansion_text", "category", "contexts" };
    }

    protected void load(List<CsvRow> rows, RowTransactionRunner transaction, CsvLoadSummary summary, String fileName) {
    }
}
