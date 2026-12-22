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
package org.openelisglobal.result.action.util;

import jakarta.servlet.http.HttpServletRequest;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.apache.commons.lang.StringUtils;
import org.apache.commons.validator.GenericValidator;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;
import org.json.simple.parser.ParseException;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.analysis.valueholder.ResultFile;
import org.openelisglobal.analyte.valueholder.Analyte;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.services.DisplayListService.ListType;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.ResultSaveService;
import org.openelisglobal.common.services.RuleResultScope;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.services.beanAdapters.ResultSaveBeanAdapter;
import org.openelisglobal.common.services.serviceBeans.ResultSaveBean;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.ControllerUtills;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.login.dao.UserModuleService;
import org.openelisglobal.method.service.MethodService;
import org.openelisglobal.note.service.NoteService;
import org.openelisglobal.note.service.NoteServiceImpl.NoteType;
import org.openelisglobal.note.valueholder.Note;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.referral.action.beanitems.ReferralItem;
import org.openelisglobal.referral.service.ReferralService;
import org.openelisglobal.referral.service.ReferralSetService;
import org.openelisglobal.referral.service.ReferralTypeService;
import org.openelisglobal.referral.valueholder.Referral;
import org.openelisglobal.referral.valueholder.ReferralResult;
import org.openelisglobal.referral.valueholder.ReferralSet;
import org.openelisglobal.referral.valueholder.ReferralStatus;
import org.openelisglobal.result.service.ResultInventoryService;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.service.ResultSignatureService;
import org.openelisglobal.result.valueholder.QcEvaluation;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.result.valueholder.ResultInventory;
import org.openelisglobal.result.valueholder.ResultSignature;
import org.openelisglobal.resultlimit.service.ResultLimitService;
import org.openelisglobal.resultlimits.valueholder.ResultLimit;
import org.openelisglobal.resultvalidation.util.ResultsValidationUtility;
import org.openelisglobal.resultvalidation.util.ValidationSignals;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.openelisglobal.test.beanItems.TestResultItem;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.testanalyte.service.TestAnalyteService;
import org.openelisglobal.testanalyte.valueholder.TestAnalyte;
import org.openelisglobal.testresultcomponent.service.TestResultComponentService;
import org.openelisglobal.typeoftestresult.service.TypeOfTestResultServiceImpl;
import org.openelisglobal.userrole.service.UserRoleService;
import org.openelisglobal.validationpolicy.service.ValidationPolicyService;
import org.openelisglobal.validationpolicy.valueholder.ReviewTrigger;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

// TODO unused
public class ResultUtil {
    private static final DictionaryService dictionaryService = SpringContext.getBean(DictionaryService.class);
    private static final TestAnalyteService testAnalyteService = SpringContext.getBean(TestAnalyteService.class);
    private static final AnalysisService analysisService = SpringContext.getBean(AnalysisService.class);
    private static final NoteService noteService = SpringContext.getBean(NoteService.class);
    private static final MethodService methodService = SpringContext.getBean(MethodService.class);
    private static final UserModuleService userModuleService = SpringContext.getBean(UserModuleService.class);
    private static final SampleHumanService sampleHumanService = SpringContext.getBean(SampleHumanService.class);
    private static final UserRoleService userRoleService = SpringContext.getBean(UserRoleService.class);
    private static final ResultLimitService resultLimitService = SpringContext.getBean(ResultLimitService.class);
    private static final OrganizationService organizationService = SpringContext.getBean(OrganizationService.class);
    private static final ResultInventoryService resultInventoryService = SpringContext
            .getBean(ResultInventoryService.class);
    private static final ResultSignatureService resultSigService = SpringContext.getBean(ResultSignatureService.class);

    private static String RESULT_EDIT_ROLE_ID;
    private static boolean resultEditRoleMissingLogged;
    private static String REFERRAL_CONFORMATION_ID;

    private static final String RESULTS_MODIFIER_ROLE_NAME = "Results modifier";

    /**
     * The Results modifier role id, resolved on first use. Was never assigned, so
     * {@link #userNotInRole} treated every non-admin as lacking the role when
     * role-based result editing is enabled (issue-2854).
     */
    private static String resultEditRoleId() {
        if (RESULT_EDIT_ROLE_ID == null) {
            org.openelisglobal.role.valueholder.Role editRole = SpringContext
                    .getBean(org.openelisglobal.role.service.RoleService.class)
                    .getRoleByName(RESULTS_MODIFIER_ROLE_NAME);
            if (editRole != null && !"-1".equals(editRole.getId())) {
                RESULT_EDIT_ROLE_ID = editRole.getId();
            } else if (!resultEditRoleMissingLogged) {
                resultEditRoleMissingLogged = true;
                LogEvent.logWarn("ResultUtil", "resultEditRoleId", "Results modifier role '"
                        + RESULTS_MODIFIER_ROLE_NAME
                        + "' not found; non-admin result editing is denied when roleRequiredForModifyResults is enabled");
            }
        }
        return RESULT_EDIT_ROLE_ID;
    }

    /**
     * The "Confirmation" referral type id, resolved on first use. The field was
     * never assigned in this class, so every referral built here reached the insert
     * with a null referral_type_id and died on its NOT NULL constraint (OGC-1023) —
     * the legacy JSP controller only ever populated its own copy.
     */
    private static String confirmationReferralTypeId() {
        if (REFERRAL_CONFORMATION_ID == null) {
            org.openelisglobal.referral.valueholder.ReferralType referralType = SpringContext
                    .getBean(ReferralTypeService.class).getReferralTypeByName("Confirmation");
            if (referralType != null) {
                REFERRAL_CONFORMATION_ID = referralType.getId();
            }
        }
        return REFERRAL_CONFORMATION_ID;
    }

