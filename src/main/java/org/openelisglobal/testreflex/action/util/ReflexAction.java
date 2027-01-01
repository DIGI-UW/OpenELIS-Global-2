/**
 * The contents of this file are subject to the Mozilla Public License Version 1.1 (the "License");
 * you may not use this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.mozilla.org/MPL/
 *
 * <p>Software distributed under the License is distributed on an "AS IS" basis, WITHOUT WARRANTY OF
 * ANY KIND, either express or implied. See the License for the specific language governing rights
 * and limitations under the License.
 *
 * <p>The Original Code is OpenELIS code.
 *
 * <p>Copyright (C) CIRG, University of Washington, Seattle WA. All Rights Reserved.
 */
package org.openelisglobal.testreflex.action.util;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.RuleResultScope;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.observationhistory.valueholder.ObservationHistory;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.scriptlet.service.ScriptletService;
import org.openelisglobal.scriptlet.valueholder.Scriptlet;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.service.EffectiveTestStatusService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.testreflex.valueholder.TestReflex;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;

public abstract class ReflexAction {

    protected static final String INTERPERET_TYPE = "I";

    private Analysis generatedAnalysis;
    private CaseWork generatedCaseWork;
    private String actor;

    public record CaseWork(org.openelisglobal.sample.valueholder.Sample order, String sampleTypeId, SampleItem sample,
            Test test) {
    }

    private boolean flagAction = false;

    private String flag;
    protected ObservationHistory observation;
    protected TestReflex reflex;
    protected Result result;
    protected Result finalResult;

    protected static AnalysisService analysisService = SpringContext.getBean(AnalysisService.class);
    private TestService testService = SpringContext.getBean(TestService.class);
    private ScriptletService scriptletService = SpringContext.getBean(ScriptletService.class);

    /*
     * Creates a new Analysis from a testReflex based on the current analysis of the
     * result. Points to the same sample, and sets parent child relationship.
     */
    public void handleReflex(TestReflex reflex, Result result, String actionSelectionId) {
        handleReflex(reflex, result, actionSelectionId, result.getSysUserId());
    }

    public void handleReflex(TestReflex reflex, Result result, String actionSelectionId, String actor) {
        this.reflex = reflex;
        this.result = result;
        this.actor = actor;
        generatedAnalysis = null;
        generatedCaseWork = null;

        String flag = reflex.getFlags();
        if (!GenericValidator.isBlankOrNull(flag)) {
            handleFlagAction(reflex, actionSelectionId);
        } else {
            handleTestsAndScriptlets(reflex);
        }
    }

    private void handleTestsAndScriptlets(TestReflex reflex) {
        Test test = reflex.getAddedTest();
        if (test != null) {
            createReflexedAnalysis(test);
        }

        Scriptlet scriptlet = reflex.getActionScriptlet();
        if (scriptlet != null) {
            handleScriptletAction(scriptlet);
        }
    }

    private void handleTestAction(String testId) {
        createReflexedAnalysis(testService.getActiveTestById(Integer.parseInt(testId)));
    }

