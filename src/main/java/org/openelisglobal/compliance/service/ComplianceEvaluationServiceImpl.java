package org.openelisglobal.compliance.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.compliance.service.ComplianceEvaluationResult.ParameterResult;
import org.openelisglobal.compliance.valueholder.ComplianceStandard;
import org.openelisglobal.compliance.valueholder.ComplianceStatus;
import org.openelisglobal.compliance.valueholder.ComplianceThreshold;
import org.openelisglobal.compliance.valueholder.ThresholdType;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.microbiology.dao.MicroCaseAnalysisDAO;
import org.openelisglobal.panel.valueholder.Panel;
import org.openelisglobal.panelitem.service.PanelItemService;
import org.openelisglobal.panelitem.valueholder.PanelItem;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.sample.dao.SampleComplianceStandardDAO;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sample.valueholder.SampleComplianceStandard;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.typeoftestresult.service.TypeOfTestResultServiceImpl.ResultType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Judges an environmental order's validated (Finalized) results against every
 * compliance standard linked to it (FR-02), and each result against every
 * active threshold its test has under that standard (S-05, BR-005).
 *
 * <p>
 * A numeric result is Compliant when it meets every limit (Normal Range, Low
 * Limit, High Limit, Exact). A result that misses a limit is Non-compliant,
 * unless a Borderline (Advisory) zone configured for the test covers it, which
 * makes it Borderline. There is no implicit margin around a limit. A
 * select-list result takes the status its option is mapped to, and a
 * multi-select result the worst status of its options; a qualitative threshold
 * or an unmapped option is left Borderline for the analyst to review. The
 * Compliance Dashboard counts numeric results by the same rule; it does not
 * count select-list results.
 */
@Service
@Transactional(readOnly = true)
public class ComplianceEvaluationServiceImpl implements ComplianceEvaluationService {

    private static final Set<ThresholdType> LIMITS = EnumSet.of(ThresholdType.RANGE, ThresholdType.MINIMUM,
            ThresholdType.MAXIMUM, ThresholdType.EXACT);

    @Autowired
    private SampleComplianceStandardDAO sampleComplianceStandardDAO;

    @Autowired
    private ComplianceThresholdService complianceThresholdService;

    @Autowired
    private SampleItemService sampleItemService;

    @Autowired
    private AnalysisService analysisService;

    @Autowired
    private ResultService resultService;

    @Autowired
    private DictionaryService dictionaryService;

    @Autowired
    private IStatusService statusService;

    @Autowired
    private MicroCaseAnalysisDAO microCaseAnalysisDAO;

    @Autowired
    private PanelItemService panelItemService;

    /**
     * A test owned by a microbiology case is released with the case's final report,
     * which the certificate requires separately, so only the other tests must be
     * validated.
     */
    @Override
    public boolean awaitsValidation(Sample sample) {
        return orderedTests(sample)
                .anyMatch(analysis -> !statusService.matches(analysis.getStatusId(), AnalysisStatus.Finalized)
                        && microCaseAnalysisDAO.getActiveByAnalysisId(analysis.getId()) == null);
    }

    @Override
    public int orderedTestCount(Sample sample) {
        return (int) orderedTests(sample).count();
    }

