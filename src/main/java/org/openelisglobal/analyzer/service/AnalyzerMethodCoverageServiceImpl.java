package org.openelisglobal.analyzer.service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.openelisglobal.analyzer.dao.AnalyzerDAO;
import org.openelisglobal.analyzer.dao.AnalyzerMappingTestDAO;
import org.openelisglobal.analyzer.valueholder.Analyzer;
import org.openelisglobal.method.valueholder.Method;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class AnalyzerMethodCoverageServiceImpl implements AnalyzerMethodCoverageService {

    private static final Comparator<MethodAnalyzer> BY_NAME = Comparator
            .comparing((MethodAnalyzer analyzer) -> analyzer.name() == null ? "" : analyzer.name(),
                    String.CASE_INSENSITIVE_ORDER)
            .thenComparing(MethodAnalyzer::id);

    private final AnalyzerMappingTestDAO mappingTestDAO;
    private final AnalyzerDAO analyzerDAO;

    public AnalyzerMethodCoverageServiceImpl(AnalyzerMappingTestDAO mappingTestDAO, AnalyzerDAO analyzerDAO) {
        this.mappingTestDAO = mappingTestDAO;
        this.analyzerDAO = analyzerDAO;
    }

    @Override
    public List<AnalyzerTestCoverage> ofAnalyzer(String analyzerId) {
        return mappingTestDAO.findCoverageByAnalyzerId(analyzerId);
    }

    @Override
    public List<AnalyzerTestCoverage> ofTest(String testId) {
        return mappingTestDAO.findCoverageByTestId(testId);
    }

    @Override
    public Optional<String> findAnalyzerFor(String testId, String pluginId, String exceptAnalyzerId) {
        return ofTest(testId).stream().filter(covering -> !covering.analyzerId().equals(exceptAnalyzerId))
                .filter(covering -> covering.canBeOfModel(pluginId))
                .min(Comparator.comparing((AnalyzerTestCoverage covering) -> !covering.isOfModel(pluginId))
                        .thenComparing(AnalyzerTestCoverage::isRetired)
                        .thenComparing(covering -> Long.valueOf(covering.analyzerId())))
                .map(AnalyzerTestCoverage::analyzerId);
    }

    @Override
    public boolean needsMethod(String testId, String pluginId) {
        return ofTest(testId).stream()
                .anyMatch(covering -> covering.assayOn() && !covering.isRetired() && covering.canBeOfModel(pluginId));
    }

    @Override
    public List<MethodAnalyzer> analyzersFor(String testId, String pluginId) {
        return ofTest(testId).stream().filter(covering -> covering.isOfModel(pluginId))
                .map(covering -> new MethodAnalyzer(covering.analyzerId(), covering.analyzerName(),
                        covering.status().name()))
                .distinct().sorted(BY_NAME).toList();
    }

    @Override
    public Map<String, List<MethodAnalyzer>> analyzersByPluginId() {
        return analyzerDAO.findAllWithMapping().stream()
                .filter(analyzer -> analyzer.getMapping() != null
                        && Method.pluginIdOf(analyzer.getMapping().getModel()) != null)
                .collect(Collectors.groupingBy(analyzer -> Method.pluginIdOf(analyzer.getMapping().getModel()),
                        Collectors.mapping(AnalyzerMethodCoverageServiceImpl::toMethodAnalyzer,
                                Collectors.collectingAndThen(Collectors.toList(),
                                        analyzers -> analyzers.stream().sorted(BY_NAME).toList()))));
    }

    private static MethodAnalyzer toMethodAnalyzer(Analyzer analyzer) {
        return new MethodAnalyzer(analyzer.getId(), analyzer.getName(), analyzer.getStatus().name());
    }
}