    private static final String RESULT_SUBJECT = "Result Note";

    /** OGC-1021 (R2, FR-J1) — subject records the auto-set context axis. */
    private static final String RESULT_MODIFICATION_SUBJECT = "Result Note (Modification)";

    /** OGC-1026 (R7, FR-G1) — interpretation notes are filterable by subject. */
    private static final String INTERPRETATION_SUBJECT = "Interpretation";

    /**
     * Visibility axis of the dual-axis note (FR-J1): "E" = send with result
     * (external), anything else = internal — the legacy default.
     */
    private static NoteType noteTypeForVisibility(TestResultItem item) {
        return "E".equals(item.getNoteVisibility()) ? NoteType.EXTERNAL : NoteType.INTERNAL;
    }

    /**
     * Context axis of the dual-axis note (FR-J1): auto-set by the client's
     * edit-state machine. Entry keeps the legacy subject byte-for-byte.
     */
    private static String noteSubjectForContext(TestResultItem item) {
        return "MODIFICATION".equals(item.getNoteContext()) ? RESULT_MODIFICATION_SUBJECT : RESULT_SUBJECT;
    }

    /**
     * OGC-811 — a note authored from a component row belongs to that component;
     * items without a component (single-component tests, legacy pages) keep the
     * historic analysis-level scope (null).
     */
    private static Note scopedToComponent(Note note, TestResultItem item) {
        if (note != null && !GenericValidator.isBlankOrNull(item.getTestResultComponentId())) {
            note.setTestResultComponentId(item.getTestResultComponentId());
        }
        return note;
    }

    public static String getStringValueOfResult(Result result) {
        if (TypeOfTestResultServiceImpl.ResultType.isDictionaryVariant(result.getResultType())) {
            return dictionaryService.getDictionaryById(result.getValue()).getLocalizedName();
        } else {
            return result.getValue();
        }
    }

    @SuppressWarnings("unchecked")
    public static TestAnalyte getTestAnalyteForResult(Result result) {
        /*
         * The logic behind this code is that there is a matching of some analytes to
         * the number of times the test has been run. i.e. if there is a positive HIV
         * test some labs will run it again as a reflex. This code below is to make sure
         * that we don't have an endless loop, but it does not feel very robust. This is
         * due for a refactoring.
         *
         */
        if (result.getTestResult() != null) {
            List<TestAnalyte> testAnalyteList = testAnalyteService
                    .getAllTestAnalytesPerTest(result.getTestResult().getTest());

            if (testAnalyteList.size() == 1) {
                return testAnalyteList.get(0);
            }

            if (testAnalyteList.size() > 1) {
                int distanceFromRoot = 0;

                Analysis parentAnalysis = result.getAnalysis().getParentAnalysis();

                while (parentAnalysis != null) {
                    distanceFromRoot++;
                    parentAnalysis = parentAnalysis.getParentAnalysis();
                }

                int index = Math.min(distanceFromRoot, testAnalyteList.size() - 1);

                return testAnalyteList.get(index);
            }
        }
        return null;
    }

    /**
     * The test's reflex analytes other than the one the result is stored on
     * ({@link #getTestAnalyteForResult}), so that every rule on the test is
     * evaluated against the result, whether the test was ordered directly or added
     * by another test's reflex. A repeat of a test that already ran up its reflex
     * chain gets none: it is limited to the rule at its depth, which keeps it from
     * adding the same test again on every result.
     */
    @SuppressWarnings("unchecked")
    public static List<Analyte> getOtherAnalyteForResult(Result result) {
        List<Analyte> otherAnalyte = new ArrayList<>();
        if (result.getTestResult() != null) {
            List<TestAnalyte> testAnalyteList = testAnalyteService
                    .getAllTestAnalytesPerTest(result.getTestResult().getTest());
            if (testAnalyteList == null) {
                return otherAnalyte; // or handle the null case appropriately
            }

            Set<TestAnalyte> othertestAnalyteList = new HashSet<>();
            Analyte defaultAnalyte = result.getAnalyte();
            if (defaultAnalyte == null) {
                return otherAnalyte;
            }
            if (testAnalyteList.size() == 1) {
                return otherAnalyte;
            }

            if (testAnalyteList.size() > 1) {

                if (!repeatsTestUpItsChain(result.getAnalysis(), result.getTestResult().getTest())) {
                    testAnalyteList.forEach(ta -> {
                        if (!ta.getAnalyte().getId().equals(defaultAnalyte.getId())) {
                            othertestAnalyteList.add(ta);
                        }
                    });
                }
                othertestAnalyteList.forEach(a -> {
                    otherAnalyte.add(a.getAnalyte());
                });

                return otherAnalyte;
            }
        }
        return otherAnalyte;
    }

    /**
     * True when an analysis up the reflex chain of {@code analysis} ran
     * {@code test}, so that this analysis is a repeat of it.
     */
    private static boolean repeatsTestUpItsChain(Analysis analysis, org.openelisglobal.test.valueholder.Test test) {
        if (analysis == null || test == null || test.getId() == null) {
            return false;
        }
        Analysis ancestor = analysis.getParentAnalysis();
        while (ancestor != null) {
            if (ancestor.getTest() != null && test.getId().equals(ancestor.getTest().getId())) {
                return true;
            }
            ancestor = ancestor.getParentAnalysis();
        }
        return false;
    }

    public static boolean areNotes(TestResultItem item) {
        return !GenericValidator.isBlankOrNull(item.getNote());
    }

    public static boolean isReferred(TestResultItem testResultItem) {
        // return testResultItem.isShadowReferredOut();
        return testResultItem.isRefer();
    }