    @Override
    public List<EnvironmentalReportRow> reportRows(Sample sample) {
        List<SampleComplianceStandard> links = sampleComplianceStandardDAO.getAllForSample(sample.getId());
        boolean nameStandards = links.size() > 1;
        List<EnvironmentalReportRow> rows = new ArrayList<>();
        List<SampleItem> items = new ArrayList<>(clientSampleItems(sample));
        items.sort(java.util.Comparator.comparing(item -> sortKey(item.getSortOrder())));
        for (SampleItem item : items) {
            String sampleType = item.getTypeOfSample() == null ? null : item.getTypeOfSample().getLocalizedName();
            for (Analysis analysis : liveTests(item)) {
                if (analysis.getTest() == null
                        || !statusService.matches(analysis.getStatusId(), AnalysisStatus.Finalized)) {
                    continue;
                }
                List<Result> results = resultService.getResultsByAnalysis(analysis);
                if (results.isEmpty()) {
                    continue;
                }
                String parameter = analysis.getTest().getName();
                String result = displayValue(results);
                String unit = analysis.getTest().getUnitOfMeasure() == null ? null
                        : analysis.getTest().getUnitOfMeasure().getUnitOfMeasureName();
                String method = analysis.getMethod() != null ? analysis.getMethod().getMethodName()
                        : analysis.getTest().getMethod() == null ? null
                                : analysis.getTest().getMethod().getMethodName();
                boolean judged = false;
                for (SampleComplianceStandard link : links) {
                    ComplianceStandard standard = link.getComplianceStandard();
                    List<ComplianceThreshold> thresholds = complianceThresholdService
                            .getThresholdsByTestAndStandard(analysis.getTest().getId(), standard.getId()).stream()
                            .filter(threshold -> !Boolean.FALSE.equals(threshold.getIsActive())).toList();
                    if (thresholds.isEmpty()) {
                        continue;
                    }
                    ParameterResult judgement = buildParameterResult(thresholds, results,
                            nameStandards ? standardLabel(standard) : null);
                    rows.add(new EnvironmentalReportRow(item.getSortOrder(), sampleType, parameter, result,
                            unit != null ? unit : judgement.getUnits(), method, judgement.getThresholdDisplay(),
                            judgement.getStatus()));
                    judged = true;
                }
                if (!judged) {
                    rows.add(new EnvironmentalReportRow(item.getSortOrder(), sampleType, parameter, result, unit,
                            method, null, null));
                }
            }
        }
        return rows;
    }

    @Override
    public List<EnvironmentalReportSample> requestedSamples(Sample sample) {
        List<SampleItem> items = new ArrayList<>(clientSampleItems(sample));
        items.sort(java.util.Comparator.comparing(item -> sortKey(item.getSortOrder())));
        List<EnvironmentalReportSample> samples = new ArrayList<>();
        for (SampleItem item : items) {
            List<String> tests = liveTests(item).stream().map(analysis -> analysis.getTest().getName()).distinct()
                    .toList();
            if (tests.isEmpty()) {
                continue;
            }
            samples.add(new EnvironmentalReportSample(item.getSortOrder(),
                    item.getTypeOfSample() == null ? null : item.getTypeOfSample().getLocalizedName(), tests));
        }
        return samples;
    }

    @Override
    public java.sql.Timestamp receivedAt(Sample sample) {
        return sampleItemService.getSampleItemsBySampleId(sample.getId()).stream().map(SampleItem::getReceivedDate)
                .filter(java.util.Objects::nonNull).min(java.util.Comparator.naturalOrder())
                .orElse(sample.getReceivedTimestamp());
    }

    @Override
    public String dictionaryLabel(String categoryName, String storedEntry) {
        if (storedEntry == null || storedEntry.isBlank()) {
            return storedEntry;
        }
        return dictionaryService.getDictionaryEntrysByCategoryAbbreviation("categoryName", categoryName, true).stream()
                .filter(entry -> storedEntry.equals(entry.getDictEntry())).findFirst().map(Dictionary::getDisplayValue)
                .orElse(storedEntry);
    }

    private static int sortKey(String sortOrder) {
        try {
            return Integer.parseInt(sortOrder.trim());
        } catch (RuntimeException e) {
            return Integer.MAX_VALUE;
        }
    }

    /** A select-list result reads as its option; a multi-select as its options. */
    private String displayValue(List<Result> results) {
        Result first = results.get(0);
        if (!ResultType.isDictionaryVariant(first.getResultType())) {
            return first.getValue();
        }
        return chosen(results).stream().map(Result::getValue).filter(value -> value != null && !value.isBlank())
                .map(value -> dictionaryText(value.trim())).collect(Collectors.joining(", "));
    }

