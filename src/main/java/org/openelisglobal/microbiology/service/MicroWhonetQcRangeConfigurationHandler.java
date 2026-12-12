package org.openelisglobal.microbiology.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.configuration.service.AbstractCatalogCsvHandler;
import org.openelisglobal.configuration.service.CsvLoadSummary;
import org.openelisglobal.configuration.service.CsvRow;
import org.openelisglobal.configuration.service.LoadedRow;
import org.openelisglobal.configuration.service.RowTransactionRunner;
import org.openelisglobal.microbiology.dao.MicroAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroBreakpointStandardDAO;
import org.openelisglobal.microbiology.dao.MicroWhonetBreakpointDAO;
import org.openelisglobal.microbiology.valueholder.MicroAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroAstMethod;
import org.openelisglobal.microbiology.valueholder.MicroBreakpointStandard;
import org.springframework.stereotype.Component;

/** Never rewrites a held range, so a lab's own range for a key stands. */
@Component
public class MicroWhonetQcRangeConfigurationHandler extends AbstractCatalogCsvHandler {
    private static final Pattern TEST_STRENGTH = Pattern.compile("_[A-Z]D(\\d+)$");
    private static final Pattern LEADING_NUMBER = Pattern.compile("^\\d+(\\.\\d+)?");
    // Retired codes QC_Ranges.txt still uses, to their Antibiotics.txt codes.
    private static final Map<String, String> RETIRED_CODES = Map.of("AVA", "AZA", "ERT", "ETP", "FIX", "CFM", "MXF",
            "MFX", "PRO", "CPR", "TEB", "TBP", "TED", "TZD", "TEL", "TLT", "TVC", "TLV");

    private final MicroQcRangeService qcRanges;
    private final MicroBreakpointStandardDAO standards;
    private final MicroAntibioticDAO antibiotics;
    private final MicroWhonetBreakpointDAO whonetBreakpoints;

    public MicroWhonetQcRangeConfigurationHandler(MicroQcRangeService qcRanges, MicroBreakpointStandardDAO standards,
            MicroAntibioticDAO antibiotics, MicroWhonetBreakpointDAO whonetBreakpoints) {
        this.qcRanges = qcRanges;
        this.standards = standards;
        this.antibiotics = antibiotics;
        this.whonetBreakpoints = whonetBreakpoints;
    }

    @Override
    public String getDomainName() {
        return "microbiology-whonet-qc-ranges";
    }

    @Override
    public String getFileExtension() {
        return "txt";
    }

    @Override
    protected boolean tabSeparated() {
        return true;
    }

    @Override
    public int getLoadOrder() {
        return 308;
    }

    // Ships with the reference package, so Import Catalog doesn't offer it.
    @Override
    public boolean supportsDryRun() {
        return false;
    }

    @Override
    protected String[] requiredColumns() {
        return new String[] { "GUIDELINE", "YEAR", "STRAIN", "WHONET_ABX_CODE", "ABX_TEST", "METHOD" };
    }

    private record Range(String strain, String antibioticId, MicroAstMethod method, String diskContent,
            List<MicroBreakpointStandard> editions, BigDecimal low, BigDecimal high) {
    }

    @Override
    protected void load(List<CsvRow> rows, RowTransactionRunner transaction, CsvLoadSummary summary, String fileName) {
        Set<String> unknownAntibiotics = new TreeSet<>();
        List<String> unplaced = new ArrayList<>();
        Set<String> otherAntibiotic = new TreeSet<>();
        var outcomes = transaction.run(() -> loadRows(rows, unknownAntibiotics, unplaced, otherAntibiotic));
        if (!unknownAntibiotics.isEmpty()) {
            LogEvent.logWarn(getClass().getSimpleName(), "load",
                    fileName + ": QC ranges left out, no such antibiotic: " + unknownAntibiotics);
        }
        if (!otherAntibiotic.isEmpty()) {
            LogEvent.logWarn(getClass().getSimpleName(), "load",
                    fileName + ": QC ranges left out, the test belongs to another antibiotic: " + otherAntibiotic);
        }
        if (!unplaced.isEmpty()) {
            LogEvent.logWarn(getClass().getSimpleName(), "load",
                    fileName + ": " + unplaced.size()
                            + " QC ranges left out, no strain, single disk content, range or medium, for tests "
                            + new TreeSet<>(unplaced));
        }
        for (int i = 0; i < rows.size(); i++) {
            summary.record(outcomes.get(i), getClass().getSimpleName(), rows.get(i).lineNumber());
        }
    }