    protected void createReflexedAnalysis(Test test) {
        if (test != null) {
            Analysis currentAnalysis = result.getAnalysis();
            analysisService.getData(currentAnalysis);

            // Gate the unit where the generated work will actually be filed.
            // V2 case-opening tests use their catalog unit; ordinary reflexes
            // retain the triggering analysis's unit.
            EffectiveTestStatusService effectiveTestStatus = SpringContext.getBean(EffectiveTestStatusService.class);
            TestSection owningSection = test.isOpensMicrobiologyCase() ? test.getTestSection()
                    : currentAnalysis.getTestSection();
            boolean testItselfInactive = !"Y".equals(test.getIsActive());
            boolean owningSectionInactive = effectiveTestStatus.isLabUnitInactive(owningSection);
            if (testItselfInactive || owningSectionInactive) {
                // Logged at ERROR deliberately. A susceptibility reflex that
                // silently fails to fire is a patient-safety event, not a
                // configuration annoyance: no user is present at this point, so
                // the only way anyone learns is from the record left here
                // (comment 37313 §7).
                String reason = testItselfInactive ? "the test itself is inactive"
                        : "its lab unit '" + (owningSection == null ? "(none)" : owningSection.getTestSectionName())
                                + "' is inactive";
                LogEvent.logError(this.getClass().getSimpleName(), "createReflexedAnalysis",
                        "REFLEX BLOCKED: test '" + test.getName() + "' (id " + test.getId()
                                + ") was not generated because " + reason
                                + ". Reactivate it, or reassign the test, to restore this reflex.");
                generatedAnalysis = null;
                return;
            }

            boolean caseOnly = test.isOpensMicrobiologyCase() && "CASE".equals(test.getMicrobiologyCaseRole());
            Target target = targetForGeneratedTest(test, currentAnalysis, !caseOnly);
            SampleItem targetItem = target == null ? currentAnalysis.getSampleItem() : target.sample();
            if (caseOnly) {
                generatedCaseWork = new CaseWork(currentAnalysis.getSampleItem().getSample(),
                        target == null ? currentAnalysis.getSampleItem().getTypeOfSampleId() : target.typeId(),
                        targetItem, test);
                return;
            }
            generatedAnalysis = new Analysis();
            generatedAnalysis.setTest(test);
            generatedAnalysis.setIsReportable(currentAnalysis.getIsReportable());
            generatedAnalysis.setAnalysisType(currentAnalysis.getAnalysisType());
            generatedAnalysis.setRevision(currentAnalysis.getRevision());
            generatedAnalysis.setStartedDate(DateUtil.getNowAsTimestamp());
            generatedAnalysis
                    .setStatusId(SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.NotStarted));
            generatedAnalysis.setParentAnalysis(currentAnalysis);
            generatedAnalysis.setParentResult(result);
            if (targetItem != null) {
                generatedAnalysis.setSampleItem(targetItem);
                generatedAnalysis.setSampleTypeName(
                        targetItem.getTypeOfSample() == null ? null : targetItem.getTypeOfSample().getLocalizedName());
            } else {
                generatedAnalysis.setSampleItem(currentAnalysis.getSampleItem());
                generatedAnalysis.setSampleTypeName(currentAnalysis.getSampleTypeName());
            }
            generatedAnalysis.setTestSection(owningSection);
        }
    }

    /**
     * The specimen the reflexed test is reported on.
     *
     * <p>
     * The rule says so. The builder collects a specimen alongside the test to add,
     * and that pairing is the lab's instruction about where the generated result
     * belongs: trigger on Respiratory Swab, report on DBS. The order is given that
     * specimen when it does not already hold one, because the generated test is the
     * reason to have it. A Case-role target instead records requested work when its
     * specimen has not been collected; it has no result analysis to create.
     *
     * <p>
     * Read from add_sample_type_id and never from sample_type_id - the latter
     * scopes which result triggers the rule, and reading it here would file the
     * generated test against the specimen that fired it, which is the conflation
     * the two columns exist to prevent.
     *
     * <p>
     * Only where the rule names no target specimen is one inferred from the added
     * test's own configuration, and then only when the answer is unambiguous: a
     * test the order holds several eligible specimens for names no single one, and
     * the triggering specimen stays the safer choice over guessing between them.
     */
    private Target targetForGeneratedTest(Test test, Analysis currentAnalysis, boolean createSample) {
        if (test == null || currentAnalysis == null || currentAnalysis.getSampleItem() == null) {
            return null;
        }
        if (reflex != null && !GenericValidator.isBlankOrNull(reflex.getAddedSampleTypeId())) {
            return targetForType(currentAnalysis, reflex.getAddedSampleTypeId(), createSample);
        }
        List<TypeOfSample> configured = SpringContext.getBean(TypeOfSampleService.class)
                .getTypeOfSampleForTest(test.getId());
        if (configured == null || configured.isEmpty()) {
            return null;
        }
        Set<String> allowed = new HashSet<>();
        configured.forEach(type -> allowed.add(type.getId()));
        List<SampleItem> items = SpringContext.getBean(SampleItemService.class)
                .getSampleItemsBySampleId(currentAnalysis.getSampleItem().getSample().getId());
        if (items == null) {
            return null;
        }
        SampleItem match = null;
        for (SampleItem item : items) {
            if (allowed.contains(item.getTypeOfSampleId())) {
                if (match != null) {
                    return null;
                }
                match = item;
            }
        }
        if (match == null && configured.size() == 1) {
            return targetForType(currentAnalysis, configured.get(0).getId(), createSample);
        }
        return match == null ? null : new Target(match.getTypeOfSampleId(), match);
    }

    /**
     * The specimen of this type the generated test goes on: the triggering specimen
     * when it is of that type, so an order holding two Serum tubes reports each
     * tube's reflexed test on that tube (OGC-1821); otherwise the order's first
     * specimen of the type, added when the order has none. Taking the first one
     * always put both tubes' tests on tube 1.
     */
    private Target targetForType(Analysis currentAnalysis, String typeId, boolean createSample) {
        SampleItem own = currentAnalysis.getSampleItem();
        if (own != null && typeId.equals(own.getTypeOfSampleId())) {
            return new Target(typeId, own);
        }
        RuleResultScope scope = SpringContext.getBean(RuleResultScope.class);
        SampleItem sample = createSample
                ? scope.resolveOrCreateSampleItemForTarget(currentAnalysis.getSampleItem().getSample(), typeId, actor)
                : scope.sampleItemForTarget(currentAnalysis.getSampleItem().getSample(), typeId);
        return new Target(typeId, sample);
    }

    private record Target(String typeId, SampleItem sample) {
    }

    /*
     * This method should respond to directions from the flag
     */
    protected void handleFlagAction(TestReflex reflex, String actionSelectionId) {
        if (TestReflexUtil.isUserChoiceReflex(reflex) && actionSelectionId != null) {
            String[] parsedSelection = actionSelectionId.split("_");

            if ("script".equals(parsedSelection[0])) {
                handleScriptletAction(parsedSelection[1]);
            } else if ("test".equals(parsedSelection[0])) {
                handleTestAction(parsedSelection[1]);
            }
        }
    }

    private void handleScriptletAction(String scriptletId) {
        handleScriptletAction(scriptletService.getScriptletById(scriptletId));
    }

    protected abstract void handleScriptletAction(Scriptlet scriptlet);

    public Analysis getNewAnalysis() {
        return generatedAnalysis;
    }

    public CaseWork getCaseWork() {
        return generatedCaseWork;
    }

    public boolean isFlagAction() {
        return flagAction;
    }

    public String getFlag() {
        return flag;
    }

    public ObservationHistory getObservation() {
        return observation;
    }

    public TestReflex getReflex() {
        return reflex;
    }

    public Result getFinalResult() {
        return finalResult;
    }
}