    /**
     * The order's own samples. A QC sample (duplicate, blank or control) checks the
     * laboratory's run, not the client's water, so it is not judged against the
     * client's standard, not printed among the client's samples, and its tests do
     * not hold the report back: QC is released with the samples it covers.
     */
    private List<SampleItem> clientSampleItems(Sample sample) {
        return sampleItemService.getSampleItemsBySampleId(sample.getId()).stream()
                .filter(item -> sampleItemService.getQcProfile(item.getId()).isEmpty()).toList();
    }

    private Stream<Analysis> orderedTests(Sample sample) {
        return clientSampleItems(sample).stream().flatMap(item -> liveTests(item).stream());
    }

    /**
     * The analyses of each test at its latest revision among those not cancelled. A
     * test removed from the order and added back has a new analysis at a lower
     * revision than its cancelled copy, so the latest revision is taken among the
     * live ones only; several live analyses of a test at that revision all count.
     *
     * <p>
     * They are listed in the lab's order (OGC-1794): by lab unit, then panel, then
     * the test's place in its panel, then the test's own order, then the analysis
     * id. The patient report orders lab units and panels the same way but sorts a
     * panel's tests by their own order only. The database returns them in no set
     * order, which can change when a result is saved again.
     */
    private List<Analysis> liveTests(SampleItem sampleItem) {
        List<Analysis> live = analysisService.getAnalysesBySampleItem(sampleItem).stream()
                .filter(analysis -> analysis.getTest() != null)
                .filter(analysis -> !statusService.matches(analysis.getStatusId(), AnalysisStatus.Canceled)).toList();
        Map<String, Integer> latest = new HashMap<>();
        live.forEach(analysis -> latest.merge(analysis.getTest().getId(), revision(analysis), Math::max));
        Map<String, Map<String, Integer>> panelPlaces = new HashMap<>();
        Comparator<Analysis> reportOrder = Comparator.comparingInt(ComplianceEvaluationServiceImpl::labUnitOrder)
                .thenComparingInt(
                        analysis -> panel(analysis) == null ? Integer.MAX_VALUE : panel(analysis).getSortOrderInt())
                .thenComparingLong(
                        analysis -> panel(analysis) == null ? Long.MAX_VALUE : idKey(panel(analysis).getId()))
                .thenComparingInt(analysis -> placeInPanel(analysis, panelPlaces))
                .thenComparingInt(analysis -> sortKey(analysis.getTest().getSortOrder()))
                .thenComparingLong(analysis -> idKey(analysis.getId()));
        return live.stream().filter(analysis -> revision(analysis) == latest.get(analysis.getTest().getId()))
                .sorted(reportOrder).toList();
    }

    private static int labUnitOrder(Analysis analysis) {
        TestSection labUnit = analysis.getTestSection() != null ? analysis.getTestSection()
                : analysis.getTest().getTestSection();
        return labUnit == null ? Integer.MAX_VALUE : labUnit.getSortOrderInt();
    }

    private static Panel panel(Analysis analysis) {
        Panel panel = analysis.getPanel();
        return panel == null || panel.getId() == null ? null : panel;
    }

    private int placeInPanel(Analysis analysis, Map<String, Map<String, Integer>> panelPlaces) {
        Panel panel = panel(analysis);
        if (panel == null) {
            return Integer.MAX_VALUE;
        }
        Map<String, Integer> places = panelPlaces.computeIfAbsent(panel.getId(), panelId -> {
            Map<String, Integer> byTest = new HashMap<>();
            for (PanelItem item : panelItemService.getPanelItemsForPanel(panelId)) {
                if (item.getTest() != null) {
                    byTest.merge(item.getTest().getId(), sortKey(item.getSortOrder()), Math::min);
                }
            }
            return byTest;
        });
        return places.getOrDefault(analysis.getTest().getId(), Integer.MAX_VALUE);
    }

    private static long idKey(String id) {
        try {
            return Long.parseLong(id.trim());
        } catch (RuntimeException e) {
            return Long.MAX_VALUE;
        }
    }

    private static int revision(Analysis analysis) {
        String revision = analysis.getRevision();
        return revision == null || revision.isBlank() ? 0 : Integer.parseInt(revision.trim());
    }

