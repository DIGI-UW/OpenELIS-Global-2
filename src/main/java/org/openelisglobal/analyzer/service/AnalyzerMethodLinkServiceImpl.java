package org.openelisglobal.analyzer.service;

import java.util.Map;
import java.util.TreeMap;
import org.hibernate.exception.ConstraintViolationException;
import org.openelisglobal.analyzer.valueholder.Analyzer;
import org.openelisglobal.analyzer.valueholder.AnalyzerMapping;
import org.openelisglobal.common.exception.LIMSDuplicateRecordException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.method.service.MethodCatalogService;
import org.openelisglobal.method.service.MethodService;
import org.openelisglobal.method.valueholder.Method;
import org.openelisglobal.testmethod.service.TestMethodService;
import org.openelisglobal.testmethod.valueholder.TestMethod;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class AnalyzerMethodLinkServiceImpl implements AnalyzerMethodLinkService {

    /** The SQL state of a refused duplicate. */
    private static final String UNIQUE_VIOLATION = "23505";

    private final AnalyzerService analyzerService;
    private final AnalyzerMappingConfirmationService confirmationService;
    private final AnalyzerMethodCoverageService coverageService;
    private final MethodService methodService;
    private final MethodCatalogService methodCatalogService;
    private final TestMethodService testMethodService;

    public AnalyzerMethodLinkServiceImpl(AnalyzerService analyzerService,
            AnalyzerMappingConfirmationService confirmationService, AnalyzerMethodCoverageService coverageService,
            MethodService methodService, MethodCatalogService methodCatalogService,
            TestMethodService testMethodService) {
        this.analyzerService = analyzerService;
        this.confirmationService = confirmationService;
        this.coverageService = coverageService;
        this.methodService = methodService;
        this.methodCatalogService = methodCatalogService;
        this.testMethodService = testMethodService;
    }

    @Override
    @Transactional
    public void sync(String analyzerId, String actor) {
        // Two changes of one analyzer run one after the other.
        analyzerService.findByIdForUpdate(analyzerId)
                .orElseThrow(() -> new IllegalArgumentException("Analyzer not found: " + analyzerId));
        AnalyzerMapping inForce = analyzerService.getWithMapping(analyzerId).map(Analyzer::getMapping).orElse(null);
        if (inForce == null || inForce.getModel() == null || !isConfirmed(inForce)) {
            return;
        }
        try {
            matchLinks(analyzerId, inForce.getModel(), actor);
        } catch (RuntimeException e) {
            throw isTakenByAnotherChange(e) ? tryAgain(e) : e;
        }
    }

    private boolean isConfirmed(AnalyzerMapping mapping) {
        return confirmationService.findForMapping(mapping.getId())
                .filter(confirmation -> confirmation.getAuditEventId() != null).isPresent();
    }

    private void matchLinks(String analyzerId, String model, String actor) {
        // In order of test, so that two analyzers of a model wait for each other
        // instead of blocking each other.
        Map<String, Boolean> assayOnByTest = new TreeMap<>();
        for (AnalyzerTestCoverage covered : coverageService.ofAnalyzer(analyzerId)) {
            assayOnByTest.merge(covered.testId(), covered.assayOn(), Boolean::logicalOr);
        }
        String pluginId = Method.pluginIdOf(model);
        Method method = pluginId != null && assayOnByTest.containsValue(true)
                ? methodCatalogService.findOrCreateForModel(model, actor)
                : methodService.getByPluginId(pluginId);

        for (TestMethod link : testMethodService.getAnalyzerLinks(analyzerId)) {
            boolean stillCovered = method != null && method.getId().equals(link.getMethodId())
                    && assayOnByTest.containsKey(link.getTestId());
            if (!stillCovered) {
                giveUp(link, analyzerId, actor);
            }
        }
        if (method != null) {
            assayOnByTest.forEach((testId, assayOn) -> {
                if (assayOn) {
                    ensureLink(testId, method, analyzerId, actor);
                }
            });
        }
        refreshMethodListsAfterCommit();
    }

    private void ensureLink(String testId, Method method, String analyzerId, String actor) {
        TestMethod existing = testMethodService.getActiveTestMethodsByTestId(testId).stream()
                .filter(link -> method.getId().equals(link.getMethodId())).findFirst().orElse(null);
        if (existing == null) {
            testMethodService.addAnalyzerLink(testId, method.getId(), analyzerId, actor);
        } else if (TestMethod.SOURCE_ANALYZER_AUTO.equals(existing.getSource())
                && !analyzerId.equals(existing.getAnalyzerId())
                && coverageService.ofTest(testId).stream()
                        .noneMatch(covering -> covering.analyzerId().equals(existing.getAnalyzerId())
                                && covering.canBeOfModel(method.getPluginId()))) {
            // The analyzer it names was reset, or is gone.
            testMethodService.moveAnalyzerLink(existing.getId(), analyzerId, actor);
        }
    }

    private void giveUp(TestMethod link, String analyzerId, String actor) {
        Method method = methodService.findById(link.getMethodId());
        String pluginId = method == null ? null : method.getPluginId();
        coverageService.findAnalyzerFor(link.getTestId(), pluginId, analyzerId).ifPresentOrElse(
                other -> testMethodService.moveAnalyzerLink(link.getId(), other, actor),
                () -> testMethodService.removeAnalyzerLink(link.getId(), actor));
    }

    @Override
    @Transactional
    public void release(String analyzerId, String actor) {
        for (TestMethod link : testMethodService.getAnalyzerLinks(analyzerId)) {
            giveUp(link, analyzerId, actor);
        }
        refreshMethodListsAfterCommit();
    }

    /**
     * The lists are cached for the whole server, so they are read again only once
     * the change is certain. The change is saved by then, so a failure here is
     * logged and not reported as a failed change.
     */
    private static void refreshMethodListsAfterCommit() {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    DisplayListService.getInstance().refreshList(DisplayListService.ListType.METHODS);
                    DisplayListService.getInstance().refreshList(DisplayListService.ListType.METHODS_INACTIVE);
                } catch (RuntimeException e) {
                    LogEvent.logError(e);
                }
            }
        });
    }

    private static boolean isTakenByAnotherChange(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof LIMSDuplicateRecordException || cause instanceof ConstraintViolationException violation
                    && UNIQUE_VIOLATION.equals(violation.getSQLState())) {
                return true;
            }
        }
        return false;
    }

    private static AnalyzerRequestException tryAgain(RuntimeException cause) {
        AnalyzerRequestException refused = new AnalyzerRequestException("analyzer.mapping.error.methodTaken",
                "Another change to this analyzer model's method was saved at the same time. Try again.");
        refused.initCause(cause);
        return refused;
    }
}
