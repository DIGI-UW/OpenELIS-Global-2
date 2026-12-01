package org.openelisglobal.microbiology.service;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;
import org.openelisglobal.common.util.UserContextHolder;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.inventory.service.InventoryItemService;
import org.openelisglobal.inventory.valueholder.InventoryItem;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.testreagentlink.service.TestReagentLinkService;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.openelisglobal.typeofsample.service.TypeOfSampleTestService;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Lots stay manual: they are received stock, not configuration. */
@Component
public class MicroCultureMediaConfigurationHandler implements DomainConfigurationHandler {
    private static final List<String> REQUIRED_COLUMNS = List.of("mediumName", "units", "trackLots", "testCode",
            "usageType");
    private static final Set<String> USAGE_TYPES = Set.of("PRIMARY", "SECONDARY");

    private final InventoryItemService items;
    private final TestReagentLinkService links;
    private final TestService tests;
    private final TypeOfSampleTestService sampleTypeTests;
    private final TypeOfSampleService sampleTypes;
    private final DictionaryService dictionary;
    private final UserContextHolder userContext;

    public MicroCultureMediaConfigurationHandler(InventoryItemService items, TestReagentLinkService links,
            TestService tests, TypeOfSampleTestService sampleTypeTests, TypeOfSampleService sampleTypes,
            DictionaryService dictionary, UserContextHolder userContext) {
        this.items = items;
        this.links = links;
        this.tests = tests;
        this.sampleTypeTests = sampleTypeTests;
        this.sampleTypes = sampleTypes;
        this.dictionary = dictionary;
        this.userContext = userContext;
    }

    public String getDomainName() {
        return "microbiology-media";
    }

    public String getFileExtension() {
        return "csv";
    }

    public int getLoadOrder() {
        return 370;
    }

    @Transactional
    public void processConfiguration(InputStream input, String fileName) throws Exception {
        try (var rows = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setTrim(true).build()
                .parse(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            if (!rows.getHeaderMap().keySet().containsAll(REQUIRED_COLUMNS))
                throw new IllegalArgumentException(
                        fileName + " needs the columns " + String.join(", ", REQUIRED_COLUMNS));
            for (CSVRecord row : rows) {
                try {
                    load(row);
                } catch (RuntimeException e) {
                    throw new IllegalArgumentException("Line " + (row.getRecordNumber() + 1) + ": " + e.getMessage(),
                            e);
                }
            }
        }
    }

    private void load(CSVRecord row) {
        String name = required(row, "mediumName");
        String units = required(row, "units");
        String trackLots = required(row, "trackLots");
        if (!"Y".equals(trackLots) && !"N".equals(trackLots))
            throw new IllegalArgumentException("trackLots must be Y or N, was '" + trackLots + "'");
        String category = optional(row, "category");
        String code = required(row, "testCode");
        Test test = tests.getTestByLocalCode(code);
        if (test == null)
            throw new IllegalArgumentException("unknown test " + code);
        String usageType = required(row, "usageType");
        if (!USAGE_TYPES.contains(usageType))
            throw new IllegalArgumentException("usageType must be PRIMARY or SECONDARY, was '" + usageType + "'");
        String sampleTypeId = sampleTypeId(test, code, optional(row, "sampleTypeAbbrev"));
        String atmosphereId = atmosphereId(optional(row, "cultureAtmosphere"));
        BigDecimal duration = number(row, "cultureDuration");
        String durationUnit = optional(row, "cultureDurationUnit");
        BigDecimal checkInterval = number(row, "cultureCheckIntervalHours");
        BigDecimal loopVolume = number(row, "cultureLoopVolume");
        BigDecimal temperature = number(row, "cultureTemperature");
        InventoryItem existing = items.getByExactName(name);
        if (existing != null && !existing.isActive())
            throw new IllegalArgumentException("medium " + name + " is inactive");

        String user = userContext.getDaemonSysUserId();
        InventoryItem medium = TestReagents.getOrCreateItem(items, name,
                item -> setMedium(item, category, units, trackLots, user));
        if (setMedium(medium, category, units, trackLots, user))
            items.update(medium);
        // A blank cell keeps the stored default.
        TestReagents.upsertLink(links, test.getId(), medium.getId(), link -> {
            link.setUsageType(usageType);
            link.setSysUserId(user);
            if (sampleTypeId != null)
                link.setSampleTypeId(sampleTypeId);
            if (duration != null)
                link.setCultureDuration(duration);
            if (durationUnit != null)
                link.setCultureDurationUnit(durationUnit);
            if (checkInterval != null)
                link.setCultureCheckIntervalHours(checkInterval);
            if (loopVolume != null)
                link.setCultureLoopVolume(loopVolume);
            if (atmosphereId != null)
                link.setCultureAtmosphereId(atmosphereId);
            if (temperature != null)
                link.setCultureTemperature(temperature);
        });
    }

    private static boolean setMedium(InventoryItem item, String category, String units, String trackLots, String user) {
        boolean changed = !item.isMicrobiologyMedium() || !units.equals(item.getUnits())
                || !trackLots.equals(item.getTrackLots()) || category != null && !category.equals(item.getCategory());
        item.setMicrobiologyMedium(true);
        item.setUnits(units);
        item.setTrackLots(trackLots);
        if (category != null)
            item.setCategory(category);
        item.setSysUserId(user);
        return changed;
    }

    private String sampleTypeId(Test test, String code, String abbreviation) {
        if (abbreviation == null)
            return null;
        return sampleTypeTests.getTypeOfSampleTestsForTest(test.getId()).stream()
                .map(offered -> sampleTypes.getTypeOfSampleById(offered.getTypeOfSampleId()))
                .filter(type -> type != null && abbreviation.equalsIgnoreCase(type.getLocalAbbreviation()))
                .map(TypeOfSample::getId).findFirst().orElseThrow(
                        () -> new IllegalArgumentException("test " + code + " has no sample type " + abbreviation));
    }

    private String atmosphereId(String name) {
        if (name == null)
            return null;
        var entry = dictionary.getDictionaryEntryByNameAndCategoryName(name, "Culture atmosphere");
        if (entry == null || !"Y".equals(entry.getIsActive()))
            throw new IllegalArgumentException("unknown or inactive culture atmosphere " + name);
        return entry.getId();
    }

    private static BigDecimal number(CSVRecord row, String column) {
        String value = optional(row, column);
        if (value == null)
            return null;
        try {
            return new BigDecimal(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(column + " must be a number, was '" + value + "'");
        }
    }

    private static String required(CSVRecord row, String column) {
        String value = optional(row, column);
        if (value == null)
            throw new IllegalArgumentException(column + " is required");
        return value;
    }

    private static String optional(CSVRecord row, String column) {
        String value = row.isSet(column) ? row.get(column) : "";
        return value.isEmpty() ? null : value;
    }
}