    private List<LoadedRow<String>> loadRows(List<CsvRow> rows, Set<String> unknownAntibiotics, List<String> unplaced,
            Set<String> otherAntibiotic) {
        Map<String, Set<String>> potencies = new HashMap<>();
        for (Object[] potency : whonetBreakpoints.humanDiskPotencies()) {
            potencies.computeIfAbsent(potency[0] + "\t" + potency[1] + "\t" + potency[2], key -> new HashSet<>())
                    .add((String) potency[3]);
        }
        Map<String, List<MicroBreakpointStandard>> editionsByYear = new HashMap<>();
        Map<String, Optional<MicroAntibiotic>> byCode = new HashMap<>();
        List<Range> ranges = new ArrayList<>();
        List<String> reasons = new ArrayList<>();
        Map<String, Set<String>> boundsByKey = new HashMap<>();
        for (CsvRow row : rows) {
            String guideline = row.get("GUIDELINE");
            String year = row.get("YEAR");
            String test = row.get("ABX_TEST");
            List<MicroBreakpointStandard> editions = editionsByYear.computeIfAbsent(guideline + " " + year,
                    key -> standards.findWhonetEditions(guideline, year));
            String code = row.get("WHONET_ABX_CODE");
            Optional<MicroAntibiotic> antibiotic = byCode.computeIfAbsent(code, this::findAntibiotic);
            String testAntibiotic = current(test.split("_", 2)[0]);
            MicroAstMethod method = switch (row.get("METHOD").toUpperCase(Locale.ROOT)) {
            case "MIC" -> MicroAstMethod.MIC;
            case "DISK" -> MicroAstMethod.ZONE;
            default -> null;
            };
            String potency = strength(test, potencies.getOrDefault(guideline + "\t" + year + "\t" + test, Set.of()));
            BigDecimal low = number(row.get("MINIMUM"));
            BigDecimal high = number(row.get("MAXIMUM"));
            String reason = null;
            if (editions.isEmpty()) {
                reason = "No breakpoint edition for " + guideline + " " + year;
            } else if (antibiotic.isEmpty()) {
                unknownAntibiotics.add(code);
                reason = "No antibiotic " + code;
            } else if (!testAntibiotic.equalsIgnoreCase(current(code))
                    && byCode.computeIfAbsent(testAntibiotic, this::findAntibiotic).isPresent()) {
                otherAntibiotic.add(code + " on " + test);
                reason = test + " tests " + testAntibiotic + ", not " + code;
            } else if (row.isBlank("STRAIN")) {
                unplaced.add(test);
                reason = "No strain for " + test + " " + guideline + " " + year;
            } else if (method == null || method == MicroAstMethod.ZONE && potency == null || low == null || high == null
                    || low.compareTo(high) > 0) {
                unplaced.add(test);
                reason = "Cannot place " + label(row);
            }
            reasons.add(reason);
            if (reason != null) {
                ranges.add(null);
                continue;
            }
            String diskContent = method == MicroAstMethod.ZONE
                    ? MicroWhonetBreakpointEditionService.diskContent(potency)
                    : null;
            Range range = new Range(row.get("STRAIN"), antibiotic.get().getId(), method, diskContent, editions, low,
                    high);
            ranges.add(range);
            boundsByKey.computeIfAbsent(key(range, guideline, year), key -> new HashSet<>()).add(low + "-" + high);
        }
        List<LoadedRow<String>> outcomes = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            Range range = ranges.get(i);
            if (range == null) {
                outcomes.add(LoadedRow.unchanged(reasons.get(i)));
                continue;
            }
            CsvRow row = rows.get(i);
            if (boundsByKey.get(key(range, row.get("GUIDELINE"), row.get("YEAR"))).size() > 1) {
                unplaced.add(row.get("ABX_TEST"));
                outcomes.add(LoadedRow.unchanged("Cannot place " + label(row)));
                continue;
            }
            boolean created = false;
            for (MicroBreakpointStandard edition : range.editions()) {
                if (qcRanges.find(range.strain(), range.antibioticId(), range.method(), range.diskContent(),
                        edition.getId()).isEmpty()) {
                    created |= qcRanges.upsert(range.strain(), range.antibioticId(), range.method(),
                            range.diskContent(), edition.getId(), range.low(), range.high());
                }
            }
            outcomes.add(created ? LoadedRow.created(range.strain()) : LoadedRow.unchanged("QC range already held"));
        }
        return outcomes;
    }

    private Optional<MicroAntibiotic> findAntibiotic(String code) {
        return antibiotics.findByWhonetCodeIgnoreCase(code)
                .or(() -> antibiotics.findByWhonetCodeIgnoreCase(current(code)));
    }

    private static String current(String code) {
        return RETIRED_CODES.getOrDefault(code.toUpperCase(Locale.ROOT), code);
    }

    private static String strength(String test, Set<String> potencies) {
        if (potencies.size() <= 1) {
            return potencies.stream().findFirst().orElse(null);
        }
        Matcher named = TEST_STRENGTH.matcher(test);
        if (!named.find()) {
            return null;
        }
        List<String> matching = potencies.stream().filter(potency -> {
            Matcher leading = LEADING_NUMBER.matcher(potency);
            return leading.find() && leading.group().equals(named.group(1));
        }).toList();
        return matching.size() == 1 ? matching.get(0) : null;
    }

    private static String key(Range range, String guideline, String year) {
        return String.join("\t", guideline, year, range.strain().toLowerCase(Locale.ROOT), range.antibioticId(),
                range.method().name(), String.valueOf(range.diskContent()));
    }

    private static String label(CsvRow row) {
        return row.get("STRAIN") + " " + row.get("ABX_TEST") + " " + row.get("GUIDELINE") + " " + row.get("YEAR");
    }

    private static BigDecimal number(String value) {
        try {
            return value.isEmpty() ? null : new BigDecimal(value);
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }
}
