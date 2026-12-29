package org.openelisglobal.microbiology.service;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.commons.csv.CSVFormat;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.openelisglobal.microbiology.dao.MicroCulturePurposeEntryDAO;
import org.openelisglobal.microbiology.valueholder.MicroCulturePurposeEntry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class MicroCulturePurposeConfigurationHandler implements DomainConfigurationHandler {
    private static final List<String> USES = List.of("INCLUDE", "INCLUDE_TAGGED", "SCREENING", "SURVEY", "EXCLUDE");

    private final MicroCulturePurposeEntryDAO purposes;

    public MicroCulturePurposeConfigurationHandler(MicroCulturePurposeEntryDAO purposes) {
        this.purposes = purposes;
    }

    public String getDomainName() {
        return "microbiology-culture-purposes";
    }

    public String getFileExtension() {
        return "csv";
    }

    public int getLoadOrder() {
        return 300;
    }

    @Transactional
    public void processConfiguration(InputStream input, String fileName) throws Exception {
        try (var rows = CSVFormat.DEFAULT.withFirstRecordAsHeader().withTrim()
                .parse(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            for (var row : rows) {
                String code = row.get("code"), name = row.get("displayName"), use = row.get("surveillanceUse"),
                        environmental = row.get("environmental"), active = row.get("isActive");
                if (!code.matches("[A-Z0-9_]{1,32}") || name.isBlank() || name.length() > 100 || !USES.contains(use)
                        || !List.of("true", "false").contains(environmental) || !List.of("Y", "N").contains(active))
                    throw new IllegalArgumentException("Invalid culture purpose configuration: " + code);
                var existing = purposes.getByCode(code).orElse(null);
                var purpose = existing == null ? new MicroCulturePurposeEntry() : existing;
                String displayKey = row.isSet("displayKey") ? row.get("displayKey")
                        : existing != null && name.equals(existing.getDisplayName()) ? existing.getDisplayKey() : "";
                purpose.setCode(code);
                purpose.setDisplayName(name);
                purpose.setDisplayKey(displayKey.isBlank() ? null : displayKey);
                purpose.setEnvironmental(Boolean.parseBoolean(environmental));
                purpose.setSurveillanceUse(use);
                purpose.setSortOrder(Integer.parseInt(row.get("sortOrder")));
                purpose.setIsActive(active);
                purpose.setSysUserId("1");
                if (existing == null)
                    purposes.insert(purpose);
                else
                    purposes.update(purpose);
            }
        }
    }
}