    @Override
    public ComplianceEvaluationResult evaluate(Sample sample) {
        List<SampleComplianceStandard> links = sampleComplianceStandardDAO.getAllForSample(sample.getId());
        if (links.isEmpty()) {
            return null;
        }

        List<SampleItem> sampleItems = clientSampleItems(sample);
        if (sampleItems.isEmpty()) {
            return null;
        }

        boolean nameStandards = links.size() > 1;
        List<ParameterResult> paramResults = new ArrayList<>();
        for (SampleItem sampleItem : sampleItems) {
            List<Analysis> analyses = liveTests(sampleItem);
            for (Analysis analysis : analyses) {
                if (analysis.getTest() == null
                        || !statusService.matches(analysis.getStatusId(), AnalysisStatus.Finalized)) {
                    continue;
                }
                List<Result> results = null;
                for (SampleComplianceStandard link : links) {
                    ComplianceStandard standard = link.getComplianceStandard();
                    List<ComplianceThreshold> thresholds = complianceThresholdService
                            .getThresholdsByTestAndStandard(analysis.getTest().getId(), standard.getId()).stream()
                            .filter(threshold -> !Boolean.FALSE.equals(threshold.getIsActive())).toList();
                    if (thresholds.isEmpty()) {
                        continue;
                    }
                    if (results == null) {
                        results = resultService.getResultsByAnalysis(analysis);
                    }
                    if (results.isEmpty()) {
                        break;
                    }
                    ParameterResult judged = buildParameterResult(thresholds, results,
                            nameStandards ? standardLabel(standard) : null);
                    judged.setAnalysisId(analysis.getId());
                    paramResults.add(judged);
                }
            }
        }

        if (paramResults.isEmpty()) {
            return null;
        }

        ComplianceEvaluationResult evalResult = new ComplianceEvaluationResult();
        evalResult.setParameterResults(paramResults);
        evalResult.setOverallStatus(worst(paramResults.stream().map(ParameterResult::getStatus)));
        return evalResult;
    }

    private static List<Result> chosen(List<Result> results) {
        Result first = results.get(0);
        if (!ResultType.isMultiSelectVariant(first.getResultType())) {
            return List.of(first);
        }
        List<Result> selected = results.stream()
                .filter(result -> ResultType.isMultiSelectVariant(result.getResultType()))
                .filter(result -> result.getValue() != null && !result.getValue().isBlank()).toList();
        return selected.isEmpty() ? List.of(first) : selected;
    }

    private ParameterResult buildParameterResult(List<ComplianceThreshold> thresholds, List<Result> results,
            String standardLabel) {
        ComplianceThreshold first = thresholds.get(0);
        String display = thresholds.stream().map(ComplianceThreshold::getThresholdRangeDisplay).map(String::trim)
                .filter(text -> !text.isEmpty()).collect(Collectors.joining("; "));
        ParameterResult pr = new ParameterResult();
        pr.setParameterCode(first.getParameterCode());
        pr.setDisplayName(first.getDisplayName());
        pr.setResultValue(displayValue(results));
        pr.setThresholdDisplay(standardLabel == null ? display : standardLabel + ": " + display);
        pr.setUnits(first.getUnits());
        pr.setStatus(worst(chosen(results).stream().map(result -> evaluateStatus(thresholds, result.getValue()))));
        return pr;
    }

