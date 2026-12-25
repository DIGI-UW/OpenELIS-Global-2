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
 * <p>Copyright (C) The Minnesota Department of Health. All Rights Reserved.
 */
package org.openelisglobal.resultvalidation.bean;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.Pattern;
import java.io.Serializable;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.common.validator.ValidationHelper;
import org.openelisglobal.resultvalidation.form.ResultValidationForm;
import org.openelisglobal.validation.annotations.SafeHtml;
import org.openelisglobal.validation.annotations.ValidAccessionNumber;

public class AnalysisItem implements Serializable {

    private static final long serialVersionUID = 1L;

    private String id;

    private String units;

    private String testName;

    @ValidAccessionNumber(groups = { ResultValidationForm.ResultValidation.class })
    private String accessionNumber;

    /** Set for pool-level analyses so the validation UI can render the pool tag. */
    private String vectorPoolId;
    private int vectorPoolMemberCount;
    private String sampleType;

    private String patientName;

    private String patientInfo;
    private String noPatientReasonCode;
    private String noPatientReason;
    private String expandedUncertainty;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { ResultValidationForm.ResultValidation.class })
    private String result;

    /**
     * The result exactly as entered or received; {@link #result} is that value as
     * reported, rounded to the test's places (OGC-1544). Modify starts from it.
     */
    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { ResultValidationForm.ResultValidation.class })
    private String displayResult;

    // OGC-1417: the validator correcting the value has acknowledged it as
    // critical, or confirmed it although it lies outside the valid range
    private boolean criticalAcknowledged = false;
    private boolean invalidResultConfirmed = false;

    private String receivedDate;

    private boolean isAccepted = false;

    private boolean isRejected = false;

    private boolean sampleIsAccepted = false;

    private boolean sampleIsRejected = false;

    private boolean isManual = false;

    private String errorMessage;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { ResultValidationForm.ResultValidation.class })
    private String note;

    @Pattern(regexp = ValidationHelper.ID_REGEX, groups = { ResultValidationForm.ResultValidation.class })
    private String noteId;

    private String statusId;

    @Pattern(regexp = ValidationHelper.ID_REGEX, groups = { ResultValidationForm.ResultValidation.class })
    private String sampleId;

    @Pattern(regexp = ValidationHelper.ID_REGEX, groups = { ResultValidationForm.ResultValidation.class })
    private String analysisId;

    @Pattern(regexp = ValidationHelper.ID_REGEX, groups = { ResultValidationForm.ResultValidation.class })
    private String testId;

    @Pattern(regexp = ValidationHelper.ID_REGEX, groups = { ResultValidationForm.ResultValidation.class })
    private String resultId;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { ResultValidationForm.ResultValidation.class })
    private String testResultComponentId;

    private Double lowerCritical;
    private Double higherCritical;
    // NORMAL | ABNORMAL | CRITICAL | INVALID, computed server-side against the
    // patient-conditional limit; the same flag Results Entry shows (OGC-1121).
    private String resultFlag;
    private String normalRange;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { ResultValidationForm.ResultValidation.class })
    private String resultType;

    private String completeDate;

    private boolean isPositive = false;

    private boolean isHighlighted = false;

    private Timestamp lastUpdated;

    private int sampleGroupingNumber = 0;

    private String testSortNumber;

    private String integralResult;

    private String integralAnalysisId;

    private String genscreenResult;

    private String genscreenAnalysisId;

    private String murexResult;

    private String murexAnalysisId;

    private String vironostikaResult;

    private String vironostikaAnalysisId;

    private String genieIIResult;

    private String genieIIAnalysisId;

    private String genieII100Result;

    private String genieII100AnalysisId;

    private String genieII10Result;

    private String genieII10AnalysisId;

    private String westernBlot1Result;

    private String westernBlot1AnalysisId;

    private String westernBlot2Result;

    private String westernBlot2AnalysisId;

    private String p24AgResult;

    private String p24AgAnalysisId;

    private String biolineResult;

    private String biolineAnalysisId;

    private String innoliaResult;

    private String innoliaAnalysisId;

    private String finalResult;

    private String nextTest;
    /*
     * this is very specific to showing calculated results, generalize if there are
     * more than just log calculations
     */
    private boolean displayResultAsLog = false;

    private boolean showAcceptReject = true;

    private List<IdValuePair> methods;
    private List<IdValuePair> referralOrganizations;
    private List<IdValuePair> referralReasons;
    /**
     * The test was sent to a reference laboratory; this result came back from it.
     */
    private boolean referredOut = false;

    private List<IdValuePair> dictionaryResults;

    private boolean isMultipleResultForSample = false;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { ResultValidationForm.ResultValidation.class })
    private String multiSelectResultValues = "{}";

    private boolean readOnly = false;

    private boolean isReflexGroup = false;

    private boolean isChildReflex = false;

    private boolean nonconforming = false;

    /**
     * The QC-fail signal (OGC-1147): a control covering this analysis failed and
     * the resulting non-conformity is still open. Distinct from
     * {@link #nonconforming}, which is a sample-level QA event — this one is about
     * the run's quality control.
     */
    private boolean qcHold = false;

    /**
     * Whether the row's QC hold keeps it from release: a run's undecided failed
     * control always does (OGC-1200 FR-C4), an open QC non-conformity only where
     * the site says so.
     */
    private boolean qcHoldBlocksRelease = false;

    private String pastNotes;

    private String qualifiedDictionaryId;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { ResultValidationForm.ResultValidation.class })
    private String qualifiedResultValue = "";

    private String qualifiedResultId;

    private boolean hasQualifiedResult = false;

    private int reportingDecimalPlaces = -1;

    private String rejectReasonId;

    private boolean valid = true;

    private boolean isNormal;

    private String collectionDate;

    private String timeHolding;

    private String resultDate;

    private boolean modified = false;

    private boolean nceOpen = false;

    private boolean ackPending = false;

    /**
     * OGC-1506 FR-E10: validating this result as it stands sends an alert rule's
     * message outside the laboratory, so the queue lists it first with a tag.
     */
    private boolean priorityAlert = false;

    private boolean critical = false;

    private String qcStatus;

    /**
     * OGC-1200 FR-G3: what the run this result came from says about its test's
     * quality control, or null for a result that came from no run.
     */
    private org.openelisglobal.resultrun.form.RunQcFact runQc;

    /**
     * The server's verdict on the row's lane (OGC-1226 FR-5): true when every row
     * of its analysis satisfies {@code ValidationSignals.isClear}. The page reads
     * it and never derives a lane of its own.
     */
    private boolean clear = false;

    private String criticalRange;
    /** Message key saying why no reference range was applied, or null. */
    private String rangeNotAppliedReason;

    private String enteredBy;
    private boolean selfValidationBlocked;

    public boolean isSelfValidationBlocked() {
        return selfValidationBlocked;
    }

    public void setSelfValidationBlocked(boolean blocked) {
        selfValidationBlocked = blocked;
    }

    /** OGC-1364 v2: the e-signature the validator gave for this sign-off. */
    private Long signatureId;
    /**
     * OGC-1364 v2: whether sequential sign-off decorated this row; the level fields
     * mean nothing while it is off.
     */
    private boolean sequentialSignOff;
    /** OGC-1364 v2: the reviews the analysis needs (1 without the policy). */
    private int reviewLevels = 1;
    /** OGC-1364 v2: the level the next signature signs. */
    private int reviewLevel = 1;
    private String reviewRoleName;
    /** OGC-1364 v2: why this user cannot sign the next level, or null. */
    private String reviewBlockedReason;
    private List<org.openelisglobal.validationpolicy.form.ReviewState.SignOff> signOffs = new ArrayList<>();
    private List<org.openelisglobal.validationpolicy.form.ReviewState.SignOff> supersededSignOffs = new ArrayList<>();

    public Long getSignatureId() {
        return signatureId;
    }

    public void setSignatureId(Long signatureId) {
        this.signatureId = signatureId;
    }

    public boolean isSequentialSignOff() {
        return sequentialSignOff;
    }

    public void setSequentialSignOff(boolean sequentialSignOff) {
        this.sequentialSignOff = sequentialSignOff;
    }

    public int getReviewLevels() {
        return reviewLevels;
    }

    public int getReviewLevel() {
        return reviewLevel;
    }

    public String getReviewRoleName() {
        return reviewRoleName;
    }

    public String getReviewBlockedReason() {
        return reviewBlockedReason;
    }

    public List<org.openelisglobal.validationpolicy.form.ReviewState.SignOff> getSignOffs() {
        return signOffs;
    }

    public List<org.openelisglobal.validationpolicy.form.ReviewState.SignOff> getSupersededSignOffs() {
        return supersededSignOffs;
    }

    public void setReviewLevels(int reviewLevels) {
        this.reviewLevels = reviewLevels;
    }

    public void setReviewLevel(int reviewLevel) {
        this.reviewLevel = reviewLevel;
    }

    public void setReviewRoleName(String reviewRoleName) {
        this.reviewRoleName = reviewRoleName;
    }

    public void setReviewBlockedReason(String reviewBlockedReason) {
        this.reviewBlockedReason = reviewBlockedReason;
    }

    public void setSignOffs(List<org.openelisglobal.validationpolicy.form.ReviewState.SignOff> signOffs) {
        this.signOffs = signOffs == null ? new ArrayList<>() : signOffs;
    }

    public void setSupersededSignOffs(
            List<org.openelisglobal.validationpolicy.form.ReviewState.SignOff> supersededSignOffs) {
        this.supersededSignOffs = supersededSignOffs == null ? new ArrayList<>() : supersededSignOffs;
    }

    public void applyReviewState(org.openelisglobal.validationpolicy.form.ReviewState state) {
        sequentialSignOff = true;
        reviewLevels = state.levels();
        reviewLevel = state.nextLevel();
        reviewRoleName = state.nextRoleName();
        reviewBlockedReason = state.blockedReason();
        signOffs = new ArrayList<>(state.signOffs());
        supersededSignOffs = new ArrayList<>(state.superseded());
    }

    private String enteredDate;

    private String componentLabel;

    private Integer componentDisplayOrder;

    private String methodName;

    private String analyzerName;

    private String noteVisibility;

    private String noteContext;

    private List<org.openelisglobal.test.beanItems.TestResultItem.AnalysisNote> analysisNotes;

    /**
     * OGC-1030 (FR-J1) — analysis.lastupdated as epoch millis when the row was
     * served; round-tripped to detect stale pages.
     */
    private String analysisLastupdated;

    /** OGC-1030 (FR-D2) — the specimen the inline NCE form files against. */
    private String sampleItemId;

    /**
     * OGC-1030 (FR-A4) — released at result entry without a validator; read-only in
     * the queue.
     */
    private boolean autoValidated = false;

    /**
     * OGC-1017 — for a recorded automatic release: when it happened, who saved the
     * result and the rule that released it. Blank for results released before
     * automatic releases were recorded.
     */
    private String autoReleasedAt;
    private String autoReleasedBy;
    private String autoReleaseRule;

    /**
     * OGC-1030 (FR-D2) — the NCE number filed when rejecting, recorded in the
     * rejection note.
     */
    private String nceNumber;

    public String getRejectReasonId() {
        return rejectReasonId;
    }

    public void setRejectReasonId(String rejectReasonId) {
        this.rejectReasonId = rejectReasonId;
    }

    public AnalysisItem() {
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    public String getTestName() {
        return testName;
    }

    public void setTestName(String testName) {
        this.testName = testName;
    }

    public void setUnits(String units) {
        this.units = units;
    }

    public String getUnits() {
        return units;
    }

    public void setAccessionNumber(String accessionNumber) {
        this.accessionNumber = accessionNumber;
    }

    public String getAccessionNumber() {
        return accessionNumber;
    }

    public String getVectorPoolId() {
        return vectorPoolId;
    }

    public void setVectorPoolId(String vectorPoolId) {
        this.vectorPoolId = vectorPoolId;
    }

    public int getVectorPoolMemberCount() {
        return vectorPoolMemberCount;
    }

    public void setVectorPoolMemberCount(int vectorPoolMemberCount) {
        this.vectorPoolMemberCount = vectorPoolMemberCount;
    }

    public String getSampleType() {
        return sampleType;
    }

    public void setSampleType(String sampleType) {
        this.sampleType = sampleType;
    }

    public void setResult(String result) {
        this.result = result;
    }

    public String getResult() {
        return result;
    }

    public String getDisplayResult() {
        return displayResult;
    }

    public void setDisplayResult(String displayResult) {
        this.displayResult = displayResult;
    }

    public String getNormalRange() {
        return normalRange;
    }

    public void setNormalRange(String normalRange) {
        this.normalRange = normalRange;
    }

    public void setReceivedDate(String receivedDate) {
        this.receivedDate = receivedDate;
    }

    public String getReceivedDate() {
        return receivedDate;
    }

    public void setIsAccepted(boolean isAccepted) {
        this.isAccepted = isAccepted;
    }

    public boolean getIsAccepted() {
        return isAccepted;
    }

    public void setIsRejected(boolean isRejected) {
        this.isRejected = isRejected;
    }

    public boolean getIsRejected() {
        return isRejected;
    }

    public boolean isSampleIsAccepted() {
        return sampleIsAccepted;
    }

    public void setSampleIsAccepted(boolean sampleIsAccepted) {
        this.sampleIsAccepted = sampleIsAccepted;
    }

    public boolean isSampleIsRejected() {
        return sampleIsRejected;
    }

    public void setSampleIsRejected(boolean sampleIsRejected) {
        this.sampleIsRejected = sampleIsRejected;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public String getNote() {
        return note;
    }

    public void setStatusId(String statusId) {
        this.statusId = statusId;
    }

    public String getStatusId() {
        return statusId;
    }

    public void setSampleId(String sampleId) {
        this.sampleId = sampleId;
    }

    public String getSampleId() {
        return sampleId;
    }

    public void setTestId(String testId) {
        this.testId = testId;
    }

    public String getTestId() {
        return testId;
    }

    public void setCompleteDate(String completeDate) {
        this.completeDate = completeDate;
    }

    public String getCompleteDate() {
        return completeDate;
    }

    public void setPositive(boolean isPositive) {
        this.isPositive = isPositive;
    }

    public boolean getPositive() {
        return isPositive;
    }

    public void setIsHighlighted(boolean isHighlighted) {
        this.isHighlighted = isHighlighted;
    }

    public boolean getIsHighlighted() {
        return isHighlighted;
    }

    public void setLastUpdated(Timestamp lastupdated) {
        lastUpdated = lastupdated;
    }

    public Timestamp getLastUpdated() {
        return lastUpdated;
    }

    public void setSampleGroupingNumber(int sampleGroupingNumber) {
        this.sampleGroupingNumber = sampleGroupingNumber;
    }

    public int getSampleGroupingNumber() {
        return sampleGroupingNumber;
    }

    public void setTestSortNumber(String testSortNumber) {
        this.testSortNumber = testSortNumber;
    }

    public String getTestSortNumber() {
        return testSortNumber;
    }

    public void setManual(boolean isManual) {
        this.isManual = isManual;
    }

    public boolean getManual() {
        return isManual;
    }

    public String getIntegralResult() {
        return integralResult;
    }

    public void setIntegralResult(String integralResult) {
        this.integralResult = integralResult;
    }

    public void setIntegralAnalysisId(String integralAnalysisId) {
        this.integralAnalysisId = integralAnalysisId;
    }

    public String getIntegralAnalysisId() {
        return integralAnalysisId;
    }

    public String getMurexResult() {
        return murexResult;
    }

    public void setMurexResult(String murexResult) {
        this.murexResult = murexResult;
    }

    public void setMurexAnalysisId(String murexAnalysisId) {
        this.murexAnalysisId = murexAnalysisId;
    }

    public String getMurexAnalysisId() {
        return murexAnalysisId;
    }

    public String getVironostikaResult() {
        return vironostikaResult;
    }

    public void setVironostikaResult(String vironostikaResult) {
        this.vironostikaResult = vironostikaResult;
    }

    public void setVironostikaAnalysisId(String vironostikaAnalysisId) {
        this.vironostikaAnalysisId = vironostikaAnalysisId;
    }

    public String getVironostikaAnalysisId() {
        return vironostikaAnalysisId;
    }

    public String getGenieIIResult() {
        return genieIIResult;
    }

    public void setGenieIIResult(String genieIIResult) {
        this.genieIIResult = genieIIResult;
    }

    public void setGenieIIAnalysisId(String genieIIAnalysisId) {
        this.genieIIAnalysisId = genieIIAnalysisId;
    }

    public String getGenieIIAnalysisId() {
        return genieIIAnalysisId;
    }

    public String getGenieII100Result() {
        return genieII100Result;
    }

    public void setGenieII100Result(String genieII100Result) {
        this.genieII100Result = genieII100Result;
    }

    public void setGenieII100AnalysisId(String genieII100AnalysisId) {
        this.genieII100AnalysisId = genieII100AnalysisId;
    }

    public String getGenieII100AnalysisId() {
        return genieII100AnalysisId;
    }

    public String getGenieII10Result() {
        return genieII10Result;
    }

    public void setGenieII10Result(String genieII10Result) {
        this.genieII10Result = genieII10Result;
    }

    public void setGenieII10AnalysisId(String genieII10AnalysisId) {
        this.genieII10AnalysisId = genieII10AnalysisId;
    }

    public String getGenieII10AnalysisId() {
        return genieII10AnalysisId;
    }

    public String getWesternBlot1Result() {
        return westernBlot1Result;
    }

    public void setWesternBlot1Result(String westernBlot1Result) {
        this.westernBlot1Result = westernBlot1Result;
    }

    public void setWesternBlot1AnalysisId(String westernBlot1AnalysisId) {
        this.westernBlot1AnalysisId = westernBlot1AnalysisId;
    }

    public String getWesternBlot1AnalysisId() {
        return westernBlot1AnalysisId;
    }

    public String getWesternBlot2Result() {
        return westernBlot2Result;
    }

    public void setWesternBlot2Result(String westernBlot2Result) {
        this.westernBlot2Result = westernBlot2Result;
    }

    public void setWesternBlot2AnalysisId(String westernBlot2AnalysisId) {
        this.westernBlot2AnalysisId = westernBlot2AnalysisId;
    }

    public String getWesternBlot2AnalysisId() {
        return westernBlot2AnalysisId;
    }

    public String getP24AgResult() {
        return p24AgResult;
    }

    public void setP24AgResult(String p24AgResult) {
        this.p24AgResult = p24AgResult;
    }

    public void setP24AgAnalysisId(String p24AgAnalysisId) {
        this.p24AgAnalysisId = p24AgAnalysisId;
    }

    public String getP24AgAnalysisId() {
        return p24AgAnalysisId;
    }

    public void setFinalResult(String finalResult) {
        this.finalResult = finalResult;
    }

    public String getFinalResult() {
        return finalResult;
    }

    public void setNextTest(String nextTest) {
        this.nextTest = nextTest;
    }

    public String getNextTest() {
        return nextTest;
    }

    public void setDictionaryResults(List<IdValuePair> dictionaryResults) {
        this.dictionaryResults = dictionaryResults;
    }

    public List<IdValuePair> getDictionaryResults() {
        return dictionaryResults;
    }

    public List<IdValuePair> getMethods() {
        return methods;
    }

    public void setMethods(List<IdValuePair> methods) {
        this.methods = methods;
    }

    public List<IdValuePair> getReferralOrganizations() {
        return referralOrganizations;
    }

    public void setReferralOrganizations(List<IdValuePair> referralOrganizations) {
        this.referralOrganizations = referralOrganizations;
    }

    public List<IdValuePair> getReferralReasons() {
        return referralReasons;
    }

    public void setReferralReasons(List<IdValuePair> referralReasons) {
        this.referralReasons = referralReasons;
    }

    public boolean isReferredOut() {
        return referredOut;
    }

    public void setReferredOut(boolean referredOut) {
        this.referredOut = referredOut;
    }

    public void setAnalysisId(String analysisId) {
        this.analysisId = analysisId;
    }

    public String getAnalysisId() {
        return analysisId;
    }

    public void setNoteId(String noteId) {
        this.noteId = noteId;
    }

    public String getNoteId() {
        return noteId;
    }

    public void setResultId(String resultId) {
        this.resultId = resultId;
    }

    public String getResultId() {
        return resultId;
    }

    public String getTestResultComponentId() {
        return testResultComponentId;
    }

    public void setTestResultComponentId(String testResultComponentId) {
        this.testResultComponentId = testResultComponentId;
    }

    public void setResultType(String resultType) {
        this.resultType = resultType;
    }

    public String getResultType() {
        return resultType;
    }

    public void setDisplayResultAsLog(boolean displayResultAsLog) {
        this.displayResultAsLog = displayResultAsLog;
    }

    public boolean isDisplayResultAsLog() {
        return displayResultAsLog;
    }

    public void setShowAcceptReject(boolean showAcceptReject) {
        this.showAcceptReject = showAcceptReject;
    }

    public boolean isShowAcceptReject() {
        return showAcceptReject;
    }

    public void setMultipleResultForSample(boolean isMultipleResultForSample) {
        this.isMultipleResultForSample = isMultipleResultForSample;
    }

    public boolean isMultipleResultForSample() {
        return isMultipleResultForSample;
    }

    public String getMultiSelectResultValues() {
        return multiSelectResultValues;
    }

    public void setMultiSelectResultValues(String multiSelectResultValues) {
        this.multiSelectResultValues = multiSelectResultValues;
    }

    public void setReadOnly(boolean readOnly) {
        this.readOnly = readOnly;
    }

    public boolean isReadOnly() {
        return readOnly;
    }

    public boolean isReflexGroup() {
        return isReflexGroup;
    }

    public void setReflexGroup(boolean isReflexGroup) {
        this.isReflexGroup = isReflexGroup;
    }

    public boolean isChildReflex() {
        return isChildReflex;
    }

    public void setChildReflex(boolean isChildReflex) {
        this.isChildReflex = isChildReflex;
    }

    public String getBiolineResult() {
        return biolineResult;
    }

    public void setBiolineResult(String biolineResult) {
        this.biolineResult = biolineResult;
    }

    public String getBiolineAnalysisId() {
        return biolineAnalysisId;
    }

    public void setBiolineAnalysisId(String biolineAnalysisID) {
        biolineAnalysisId = biolineAnalysisID;
    }

    public boolean isNonconforming() {
        return nonconforming;
    }

    public void setNonconforming(boolean nonconforming) {
        this.nonconforming = nonconforming;
    }

    public boolean isQcHold() {
        return qcHold;
    }

    public void setQcHold(boolean qcHold) {
        this.qcHold = qcHold;
    }

    public boolean isQcHoldBlocksRelease() {
        return qcHoldBlocksRelease;
    }

    public void setQcHoldBlocksRelease(boolean qcHoldBlocksRelease) {
        this.qcHoldBlocksRelease = qcHoldBlocksRelease;
    }

    public String getInnoliaResult() {
        return innoliaResult;
    }

    public void setInnoliaResult(String innoliaResult) {
        this.innoliaResult = innoliaResult;
    }

    public String getInnoliaAnalysisId() {
        return innoliaAnalysisId;
    }

    public void setInnoliaAnalysisId(String innoliaAnalysisId) {
        this.innoliaAnalysisId = innoliaAnalysisId;
    }

    public String getPastNotes() {
        return pastNotes;
    }

    public void setPastNotes(String pastNotes) {
        this.pastNotes = pastNotes;
    }

    public String getQualifiedDictionaryId() {
        return qualifiedDictionaryId;
    }

    public void setQualifiedDictionaryId(String qualifiedDictionaryId) {
        this.qualifiedDictionaryId = qualifiedDictionaryId;
    }

    public String getQualifiedResultValue() {
        return qualifiedResultValue;
    }

    public void setQualifiedResultValue(String qualifiedResultValue) {
        this.qualifiedResultValue = qualifiedResultValue;
    }

    public boolean isHasQualifiedResult() {
        return hasQualifiedResult;
    }

    public void setHasQualifiedResult(boolean hasQualifiedResult) {
        this.hasQualifiedResult = hasQualifiedResult;
    }

    public String getQualifiedResultId() {
        return qualifiedResultId;
    }

    public void setQualifiedResultId(String qualifiedResultId) {
        this.qualifiedResultId = qualifiedResultId;
    }

    public int getReportingDecimalPlaces() {
        return reportingDecimalPlaces;
    }

    public void setReportingDecimalPlaces(int reportingDecimalPlaces) {
        this.reportingDecimalPlaces = reportingDecimalPlaces;
    }

    public boolean isValid() {
        return valid;
    }

    public void setValid(boolean valid) {
        this.valid = valid;
    }

    public boolean isNormal() {
        return isNormal;
    }

    public void setNormal(boolean isNormal) {
        this.isNormal = isNormal;
    }

    public boolean isModified() {
        return modified;
    }

    public void setModified(boolean modified) {
        this.modified = modified;
    }

    public boolean isNceOpen() {
        return nceOpen;
    }

    public void setNceOpen(boolean nceOpen) {
        this.nceOpen = nceOpen;
    }

    public boolean isAckPending() {
        return ackPending;
    }

    public void setAckPending(boolean ackPending) {
        this.ackPending = ackPending;
    }

    public boolean isPriorityAlert() {
        return priorityAlert;
    }

    public void setPriorityAlert(boolean priorityAlert) {
        this.priorityAlert = priorityAlert;
    }

    public boolean isCritical() {
        return critical;
    }

    public void setCritical(boolean critical) {
        this.critical = critical;
    }

    public String getQcStatus() {
        return qcStatus;
    }

    public void setQcStatus(String qcStatus) {
        this.qcStatus = qcStatus;
    }

    public org.openelisglobal.resultrun.form.RunQcFact getRunQc() {
        return runQc;
    }

    public void setRunQc(org.openelisglobal.resultrun.form.RunQcFact runQc) {
        this.runQc = runQc;
    }

    public boolean isClear() {
        return clear;
    }

    public void setClear(boolean clear) {
        this.clear = clear;
    }

    public String getCriticalRange() {
        return criticalRange;
    }

    public void setCriticalRange(String criticalRange) {
        this.criticalRange = criticalRange;
    }

    public String getEnteredBy() {
        return enteredBy;
    }

    public void setEnteredBy(String enteredBy) {
        this.enteredBy = enteredBy;
    }

    public String getEnteredDate() {
        return enteredDate;
    }

    public void setEnteredDate(String enteredDate) {
        this.enteredDate = enteredDate;
    }

    public String getComponentLabel() {
        return componentLabel;
    }

    public void setComponentLabel(String componentLabel) {
        this.componentLabel = componentLabel;
    }

    public Integer getComponentDisplayOrder() {
        return componentDisplayOrder;
    }

    public void setComponentDisplayOrder(Integer componentDisplayOrder) {
        this.componentDisplayOrder = componentDisplayOrder;
    }

    public String getMethodName() {
        return methodName;
    }

    public void setMethodName(String methodName) {
        this.methodName = methodName;
    }

    public String getAnalyzerName() {
        return analyzerName;
    }

    public void setAnalyzerName(String analyzerName) {
        this.analyzerName = analyzerName;
    }

    /**
     * OGC-1028 (FR-F1) — "E" send with result, "I" internal; blank = legacy
     * inference.
     */
    public String getNoteVisibility() {
        return noteVisibility;
    }

    public void setNoteVisibility(String noteVisibility) {
        this.noteVisibility = noteVisibility;
    }

    /**
     * OGC-1028 (FR-F1) — "VALIDATION" or "MODIFICATION"; blank = legacy "Result
     * Note".
     */
    public String getNoteContext() {
        return noteContext;
    }

    public void setNoteContext(String noteContext) {
        this.noteContext = noteContext;
    }

    public List<org.openelisglobal.test.beanItems.TestResultItem.AnalysisNote> getAnalysisNotes() {
        return analysisNotes == null ? new ArrayList<>() : analysisNotes;
    }

    public void setAnalysisNotes(List<org.openelisglobal.test.beanItems.TestResultItem.AnalysisNote> analysisNotes) {
        this.analysisNotes = analysisNotes;
    }

    public String getAnalysisLastupdated() {
        return analysisLastupdated;
    }

    public void setAnalysisLastupdated(String analysisLastupdated) {
        this.analysisLastupdated = analysisLastupdated;
    }

    public String getSampleItemId() {
        return sampleItemId;
    }

    public void setSampleItemId(String sampleItemId) {
        this.sampleItemId = sampleItemId;
    }

    public boolean isAutoValidated() {
        return autoValidated;
    }

    public void setAutoValidated(boolean autoValidated) {
        this.autoValidated = autoValidated;
    }

    public String getAutoReleasedAt() {
        return autoReleasedAt;
    }

    public void setAutoReleasedAt(String autoReleasedAt) {
        this.autoReleasedAt = autoReleasedAt;
    }

    public String getAutoReleasedBy() {
        return autoReleasedBy;
    }

    public void setAutoReleasedBy(String autoReleasedBy) {
        this.autoReleasedBy = autoReleasedBy;
    }

    public String getAutoReleaseRule() {
        return autoReleaseRule;
    }

    public void setAutoReleaseRule(String autoReleaseRule) {
        this.autoReleaseRule = autoReleaseRule;
    }

    public String getNceNumber() {
        return nceNumber;
    }

    public void setNceNumber(String nceNumber) {
        this.nceNumber = nceNumber;
    }

    public Double getLowerCritical() {
        return lowerCritical;
    }

    public void setLowerCritical(Double lowerCritical) {
        this.lowerCritical = lowerCritical;
    }

    public Double getHigherCritical() {
        return higherCritical;
    }

    public void setHigherCritical(Double higherCritical) {
        this.higherCritical = higherCritical;
    }

    public String getResultFlag() {
        return resultFlag;
    }

    public void setResultFlag(String resultFlag) {
        this.resultFlag = resultFlag;
    }

    public String getGenscreenResult() {
        return genscreenResult;
    }

    public void setGenscreenResult(String genscreenResult) {
        this.genscreenResult = genscreenResult;
    }

    public String getGenscreenAnalysisId() {
        return genscreenAnalysisId;
    }

    public void setGenscreenAnalysisId(String genscreenAnalysisId) {
        this.genscreenAnalysisId = genscreenAnalysisId;
    }

    public String getPatientName() {
        return patientName;
    }

    public void setPatientName(String patientName) {
        this.patientName = patientName;
    }

    public String getPatientInfo() {
        return patientInfo;
    }

    public void setPatientInfo(String patientInfo) {
        this.patientInfo = patientInfo;
    }

    /**
     * Why the order has no patient, when it was taken without one: the reason code
     * of its no-patient decision (EQA or MANUAL), else null (OGC-1239).
     */
    public String getNoPatientReasonCode() {
        return noPatientReasonCode;
    }

    public void setNoPatientReasonCode(String noPatientReasonCode) {
        this.noPatientReasonCode = noPatientReasonCode;
    }

    /** The reason recorded with the order's no-patient decision, else null. */
    public String getNoPatientReason() {
        return noPatientReason;
    }

    public void setNoPatientReason(String noPatientReason) {
        this.noPatientReason = noPatientReason;
    }

    public String getCollectionDate() {
        return collectionDate;
    }

    public void setCollectionDate(String collectionDate) {
        this.collectionDate = collectionDate;
    }

    public String getTimeHolding() {
        return timeHolding;
    }

    public void setTimeHolding(String timeHolding) {
        this.timeHolding = timeHolding;
    }

    public String getResultDate() {
        return resultDate;
    }

    public void setResultDate(String resultDate) {
        this.resultDate = resultDate;
    }

    public String getExpandedUncertainty() {
        return expandedUncertainty;
    }

    public void setExpandedUncertainty(String expandedUncertainty) {
        this.expandedUncertainty = expandedUncertainty;
    }

    public String getRangeNotAppliedReason() {
        return rangeNotAppliedReason;
    }

    public void setRangeNotAppliedReason(String rangeNotAppliedReason) {
        this.rangeNotAppliedReason = rangeNotAppliedReason;
    }

    @JsonIgnore
    public boolean isRangeNotApplied() {
        return rangeNotAppliedReason != null;
    }

    public boolean isCriticalAcknowledged() {
        return criticalAcknowledged;
    }

    public void setCriticalAcknowledged(boolean criticalAcknowledged) {
        this.criticalAcknowledged = criticalAcknowledged;
    }

    public boolean isInvalidResultConfirmed() {
        return invalidResultConfirmed;
    }

    public void setInvalidResultConfirmed(boolean invalidResultConfirmed) {
        this.invalidResultConfirmed = invalidResultConfirmed;
    }
}