    public static boolean isRejected(TestResultItem testResultItem) {
        return testResultItem.isShadowRejected();
    }

    public static boolean areResults(TestResultItem item) {
        return !(GenericValidator.isBlankOrNull(item.getShadowResultValue())
                || (TypeOfTestResultServiceImpl.ResultType.DICTIONARY.matches(item.getResultType())
                        && "0".equals(item.getShadowResultValue())))
                || (TypeOfTestResultServiceImpl.ResultType.isMultiSelectVariant(item.getResultType())
                        && !GenericValidator.isBlankOrNull(item.getMultiSelectResultValues()));
    }

    public static boolean isForcedToAcceptance(TestResultItem item) {
        return !GenericValidator.isBlankOrNull(item.getForceTechApproval());
    }

    /**
     * Multi-component analyses post one TestResultItem per component, all sharing
     * the same analysisId. The same detached Analysis instance must be reused
     * across those items so the analysis is registered for update (and later
     * merged) only once per save; merging a second detached copy after the first
     * merge flushes fails the optimistic lock on lastupdated and rolls back the
     * whole transaction.
     */
    public static Analysis resolveModifiedAnalysis(ResultsUpdateDataSet actionDataSet, String analysisId) {
        Analysis analysis = actionDataSet.findModifiedAnalysis(analysisId);
        if (analysis == null) {
            analysis = analysisService.get(analysisId);
            actionDataSet.getModifiedAnalysis().add(analysis);
            if (SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Finalized)
                    .equals(analysis.getStatusId())) {
                actionDataSet.getFinalizedBeforeSave().add(analysisId);
            }
        }
        return analysis;
    }

    public static void createAnalysisOnlyUpdates(ResultsUpdateDataSet actionDataSet, HttpServletRequest request) {
        for (TestResultItem testResultItem : actionDataSet.getAnalysisOnlyChangeResults()) {

            Analysis analysis = resolveModifiedAnalysis(actionDataSet, testResultItem.getAnalysisId());
            analysis.setSysUserId(ControllerUtills.getSysUserId(request));
            analysis.setCompletedDate(DateUtil.convertStringDateToTimestampLenient(testResultItem.getTestDate()));
            if (testResultItem.getAnalysisMethod() != null) {
                analysis.setAnalysisType(testResultItem.getAnalysisMethod());
            }
            if (!GenericValidator.isBlankOrNull(testResultItem.getTestMethod())) {
                analysis.setMethod(methodService.get(testResultItem.getTestMethod()));
            }
            if (testResultItem.getResultFile() != null) {
                ResultFile resultFile = createResultFile(testResultItem.getResultFile());
                if (resultFile != null) {
                    analysis.setResultFile(resultFile);
                }
            }
        }
    }

    public static void createResultsFromItems(ResultsUpdateDataSet actionDataSet, boolean supportReferrals,
            boolean alwaysValidate, boolean useTechnicianName, String statusRuleSet, HttpServletRequest request) {

        // OGC-745 follow-up: reject force-acceptance without a justification note
        // server-side, before any persistence runs. The UI's AcceptUnconditionallyGuard
        // already enforces a non-blank note, but a scripted / direct API client could
        // post forceTechApproval=true with a blank forceTechApprovalNote and bypass the
        // audit_trail invariant otherwise. Fail fast at the BAD_REQUEST level so
        // partial persistence cannot occur for any item in the batch.
        for (TestResultItem testResultItem : actionDataSet.getModifiedItems()) {
            if (isForcedToAcceptance(testResultItem)
                    && GenericValidator.isBlankOrNull(testResultItem.getForceTechApprovalNote())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Unconditional acceptance requires a non-blank justification note " + "(testResult["
                                + testResultItem.getAnalysisId() + "].forceTechApprovalNote).");
            }
        }

        Set<String> correctedFlagComputedIds = new HashSet<>();

        for (TestResultItem testResultItem : actionDataSet.getModifiedItems()) {

            Analysis analysis = resolveModifiedAnalysis(actionDataSet, testResultItem.getAnalysisId());
            analysis.setStatusId(
                    getStatusForTestResult(testResultItem, alwaysValidate, analysis, actionDataSet.getModifiedItems()));
            actionDataSet.statusDecidedAtEntry(analysis,
                    SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Finalized));
            analysis.setSysUserId(actionDataSet.getCurrentUserId());
            if (!GenericValidator.isBlankOrNull(testResultItem.getTestMethod())) {
                analysis.setMethod(methodService.get(testResultItem.getTestMethod()));
            }
            // OGC-1021 (R2, FR-B1/B2): the instrument instance is its own field.
            // null = the client did not send it (legacy pages) — never clears;
            // blank = an explicit "no instrument" chosen in the unified panel.
            if (testResultItem.getAnalyzerId() != null) {
                analysis.setAnalyzerId(GenericValidator.isBlankOrNull(testResultItem.getAnalyzerId()) ? null
                        : testResultItem.getAnalyzerId());
            }

            actionDataSet.addToNoteList(scopedToComponent(noteService.createSavableNote(analysis,
                    noteTypeForVisibility(testResultItem), testResultItem.getNote(),
                    noteSubjectForContext(testResultItem), actionDataSet.getCurrentUserId()), testResultItem));

            // OGC-1021 (R2, FR-D5): a dilution changes the reported value, so the
            // factor and the raw measured value are preserved as an internal
            // provenance note (reuse-first — no new schema).
            if (!GenericValidator.isBlankOrNull(testResultItem.getDilutionFactor())) {
                actionDataSet.addToNoteList(scopedToComponent(noteService.createSavableNote(analysis, NoteType.INTERNAL,
                        MessageUtil.getMessage("note.dilution.applied",
                                new String[] { testResultItem.getDilutionFactor(),
                                        GenericValidator.isBlankOrNull(testResultItem.getMeasuredValue()) ? "?"
                                                : testResultItem.getMeasuredValue(),
                                        testResultItem.getResultValue() }),
                        RESULT_SUBJECT, actionDataSet.getCurrentUserId()), testResultItem));
            }

            // OGC-745: persist unconditional-acceptance justification as a
            // distinct note type so supervisor audit review can filter on it.
            if (ResultUtil.isForcedToAcceptance(testResultItem)
                    && !GenericValidator.isBlankOrNull(testResultItem.getForceTechApprovalNote())) {
                actionDataSet.addToNoteList(scopedToComponent(noteService.createSavableNote(analysis,
                        NoteType.UNCONDITIONAL_ACCEPTANCE_REASON, testResultItem.getForceTechApprovalNote(),
                        RESULT_SUBJECT, actionDataSet.getCurrentUserId()), testResultItem));
            }

            // OGC-1026 (R7, FR-G1): the clinical interpretation goes with the
            // result to the report — an EXTERNAL note under its own subject
            if (!GenericValidator.isBlankOrNull(testResultItem.getInterpretation())) {
                actionDataSet.addToNoteList(scopedToComponent(noteService.createSavableNote(analysis, NoteType.EXTERNAL,
                        testResultItem.getInterpretation().trim(), INTERPRETATION_SUBJECT,
                        actionDataSet.getCurrentUserId()), testResultItem));
            }

            if (testResultItem.isShadowRejected()) {
                testResultItem.setResultValue("");
                testResultItem.setShadowResultValue("");
                String rejectedReasonId = testResultItem.getRejectReasonId();
                for (IdValuePair rejectReason : SpringContext.getBean(DisplayListService.class)
                        .getList(ListType.REJECTION_REASONS)) {
                    if (rejectedReasonId.equals(rejectReason.getId())) {
                        actionDataSet.addToNoteList(scopedToComponent(
                                noteService.createSavableNote(analysis, NoteType.REJECTION_REASON,
                                        rejectReason.getValue(), RESULT_SUBJECT, actionDataSet.getCurrentUserId()),
                                testResultItem));
                        break;
                    }
                }
            }

            ResultSaveBean bean = ResultSaveBeanAdapter.fromTestResultItem(testResultItem);
            ResultSaveService resultSaveService = new ResultSaveService(analysis, actionDataSet.getCurrentUserId());
            // deletable Results will be written to, not read
            List<Result> results = resultSaveService.createResultsFromTestResultItem(bean,
                    actionDataSet.getDeletableResults());

            boolean correctedSinceReport = resultSaveService.isUpdatedResult()
                    && analysisService.releasedResultHasBeenReported(analysis);
            if (correctedFlagComputedIds.add(analysis.getId())) {
                analysis.setCorrectedSincePatientReport(correctedSinceReport);
            } else if (correctedSinceReport) {
                analysis.setCorrectedSincePatientReport(true);
            }

            if (analysisService.hasBeenCorrectedSinceLastPatientReport(analysis)) {
                Note note = noteService.createSavableNote(analysis, NoteType.EXTERNAL,
                        MessageUtil.getMessage("note.corrected.result"), RESULT_SUBJECT,
                        actionDataSet.getCurrentUserId());
                if (!noteService.duplicateNoteExists(note)) {
                    actionDataSet.addToNoteList(scopedToComponent(noteService.createSavableNote(analysis,
                            NoteType.EXTERNAL, MessageUtil.getMessage("note.corrected.result"), RESULT_SUBJECT,
                            actionDataSet.getCurrentUserId()), testResultItem));
                }
            }

            // If there is more than one result then each user selected reflex gets mapped
            // to that result
            for (Result result : results) {
                addResult(result, testResultItem, analysis, results.size() > 1, actionDataSet, useTechnicianName,
                        request);

                if (analysisShouldBeUpdated(testResultItem, result, supportReferrals)) {
                    updateAnalysis(testResultItem, testResultItem.getTestDate(), analysis, statusRuleSet);
                }
            }
            if (supportReferrals && testResultItem.isRefer()) {
                handleReferrals(testResultItem, testResultItem.getReferralItem(), results, analysis, actionDataSet,
                        request);
            }
        }
    }

    /**
     * OGC-1608: a save that would release a test while one of its required
     * components still has no result leaves it awaiting validation instead, so the
     * test is not complete and the patient report stays partial until that
     * component is resulted. The values this save writes count as well as the
     * stored ones.
     */
    public static void holdOpenWhileRequiredComponentsBlank(ResultsUpdateDataSet actionDataSet) {
        IStatusService statusService = SpringContext.getBean(IStatusService.class);
        RuleResultScope scope = SpringContext.getBean(RuleResultScope.class);
        ResultService resultService = SpringContext.getBean(ResultService.class);
        TestResultComponentService componentService = SpringContext.getBean(TestResultComponentService.class);
        for (Analysis analysis : actionDataSet.getModifiedAnalysis()) {
            if (!statusService.matches(analysis.getStatusId(), AnalysisStatus.Finalized)) {
                continue;
            }
            String testId = analysisService.getTest(analysis).getId();
            Map<String, String> componentResults = new HashMap<>();
            for (Result stored : resultService.getResultsByAnalysis(analysis)) {
                if (stored.getParentResult() == null && !GenericValidator.isBlankOrNull(stored.getValue())) {
                    componentResults.put(scope.componentIdOf(stored), stored.getValue());
                }
            }
            for (TestResultItem item : actionDataSet.getModifiedItems()) {
                if (!analysis.getId().equals(item.getAnalysisId())) {
                    continue;
                }
                String componentId = GenericValidator.isBlankOrNull(item.getTestResultComponentId())
                        ? scope.primaryComponentId(testId)
                        : item.getTestResultComponentId();
                if (noResults(item.getShadowResultValue(), item.getMultiSelectResultValues(), item.getResultType())) {
                    componentResults.remove(componentId);
                } else {
                    componentResults.put(componentId, item.getShadowResultValue());
                }
            }
            if (!componentService.getRequiredComponentsWithoutResult(testId, componentResults).isEmpty()) {
                analysis.setStatusId(statusService.getStatusID(AnalysisStatus.TechnicalAcceptance));
            }
        }
    }

    /**
     * A test already carrying a live referral must not be referred again: the
     * second referral would come with its own subcontract row and its own FHIR
     * Task, and nothing downstream could tell which of the two the reference lab is
     * working on. Results Entry hides the action once a test is referred; this is
     * the same rule for anything that reaches a save directly.
     */
    public static boolean hasOpenReferral(Analysis analysis) {
        return analysis != null && analysis.getId() != null
                && SpringContext.getBean(ReferralService.class).hasOpenReferral(analysis.getId());
    }

    /**
     * Whoever raised a referral: the referrer named on the form, else the
     * technician credited with the result, else the person saving.
     *
     * <p>
     * All three rungs are needed. The Results Entry writers used to set the
     * technician and then overwrite it with the form's referrer, which no client
     * sends, so nothing was recorded at all; the unified Results page shows a
     * technician but never asks for one; and Order Entry sends neither.
     */
    public static String requesterNameFor(String referrer, String technician, String actorUserId) {
        if (!GenericValidator.isBlankOrNull(referrer)) {
            return referrer;
        }
        if (!GenericValidator.isBlankOrNull(technician)) {
            return technician;
        }
        if (GenericValidator.isBlankOrNull(actorUserId)) {
            return null;
        }
        SystemUser user = SpringContext.getBean(SystemUserService.class).getUserById(actorUserId);
        return user == null ? null : user.getNameForDisplay();
    }

    public static void handleReferrals(TestResultItem testResultItem, ReferralItem referralItem, List<Result> results,
            Analysis analysis, ResultsUpdateDataSet actionDataSet, HttpServletRequest request) {
        if (hasOpenReferral(analysis)) {
            LogEvent.logWarn(ResultUtil.class.getSimpleName(), "handleReferrals",
                    "refused a second referral on analysis " + analysis.getId()
                            + ": one is still open. Cancel it before referring the test again.");
            return;
        }
        // List<Referral> referrals = new ArrayList<>();
        Referral referral = new Referral();
        referral.setFhirUuid(UUID.randomUUID());
        // Born DRAFT with its subcontract row, exactly as the Order Entry Refer Out
        // does: REQUESTED is reached only by a dispatch, and every lifecycle
        // transition reads the subcontract row (OGC-1188).
        referral.setStatus(ReferralStatus.DRAFT);
        referral.setSubcontract(SpringContext.getBean(ReferralSetService.class).buildSubcontractFromItem(referralItem,
                actionDataSet.getCurrentUserId()));
        referral.setSysUserId(actionDataSet.getCurrentUserId());
        referral.setReferralTypeId(confirmationReferralTypeId());
        referral.setRequestDate(new Timestamp(new Date().getTime()));
        referral.setSentDate(DateUtil.convertStringDateToTruncatedTimestamp(referralItem.getReferredSendDate()));
        referral.setRequesterName(requesterNameFor(referralItem.getReferrer(), testResultItem.getTechnician(),
                actionDataSet.getCurrentUserId()));
        referral.setOrganization(organizationService.get(referralItem.getReferredInstituteId()));
        referral.setAnalysis(analysis);

        referral.setReferralReasonId(referralItem.getReferralReasonId());

        ReferralResult referralResult = new ReferralResult();
        referralResult.setReferralId(referral.getId());
        referralResult.setSysUserId(actionDataSet.getCurrentUserId());
        referralResult.setTestId(referralItem.getReferredTestId());
        if (results.size() == 1) {
            referralResult.setResult(results.get(0));
        }

        ReferralSet referralSet = new ReferralSet();
        referralSet.setReferral(referral);
        referralSet.getExistingReferralResults().add(referralResult);
        actionDataSet.getSavableReferralSets().add(referralSet);

        String originalResultNote = originalResultNote(testResultItem);
        if (originalResultNote != null) {
            actionDataSet.addToNoteList(scopedToComponent(noteService.createSavableNote(analysis, NoteType.INTERNAL,
                    originalResultNote, RESULT_SUBJECT, ControllerUtills.getSysUserId(request)), testResultItem));
        }
    }

    /**
     * The internal note a referral leaves with the value entered before the test
     * was referred, or null when nothing was entered: an empty "Original Result:"
     * note, listed under Past Notes in Validation, told the validator nothing
     * (OGC-1750).
     */
    public static String originalResultNote(TestResultItem testResultItem) {
        String value = testResultItem.getResultValue();
        if (StringUtils.isBlank(value)) {
            return null;
        }
        String shown = value;
        if (TypeOfTestResultServiceImpl.ResultType.isDictionaryVariant(testResultItem.getResultType())
                || TypeOfTestResultServiceImpl.ResultType.isMultiSelectVariant(testResultItem.getResultType())) {
            if ("0".equals(value)) {
                return null;
            }
            Dictionary dictionary = dictionaryService.get(value);
            if (dictionary != null) {
                shown = dictionary.getLocalizedDictionaryName() == null ? dictionary.getDictEntry()
                        : dictionary.getLocalizedDictionaryName().getLocalizedValue();
            }
        }
        return MessageUtil.getMessage("referral.original.result") + ": " + shown;
    }

    public static boolean analysisShouldBeUpdated(TestResultItem testResultItem, Result result,
            boolean supportReferrals) {
        return result != null && !GenericValidator.isBlankOrNull(result.getValue())
                || (supportReferrals && ResultUtil.isReferred(testResultItem))
                || ResultUtil.isForcedToAcceptance(testResultItem) || testResultItem.isShadowRejected();
    }

    public static void addResult(Result result, TestResultItem testResultItem, Analysis analysis,
            boolean multipleResultsForAnalysis, ResultsUpdateDataSet actionDataSet, boolean useTechnicianName,
            HttpServletRequest request) {
        boolean newResult = result.getId() == null;
        boolean newAnalysisInLoop = analysis != actionDataSet.getPreviousAnalysis();

        ResultSignature technicianResultSignature = null;

        if (useTechnicianName && newAnalysisInLoop) {
            technicianResultSignature = createTechnicianSignatureFromResultItem(testResultItem, request);
        }

        ResultInventory testKit = createTestKitLinkIfNeeded(testResultItem, ResultsLoadUtility.TESTKIT, request);
        if (testResultItem.getResultFile() != null) {
            ResultFile resultFile = createResultFile(testResultItem.getResultFile());
            if (resultFile != null) {
                analysis.setResultFile(resultFile);
            }
        }

        analysis.setReferredOut(testResultItem.isReferredOut());
        analysis.setEnteredDate(DateUtil.getNowAsTimestamp());

        if (newResult) {
            analysis.setEnteredDate(DateUtil.getNowAsTimestamp());
            analysis.setRevision("1");
        } else if (newAnalysisInLoop) {
            analysis.setRevision(String.valueOf(Integer.parseInt(analysis.getRevision()) + 1));
        }

        SampleService sampleService = SpringContext.getBean(SampleService.class);
        Sample sample = sampleService.getSampleByAccessionNumber(testResultItem.getAccessionNumber());
        Patient patient = sampleService.getPatient(sample);

        Map<String, List<String>> triggersToReflexesMap = new HashMap<>();

        getSelectedReflexes(testResultItem.getReflexJSONResult(), triggersToReflexesMap);

        if (newResult) {
            actionDataSet.getNewResults().add(new ResultSet(result, technicianResultSignature, testKit, patient, sample,
                    triggersToReflexesMap, multipleResultsForAnalysis));
        } else {
            actionDataSet.getModifiedResults().add(new ResultSet(result, technicianResultSignature, testKit, patient,
                    sample, triggersToReflexesMap, multipleResultsForAnalysis));
        }

        actionDataSet.setPreviousAnalysis(analysis);
    }

    public static void getSelectedReflexes(String reflexJSONResult, Map<String, List<String>> triggersToReflexesMap) {
        if (!GenericValidator.isBlankOrNull(reflexJSONResult)) {
            JSONParser parser = new JSONParser();
            try {
                JSONObject jsonResult = (JSONObject) parser.parse(reflexJSONResult.replaceAll("'", "\""));

                for (Object compoundReflexes : jsonResult.values()) {
                    if (compoundReflexes != null) {
                        String triggerIds = (String) ((JSONObject) compoundReflexes).get("triggerIds");
                        List<String> selectedReflexIds = new ArrayList<>();
                        JSONArray selectedReflexes = (JSONArray) ((JSONObject) compoundReflexes).get("selected");
                        for (Object selectedReflex : selectedReflexes) {
                            selectedReflexIds.add(((String) selectedReflex));
                        }
                        triggersToReflexesMap.put(triggerIds.trim(), selectedReflexIds);
                    }
                }
            } catch (ParseException e) {
                LogEvent.logDebug(e);
            }
        }
    }

    public static String getStatusForTestResult(TestResultItem testResult, boolean alwaysValidate) {
        return getStatusForTestResult(testResult, alwaysValidate,
                GenericValidator.isBlankOrNull(testResult.getAnalysisId()) ? null
                        : analysisService.get(testResult.getAnalysisId()));
    }

    /**
     * The analysis status a saved result earns. A result is finalized without a
     * validator only when it would sit in the Validation queue's Clear lane
     * (OGC-1226 FR-7, one predicate for the lane and for automation): the lab has
     * not asked to validate everything, the test's limit does not insist on it, and
     * {@link ValidationSignals#isClearAtEntry} says clear. Everything else waits
     * for a validator. A save that carries no result (a note on its own) leaves the
     * test not started even where every result is validated: there is nothing for a
     * validator to release, unless the technician accepts it as it stands. On a
     * test with several parts it leaves the test where its other parts' results put
     * it.
     *
     * <p>
     * With useMultiLevelValidation on, the validation policy (OGC-1364) replaces
     * "validate all results": All results waits for review, Only results that need
     * review applies the clearance rule, and No review releases a valid result at
     * entry unless the test's limit or blocked self-validation insists on review.
     */
    public static String getStatusForTestResult(TestResultItem testResult, boolean alwaysValidate, Analysis analysis) {
        return getStatusForTestResult(testResult, alwaysValidate, analysis, List.of());
    }

    /**
     * As {@link #getStatusForTestResult(TestResultItem, boolean, Analysis)}, with
     * the other items of the same save, whose values count for the test's other
     * parts.
     */
    public static String getStatusForTestResult(TestResultItem testResult, boolean alwaysValidate, Analysis analysis,
            List<TestResultItem> sameSave) {
        Optional<ReviewTrigger> policy = SpringContext.getBean(ValidationPolicyService.class)
                .entryReviewTrigger(labUnitIdOf(testResult, analysis));
        boolean releaseWithoutReview = policy.isPresent() && policy.get() == ReviewTrigger.NONE;
        if (policy.isPresent()) {
            alwaysValidate = policy.get() == ReviewTrigger.ALL;
        }
        if (ConfigurationProperties.getInstance().isPropertyValueEqual(Property.BLOCK_SELF_VALIDATION, "true")) {
            alwaysValidate = true;
            releaseWithoutReview = false;
        }
        if (testResult.isShadowRejected() && ConfigurationProperties.getInstance()
                .isPropertyValueEqual(Property.VALIDATE_REJECTED_TESTS, "true")) {
            return SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.TechnicalRejected);
        } else if (testResult.isShadowRejected()) {
            return SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Canceled);
        }
        boolean noResult = noResults(testResult.getShadowResultValue(), testResult.getMultiSelectResultValues(),
                testResult.getResultType());
        if ((alwaysValidate && !noResult) || !testResult.isValid() || ResultUtil.isForcedToAcceptance(testResult)) {
            return SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.TechnicalAcceptance);
        } else if (noResult) {
            return anotherPartHoldsAResult(testResult, analysis, sameSave) ? analysis.getStatusId()
                    : SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.NotStarted);
        } else {
            ResultLimit resultLimit = GenericValidator.isBlankOrNull(testResult.getResultLimitId()) ? null
                    : resultLimitService.get(testResult.getResultLimitId());
            if (resultLimit != null && resultLimit.isAlwaysValidate()) {
                return SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.TechnicalAcceptance);
            }
            if (releaseWithoutReview) {
                return SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Finalized);
            }
            if (rangeNotApplied(testResult, analysis) || !clearAtEntry(testResult, analysis, resultLimit)) {
                return SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.TechnicalAcceptance);
            }
            return SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Finalized);
        }
    }

    /**
     * The lab unit whose validation policy decides: the analysis's unit, or the
     * test's unit for a result not yet tied to an analysis.
     */
    private static String labUnitIdOf(TestResultItem testResult, Analysis analysis) {
        if (analysis != null && analysis.getTestSection() != null) {
            return analysis.getTestSection().getId();
        }
        if (GenericValidator.isBlankOrNull(testResult.getTestId())) {
            return null;
        }
        return SpringContext.getBean(TestService.class).getMatch("id", testResult.getTestId())
                .map(org.openelisglobal.test.valueholder.Test::getTestSection).map(TestSection::getId).orElse(null);
    }

    /**
     * The patient's missing sex or birth date kept a range that depends on it from
     * applying. Decided here from the stored patient, not from the page's range, so
     * such a result always waits for a validator.
     */
    private static boolean rangeNotApplied(TestResultItem testResult, Analysis analysis) {
        if (analysis == null || analysis.getSampleItem() == null || analysis.getSampleItem().getSample() == null) {
            return false;
        }
        Patient patient = SpringContext.getBean(SampleService.class).getPatient(analysis.getSampleItem().getSample());
        String componentId = GenericValidator.isBlankOrNull(testResult.getTestResultComponentId()) ? null
                : testResult.getTestResultComponentId();
        return resultLimitService.selectResultLimitForResult(analysis, null, patient, componentId).isRangeNotApplied();
    }

    /**
     * Gathers what the clearance rule needs at entry time: the limit's range
     * verdict, the quality-control verdict already recorded on the result being
     * re-saved (a first save has none yet), an open non-conformity on the sample
     * item, whether this save follows an earlier one (the revision is bumped after
     * the status is chosen, so a revision of at least 1 here means a modification)
     * and the item's nonconforming flag.
     */
    private static boolean clearAtEntry(TestResultItem testResult, Analysis analysis, ResultLimit resultLimit) {
        String qcStatus = ValidationSignals.QC_UNKNOWN;
        if (!GenericValidator.isBlankOrNull(testResult.getResultId())) {
            Result existing = SpringContext.getBean(ResultService.class).get(testResult.getResultId());
            if (existing != null && existing.getQcEvaluation() == QcEvaluation.FAIL) {
                qcStatus = ValidationSignals.QC_FAIL;
            }
        }
        boolean nceOpen = analysis != null
                && SpringContext.getBean(ResultsValidationUtility.class).hasOpenNonConformity(analysis);
        boolean modified = analysis != null && !GenericValidator.isBlankOrNull(analysis.getRevision())
                && !"0".equals(analysis.getRevision().trim());
        return ValidationSignals.isClearAtEntry(resultLimit, testResult.getResultType(), testResult.getResultValue(),
                qcStatus, nceOpen, modified, testResult.isNonconforming());
    }

    /**
     * True when a part of the analysis other than the item's own holds a result:
     * carried by another item of the same save, or stored for a part this save does
     * not empty.
     */
    private static boolean anotherPartHoldsAResult(TestResultItem item, Analysis analysis,
            List<TestResultItem> sameSave) {
        if (analysis == null || GenericValidator.isBlankOrNull(analysis.getId())
                || GenericValidator.isBlankOrNull(analysis.getStatusId())) {
            return false;
        }
        RuleResultScope scope = SpringContext.getBean(RuleResultScope.class);
        String primaryComponentId = scope.primaryComponentId(analysisService.getTest(analysis).getId());
        Set<String> partsThisSaveWrites = new HashSet<>();
        partsThisSaveWrites.add(partOf(item, primaryComponentId));
        for (TestResultItem other : sameSave) {
            if (other == item || !analysis.getId().equals(other.getAnalysisId())) {
                continue;
            }
            if (!noResults(other.getShadowResultValue(), other.getMultiSelectResultValues(), other.getResultType())) {
                return true;
            }
            partsThisSaveWrites.add(partOf(other, primaryComponentId));
        }
        for (Result stored : SpringContext.getBean(ResultService.class).getResultsByAnalysis(analysis)) {
            if (stored.getParentResult() == null && !GenericValidator.isBlankOrNull(stored.getValue())
                    && !partsThisSaveWrites.contains(scope.componentIdOf(stored))) {
                return true;
            }
        }
        return false;
    }

    private static String partOf(TestResultItem item, String primaryComponentId) {
        return GenericValidator.isBlankOrNull(item.getTestResultComponentId()) ? primaryComponentId
                : item.getTestResultComponentId();
    }

    /**
     * True when neither the value nor the selections hold anything. The Results
     * page sends an empty selection as {@code "{}"} with every row.
     */
    public static boolean noResults(String value, String multiSelectValue, String type) {

        return (GenericValidator.isBlankOrNull(value) && noSelections(multiSelectValue))
                || (TypeOfTestResultServiceImpl.ResultType.DICTIONARY.matches(type) && "0".equals(value));
    }

    private static boolean noSelections(String multiSelectValue) {
        return GenericValidator.isBlankOrNull(multiSelectValue) || "{}".equals(multiSelectValue.replaceAll("\\s", ""));
    }

    public static ResultInventory createTestKitLinkIfNeeded(TestResultItem testResult, String testKitName,
            HttpServletRequest request) {
        ResultInventory testKit = null;

        if ((TestResultItem.ResultDisplayType.SYPHILIS.toString() == testResult.getResultDisplayType()
                || TestResultItem.ResultDisplayType.HIV.toString() == testResult.getResultDisplayType())
                && ResultsLoadUtility.TESTKIT.equals(testKitName)) {

            testKit = createTestKit(testResult, testKitName, testResult.getTestKitId(), request);
        }

        return testKit;
    }

    public static ResultInventory createTestKit(TestResultItem testResult, String testKitName, String testKitId,
            HttpServletRequest request) throws LIMSRuntimeException {
        ResultInventory testKit;
        testKit = new ResultInventory();

        if (!GenericValidator.isBlankOrNull(testKitId)) {
            testKit.setId(testKitId);
            testKit = resultInventoryService.get(testKitId);
        }

        testKit.setInventoryLocationId(testResult.getTestKitInventoryId());
        testKit.setDescription(testKitName);
        testKit.setSysUserId(ControllerUtills.getSysUserId(request));
        return testKit;
    }

    public static void updateAnalysis(TestResultItem testResultItem, String testDate, Analysis analysis,
            String statusRuleSet) {
        if (testResultItem.getAnalysisMethod() != null) {
            analysis.setAnalysisType(testResultItem.getAnalysisMethod());
        }
        // analysis.setStartedDateForDisplay(testDate);

        if (!GenericValidator.isBlankOrNull(testDate)) {
            analysis.setCompletedDate(DateUtil.convertStringDateToTimestampLenient(testDate));
        }

        // This needs to be refactored -- part of the logic is in
        // getStatusForTestResult. RetroCI over rides to whatever was set before
        if (statusRuleSet.equals(IActionConstants.STATUS_RULES_RETROCI)) {
            if (!SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Canceled)
                    .equals(analysis.getStatusId())) {
                analysis.setStatusId(
                        SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.TechnicalAcceptance));
            }
        }
    }

    public static ResultSignature createTechnicianSignatureFromResultItem(TestResultItem testResult,
            HttpServletRequest request) {
        ResultSignature sig = null;

        // The technician signature may be blank if the user changed a
        // conclusion and then changed it back. It will be dirty
        // but will not need a signature
        if (!GenericValidator.isBlankOrNull(testResult.getTechnician())) {
            sig = new ResultSignature();

            if (!GenericValidator.isBlankOrNull(testResult.getTechnicianSignatureId())) {
                sig = resultSigService.get(testResult.getTechnicianSignatureId());
            }

            sig.setIsSupervisor(false);
            sig.setNonUserName(testResult.getTechnician());

            sig.setSysUserId(ControllerUtills.getSysUserId(request));
        }
        return sig;
    }

    public static boolean modifyResultsRoleBased() {
        return "true"
                .equals(ConfigurationProperties.getInstance().getPropertyValue(Property.roleRequiredForModifyResults));
    }

    public static boolean userNotInRole(HttpServletRequest request) {
        if (userModuleService.isUserAdmin(request)) {
            return false;
        }
        String resultEditRoleId = resultEditRoleId();
        if (resultEditRoleId == null) {
            return true;
        }
        List<String> roleIds = userRoleService.getRoleIdsForUser(ControllerUtills.getSysUserId(request));
        return !roleIds.contains(resultEditRoleId);
    }

    public static Patient getPatient(Sample sample) {
        return sampleHumanService.getPatientForSample(sample);
    }

    public static ResultFile createResultFile(TestResultItem.ResultFileForm fileForm) {
        if (fileForm == null || GenericValidator.isBlankOrNull(fileForm.getFileName())
                || GenericValidator.isBlankOrNull(fileForm.getFileType()) || fileForm.getContent() == null
                || fileForm.getContent().length == 0) {
            return null;
        }
        ResultFile file = new ResultFile();
        file.setFileName(fileForm.getFileName());
        file.setFileType(fileForm.getFileType());
        file.setContent(fileForm.getContent());

        Timestamp now = new Timestamp(System.currentTimeMillis());
        file.setUploadedAt(now);
        file.setLastupdated(now);

        return file;
    }

}