    static ComplianceStatus evaluateStatus(List<ComplianceThreshold> thresholds, String rawValue,
            Function<String, String> optionText) {
        Optional<ComplianceThreshold> selectMap = ofType(thresholds, ThresholdType.SELECT_MAP).findFirst();
        if (selectMap.isPresent()) {
            return mappedStatus(selectMap.get(), rawValue, optionText);
        }
        List<ComplianceThreshold> limits = thresholds.stream()
                .filter(threshold -> LIMITS.contains(threshold.getThresholdType())).toList();
        List<ComplianceThreshold> advisory = ofType(thresholds, ThresholdType.BORDERLINE).toList();
        if (!limits.isEmpty()) {
            if (limits.stream().allMatch(limit -> meets(limit, rawValue))) {
                return ComplianceStatus.COMPLIANT;
            }
            return withinAdvisoryZone(advisory, rawValue) ? ComplianceStatus.BORDERLINE
                    : ComplianceStatus.NON_COMPLIANT;
        }
        if (ofType(thresholds, ThresholdType.DESCRIPTIVE).findAny().isPresent()) {
            return ComplianceStatus.BORDERLINE;
        }
        if (!advisory.isEmpty()) {
            return withinAdvisoryZone(advisory, rawValue) ? ComplianceStatus.BORDERLINE
                    : ComplianceStatus.NON_COMPLIANT;
        }
        return ComplianceStatus.BORDERLINE;
    }

    private ComplianceStatus evaluateStatus(List<ComplianceThreshold> thresholds, String rawValue) {
        return evaluateStatus(thresholds, rawValue, this::dictionaryText);
    }

    private static Stream<ComplianceThreshold> ofType(List<ComplianceThreshold> thresholds, ThresholdType type) {
        return thresholds.stream().filter(threshold -> threshold.getThresholdType() == type);
    }

    private static boolean meets(ComplianceThreshold limit, String rawValue) {
        if (limit.getThresholdType() == ThresholdType.EXACT && limit.getTargetValue() == null) {
            String target = limit.getValueDescriptive();
            return rawValue != null && target != null && rawValue.trim().equalsIgnoreCase(target.trim());
        }
        BigDecimal value = parseBigDecimal(rawValue);
        return value != null && limit.getThresholdType().evaluate(value, limit.getMinValue(), limit.getMaxValue(),
                limit.getTargetValue());
    }

    private static boolean withinAdvisoryZone(List<ComplianceThreshold> advisory, String rawValue) {
        BigDecimal value = parseBigDecimal(rawValue);
        return value != null && advisory.stream().anyMatch(zone -> ThresholdType.BORDERLINE.evaluate(value,
                zone.getMinValue(), zone.getMaxValue(), zone.getTargetValue()));
    }

    private static ComplianceStatus mappedStatus(ComplianceThreshold selectMap, String rawValue,
            Function<String, String> optionText) {
        if (rawValue == null || rawValue.isBlank()) {
            return ComplianceStatus.BORDERLINE;
        }
        String option = optionText.apply(rawValue.trim());
        return selectMap.getValueMappings().stream()
                .filter(mapping -> mapping.getOptionValue() != null
                        && (mapping.getOptionValue().trim().equalsIgnoreCase(option)
                                || mapping.getOptionValue().trim().equalsIgnoreCase(rawValue.trim())))
                .map(mapping -> mapping.getComplianceStatus()).findFirst().orElse(ComplianceStatus.BORDERLINE);
    }

    /**
     * A select-list result stores the dictionary id; the mapping stores its text.
     */
    private String dictionaryText(String rawValue) {
        if (!rawValue.matches("\\d+")) {
            return rawValue;
        }
        Dictionary dictionary = dictionaryService.getDictionaryById(rawValue);
        return dictionary == null || dictionary.getDictEntry() == null ? rawValue : dictionary.getDictEntry().trim();
    }

    private static String standardLabel(ComplianceStandard standard) {
        return standard.getRegulationNumber() != null && !standard.getRegulationNumber().isBlank()
                ? standard.getRegulationNumber()
                : standard.getName();
    }

    private static ComplianceStatus worst(Stream<ComplianceStatus> statuses) {
        Set<ComplianceStatus> seen = statuses.collect(Collectors.toSet());
        if (seen.contains(ComplianceStatus.NON_COMPLIANT)) {
            return ComplianceStatus.NON_COMPLIANT;
        }
        if (seen.contains(ComplianceStatus.BORDERLINE)) {
            return ComplianceStatus.BORDERLINE;
        }
        return ComplianceStatus.COMPLIANT;
    }

    private static BigDecimal parseBigDecimal(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
