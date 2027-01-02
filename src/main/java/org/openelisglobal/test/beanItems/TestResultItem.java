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
 *
 * <p>Contributor(s): CIRG, University of Washington, Seattle WA.
 */
package org.openelisglobal.test.beanItems;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.Pattern;
import java.io.Serializable;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import org.openelisglobal.analysis.valueholder.ResultFile;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.provider.validation.AccessionNumberValidatorFactory.AccessionFormat;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.common.util.IsoDateNormalizer;
import org.openelisglobal.common.util.StringUtil;
import org.openelisglobal.common.util.YesNoBooleanDeserializer;
import org.openelisglobal.common.util.validator.CustomDateValidator.DateRelation;
import org.openelisglobal.common.validator.ValidationHelper;
import org.openelisglobal.referral.action.beanitems.ReferralItem;
import org.openelisglobal.result.action.util.ResultItem;
import org.openelisglobal.result.form.LogbookResultsForm;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultlimit.valueholder.ComplianceEvaluation;
import org.openelisglobal.resultrun.form.WaitingRun;
import org.openelisglobal.validation.annotations.SafeHtml;
import org.openelisglobal.validation.annotations.ValidAccessionNumber;
import org.openelisglobal.validation.annotations.ValidDate;
import org.openelisglobal.validation.annotations.ValidName;
import org.openelisglobal.validation.constraintvalidator.NameValidator.NameType;

@JsonIgnoreProperties(ignoreUnknown = true)
public class TestResultItem implements ResultItem, Serializable {

    private static final long serialVersionUID = 1L;

    @ValidAccessionNumber(format = AccessionFormat.UNFORMATTED, groups = { LogbookResultsForm.LogbookResults.class })
    private String accessionNumber;

    private String sequenceNumber;
    private boolean showSampleDetails = true;
    /*
     * What the h*** is a group separator? It is a work around for the grouped
     * results forms. If the issue were just displaying there wouldn't be an issue
     * with using nested collections but Struts 1.x makes it difficult to recover
     * the entered data with nested iterators so we are using a single iterator with
     * marked TestResultItems to do the grouping correctly.
     */
    private boolean isGroupSeparator = false;
    private int sampleGroupingNumber = 1; // display only -- groups like samples together

    /*
     * Used for inserting Patient Names/o into lists of TestResultItems
     */
    private boolean isServingAsTestGroupIdentifier = false;

    private static String NO = "no";

    @SuppressWarnings("unused")
    private static String YES = "yes";

    public enum Method {
        DNA, MANUAL, AUTO;
    }

    public enum ResultDisplayType {
        TEXT, POS_NEG, POS_NEG_IND, HIV, SYPHILIS;
    }

    private String sampleSource;

    @ValidDate(relative = DateRelation.PAST, acceptTime = true, groups = { LogbookResultsForm.LogbookResults.class })
    private String testDate;

    private String collectionDate;

    private String timeHolding;

    private String receivedDate;
    /*
     * N.B. test method is the type of test it is (HIV etc). analysisMethod is the
     * way the analysis is done automatic or manual
     */
    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { LogbookResultsForm.LogbookResults.class,
            LogbookResultsForm.LogbookResults.class })
    private String testMethod;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { LogbookResultsForm.LogbookResults.class })
    private String analysisMethod;

    private String testName;

    @Pattern(regexp = ValidationHelper.ID_REGEX, groups = { LogbookResultsForm.LogbookResults.class })
    private String testId;

    // Which result component of the test this row records (multi-component tests
    // render one row per component). Component UUID; null for single-component
    // tests.
    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { LogbookResultsForm.LogbookResults.class })
    private String testResultComponentId;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { LogbookResultsForm.LogbookResults.class })
    private String testKit1InventoryId;

    @Pattern(regexp = ValidationHelper.ID_REGEX, groups = { LogbookResultsForm.LogbookResults.class })
    private String testKitId;

    private boolean testKitInactive = false;
    private double upperNormalRange = 0;
    private double lowerNormalRange = 0;
    private double upperAbnormalRange;
    private double lowerAbnormalRange;
    private String normalRange = "";
    /** Message key saying why no reference range was applied, or null. */
    private String rangeNotAppliedReason;
    // Authored critical bounds, null when the range has none (OGC-1121).
    private Double lowerCritical;
    private Double higherCritical;
    private List<ComplianceEvaluation> complianceStatuses = Collections.emptyList();

    /**
     * OGC-1022 (R3, FR-L1) — NORMAL | ABNORMAL | CRITICAL | INVALID, computed
     * server-side from the patient-conditional ResultLimit for numeric results;
     * null when there is no value or no limit to judge against.
     */
    private String resultFlag;

    /**
     * OGC-1022 (R3) — display string for the critical bounds ("&lt; 50", "&gt;
     * 400", or "&lt; 50 or &gt; 400"); empty when no critical bounds are authored.
     */
    private String criticalRange = "";

    private int reportingDecimalPlaces = -1;

    private String expandedUncertainty;

    private String coverageFactor;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { LogbookResultsForm.LogbookResults.class })
    private String shadowResultValue;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { LogbookResultsForm.LogbookResults.class })
    private String resultValue;

    /**
     * The value exactly as stored, where {@link #resultValue} is the value as
     * reported.
     *
     * <p>
     * The two differ whenever reporting formats: a numeric result on a test
     * configured for no decimal places reports 23.7 as "23", and an alphanumeric
     * one reports only the part before its first bracket. An editor repopulated
     * from the reported value and saved back writes the reported form over the
     * stored one — a silent truncation of the patient's result, recorded in the
     * audit trail as the technician's own edit (OGC-1179). An editor needs the
     * value it is about to overwrite.
     */
    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { LogbookResultsForm.LogbookResults.class })
    private String rawResultValue;

    private String remarks;

    @ValidName(nameType = NameType.FULL_NAME)
    private String technician;

    private boolean reportable;
    private String patientName;

    private String patientId;

    @Pattern(regexp = ValidationHelper.ID_REGEX, groups = { LogbookResultsForm.LogbookResults.class })
    private String sampleItemId;

    private String patientInfo;
    private String noPatientReasonCode;
    private String noPatientReason;

    private String nationalId;
    private String unitsOfMeasure = "";

    // private String testSortNumber;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { LogbookResultsForm.LogbookResults.class })
    private String resultType;

    private ResultDisplayType resultDisplayType = ResultDisplayType.TEXT;
    private boolean isModified = false;

    // OGC-1417: the person entering the value has acknowledged it as critical,
    // or confirmed it although it lies outside the valid range
    private boolean criticalAcknowledged = false;
    private boolean invalidResultConfirmed = false;

    @Pattern(regexp = ValidationHelper.ID_REGEX, groups = { LogbookResultsForm.LogbookResults.class })
    private String analysisId;

    // OGC-1020 (FR-O2): epoch-millis snapshot of Analysis.lastupdated at load
    // time; round-tripped by the unified Results page so a save over a result
    // modified since load is rejected (409) instead of silently overwriting
    @Pattern(regexp = "^[0-9]*$", groups = { LogbookResultsForm.LogbookResults.class })
    private String analysisLastupdated;

    /**
     * OGC-1021 (R2, FR-B1/B2) — the specific instrument instance
     * (Analysis.analyzerId), distinct from the method. Loaded for display and
     * round-tripped on save; null means "not sent" (legacy pages), so an absent
     * field never clears a stored analyzer.
     */
    private String analyzerId;

    /**
     * OGC-1021 (R2, FR-J1) — visibility axis of the note carried in {@code note}:
     * "I" internal (default, legacy behavior) or "E" send-with-result.
     */
    private String noteVisibility;

    /**
     * OGC-1021 (R2, FR-J1) — context axis of the note carried in {@code note}:
     * "ENTRY" (default) or "MODIFICATION"; auto-set by the client's edit-state
     * machine, never user-chosen.
     */
    private String noteContext;

    /**
     * OGC-1026 (R7, FR-G1) / OGC-1021 (R2 FR-G) — clinical interpretation text
     * entered on the unified Results page. Persisted as an EXTERNAL note with
     * subject "Interpretation" so it reaches the patient report and the analysis
     * timeline without new schema.
     */
    private String interpretation;

    /**
     * OGC-1021 (R2, FR-D5) — dilution factor applied to a quantitative result. The
     * client stores the computed reported value (= measured × factor) in
     * {@code resultValue}; factor and measured value are captured in an internal
     * provenance note. Not persisted as a column (reuse-first: no new schema).
     */
    private String dilutionFactor;

    /** OGC-1021 (R2, FR-D5) — the raw measured value before dilution. */
    private String measuredValue;

    /**
     * OGC-1021 (R2, FR-J1) — this analysis's notes, structured so the panel can
     * render each with its context/visibility tags (pastNotes remains the legacy
     * flat string).
     */
    private List<AnalysisNote> analysisNotes;

    public static class AnalysisNote {
        private String text;
        private String noteType;
        private String subject;
        private String author;
        private String date;
        /** OGC-811 — null means analysis-level; set means scoped to one component. */
        private String testResultComponentId;

        public String getText() {
            return text;
        }

        public void setText(String text) {
            this.text = text;
        }

        public String getNoteType() {
            return noteType;
        }

        public void setNoteType(String noteType) {
            this.noteType = noteType;
        }

        public String getSubject() {
            return subject;
        }

        public void setSubject(String subject) {
            this.subject = subject;
        }

        public String getAuthor() {
            return author;
        }

        public void setAuthor(String author) {
            this.author = author;
        }

        public String getDate() {
            return date;
        }

        public void setDate(String date) {
            this.date = date;
        }

        public String getTestResultComponentId() {
            return testResultComponentId;
        }

        public void setTestResultComponentId(String testResultComponentId) {
            this.testResultComponentId = testResultComponentId;
        }
    }

    private String sampleItemExternalId;

    /**
     * Set when this row's analysis is anchored to a vector_pool rather than a
     * sample_item. The frontend uses it (along with {@link #vectorPoolMemberCount})
     * to cluster pool rows under a collapsible header.
     */
    private String vectorPoolId;

    /**
     * Number of organisms in the pool. Combined with the row's already-localized
     * {@code sampleType} on the frontend to render a label like "Pool of N
     * {animal}" via React Intl — server-side concatenation here would leak English
     * into non-English locales.
     */
    private Integer vectorPoolMemberCount;

    private String vectorPoolLabel;

    private String analysisStatusId;

    @Pattern(regexp = ValidationHelper.ID_REGEX, groups = { LogbookResultsForm.LogbookResults.class })
    private String resultId;

    private Result result;

    @Pattern(regexp = ValidationHelper.ID_REGEX, groups = { LogbookResultsForm.LogbookResults.class })
    private String technicianSignatureId;

    @Pattern(regexp = ValidationHelper.ID_REGEX, groups = { LogbookResultsForm.LogbookResults.class })
    private String resultLimitId;

    private List<IdValuePair> dictionaryResults;
    private List<IdValuePair> methods;
    private List<IdValuePair> referralOrganizations;
    private List<IdValuePair> referralReasons;
    private String remove = NO;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { LogbookResultsForm.LogbookResults.class })
    private String note;

    private String pastNotes;
    private boolean valid = true;
    private boolean normal = true;
    private boolean notIncludedInWorkplan = false;
    private boolean isUserChoiceReflex = false;
    private String siblingReflexKey;
    private String thisReflexKey;
    private boolean readOnly = false;
    private String microbiologyCaseId;
    private boolean referredOut = false;
    private boolean referralCanceled = false;

    // This is the workaround for the checkbox stickiness issue
    private boolean shadowReferredOut = false;
    private boolean shadowRejected = false;

    @Pattern(regexp = ValidationHelper.ID_REGEX, groups = { LogbookResultsForm.LogbookResults.class })
    private String referralId = "";

    @Pattern(regexp = ValidationHelper.ID_REGEX, groups = { LogbookResultsForm.LogbookResults.class })
    private String referralReasonId = "";

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { LogbookResultsForm.LogbookResults.class })
    private String multiSelectResultValues;

    private String initialSampleCondition;
    private String sampleType;
    private boolean failedValidation = false;
    private boolean nonconforming = false;
    private WaitingRun waitingRun;
    /**
     * OGC-1200 FR-D6, FR-D7: the run this row's result is recorded in, or its open
     * run of one.
     */
    private Long runId;
    /**
     * OGC-1200: the row's run of one is still open, so the row keeps its entry
     * tools.
     */
    private boolean runOfOneOpen;
    private String testSortOrder = null;
    private boolean isReflexGroup = false;
    private int reflexParentGroup = 0;
    private boolean isChildReflex = false;
    private boolean displayResultAsLog = false;
    private String qualifiedDictionaryId = null;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { LogbookResultsForm.LogbookResults.class })
    private String qualifiedResultValue = "";

    private String qualifiedResultId;
    private boolean hasQualifiedResult = false;
    private String nextVisitDate;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { LogbookResultsForm.LogbookResults.class })
    private String forceTechApproval;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { LogbookResultsForm.LogbookResults.class })
    private String forceTechApprovalNote;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { LogbookResultsForm.LogbookResults.class })
    private String reflexJSONResult;

    private boolean rejected = false;

    @Pattern(regexp = ValidationHelper.ID_REGEX, groups = { LogbookResultsForm.LogbookResults.class })
    private String rejectReasonId;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { LogbookResultsForm.LogbookResults.class })
    private String considerRejectReason;

    private boolean refer;

    private String defaultResultValue;

    private boolean isEqaSample = false;
    private String eqaPriority;

    /**
     * The row's scheme captures who ran the sample, so result entry shows the
     * Analyst column for it.
     */
    private boolean eqaPerAnalyst = false;

    /**
     * OGC-1015 FR-F3: the row's test requires the instrument used to be named
     * before its result is saved. Server-populated for rendering; the save checks
     * the test's policy itself.
     */
    private boolean instrumentRequired = false;

    /** The scheme the Analyst picker reads its eligible-analyst list from. */
    private String eqaSchemeId;

    /** The analyst chosen at result entry; round-trips back on save. */
    private String eqaAnalystId;

    // QC profile metadata (null on client samples). Sourced from
    // SampleItemQcProfile.
    private String qcType;
    private String parentSampleItemId;
    // Latest QcEvaluation result for display ("PASS" / "FAIL" / null).
    private String qcStatus;
    private String qcDetail;

    private ReferralItem referralItem;
    private ResultFileForm resultFile;

    public String getQcType() {
        return qcType;
    }

    public void setQcType(String qcType) {
        this.qcType = qcType;
    }

    public String getParentSampleItemId() {
        return parentSampleItemId;
    }

    public void setParentSampleItemId(String parentSampleItemId) {
        this.parentSampleItemId = parentSampleItemId;
    }

    public String getQcStatus() {
        return qcStatus;
    }

    public void setQcStatus(String qcStatus) {
        this.qcStatus = qcStatus;
    }

    public String getQcDetail() {
        return qcDetail;
    }

    public void setQcDetail(String qcDetail) {
        this.qcDetail = qcDetail;
    }

    public String getConsiderRejectReason() {
        return considerRejectReason;
    }

    public void setConsiderRejectReason(String considerRejectReason) {
        this.considerRejectReason = considerRejectReason;
    }

    public String getRejectReasonId() {
        return rejectReasonId;
    }

    public void setRejectReasonId(String rejectReasonId) {
        this.rejectReasonId = rejectReasonId;
    }

    public boolean isRejected() {
        return rejected;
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

    public void setRejected(boolean rejected) {
        this.rejected = rejected;
    }

    @Override
    public String getAccessionNumber() {
        return accessionNumber;
    }

    @Override
    public void setAccessionNumber(String accessionNumber) {
        this.accessionNumber = accessionNumber;
    }

    @Override
    public String getSequenceNumber() {
        return sequenceNumber;
    }

    @Override
    public void setSequenceNumber(String sequenceNumber) {
        this.sequenceNumber = sequenceNumber;
    }

    @Override
    public boolean isShowSampleDetails() {
        return showSampleDetails;
    }

    @Override
    public void setShowSampleDetails(boolean showSampleDetails) {
        this.showSampleDetails = showSampleDetails;
    }

    @Override
    public boolean getIsGroupSeparator() {
        return isGroupSeparator;
    }

    @Override
    public void setIsGroupSeparator(boolean isGroupSeparator) {
        this.isGroupSeparator = isGroupSeparator;
    }

    @Override
    public int getSampleGroupingNumber() {
        return sampleGroupingNumber;
    }

    @Override
    public void setSampleGroupingNumber(int sampleGroupingNumber) {
        this.sampleGroupingNumber = sampleGroupingNumber;
    }

    public String getTestKit1InventoryId() {
        return testKit1InventoryId;
    }

    public void setTestKit1InventoryId(String testKit1InventoryId) {
        this.testKit1InventoryId = testKit1InventoryId;
    }

    public void setModified(boolean isModified) {
        this.isModified = isModified;
    }

    public boolean isReferredOut() {
        return referredOut;
    }

    public void setReferredOut(boolean referredOut) {
        this.referredOut = referredOut;
    }

    public boolean isShadowReferredOut() {
        return shadowReferredOut;
    }

    public void setShadowReferredOut(boolean shadowReferredOut) {
        this.shadowReferredOut = shadowReferredOut;
    }

    public boolean isShadowRejected() {
        return shadowRejected;
    }

    public void setShadowRejected(boolean shadowRejected) {
        this.shadowRejected = shadowRejected;
    }

    public String getTechnicianSignatureId() {
        return technicianSignatureId;
    }

    public void setTechnicianSignatureId(String technicianId) {
        technicianSignatureId = technicianId;
    }

    public String getTestKitInventoryId() {
        return testKit1InventoryId;
    }

    public void setTestKitInventoryId(String testKit1) {
        testKit1InventoryId = testKit1;
    }

    public void setTestKitInactive(boolean testKitInactive) {
        this.testKitInactive = testKitInactive;
    }

    public boolean getTestKitInactive() {
        return testKitInactive;
    }

    public String getTestKitId() {
        return testKitId;
    }

    public void setTestKitId(String testKitId) {
        this.testKitId = testKitId;
    }

    public String getResultDisplayType() {
        return resultDisplayType.toString();
    }

    @JsonIgnore()
    public ResultDisplayType getRawResultDisplayType() {
        return resultDisplayType;
    }

    public void setResultDisplayType(ResultDisplayType resultType) {
        resultDisplayType = resultType;
    }

    @JsonIgnore()
    public ResultDisplayType getEnumResultType() {
        return resultDisplayType;
    }

    public String getUnitsOfMeasure() {
        return unitsOfMeasure;
    }

    public void setUnitsOfMeasure(String unitsOfMeasure) {
        this.unitsOfMeasure = unitsOfMeasure;
    }

    public double getUpperNormalRange() {
        return upperNormalRange;
    }

    public void setUpperNormalRange(double upperNormalRange) {
        this.upperNormalRange = upperNormalRange;
    }

    public double getLowerNormalRange() {
        return lowerNormalRange;
    }

    public void setLowerNormalRange(double lowerNormalRange) {
        this.lowerNormalRange = lowerNormalRange;
    }

    public double getUpperAbnormalRange() {
        return upperAbnormalRange;
    }

    public void setUpperAbnormalRange(double upperAbnormalRange) {
        this.upperAbnormalRange = upperAbnormalRange;
    }

    public double getLowerAbnormalRange() {
        return lowerAbnormalRange;
    }

    public void setLowerAbnormalRange(double lowerAbnormalRange) {
        this.lowerAbnormalRange = lowerAbnormalRange;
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

    public List<ComplianceEvaluation> getComplianceStatuses() {
        return complianceStatuses;
    }

    public void setComplianceStatuses(List<ComplianceEvaluation> complianceStatuses) {
        this.complianceStatuses = complianceStatuses != null ? complianceStatuses : Collections.emptyList();
    }

    public String getReportable() {
        return reportable ? IActionConstants.YES : IActionConstants.NO;
    }

    @JsonDeserialize(using = YesNoBooleanDeserializer.class)
    public void setReportable(boolean reportable) {
        this.reportable = reportable;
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

    public void setTestMethod(String testMethod) {
        this.testMethod = testMethod;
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

    public String getRemove() {
        return remove;
    }

    public void setRemove(String remove) {
        this.remove = remove;
    }

    @JsonIgnore()
    public boolean isRemoved() {
        return NO.equals(remove);
    }

    /*
     * public void setTestSortNumber(String testSortNumber) { this.testSortNumber =
     * testSortNumber; } public String getTestSortNumber() { return testSortNumber;
     * }
     */ public String getSampleSource() {
        return sampleSource;
    }

    public void setSampleSource(String sampleSource) {
        this.sampleSource = sampleSource;
    }

    public String getTestDate() {
        return testDate;
    }

    public void setTestDate(String testDate) {
        this.testDate = testDate;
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

    public String getTestMethod() {
        return testMethod;
    }

    public void setTestMethod(Method method) {
        testMethod = method == Method.AUTO ? "Auto" : "Manual";
    }

    @Override
    public String getTestName() {
        return testName;
    }

    public void setTestName(String testName) {
        this.testName = testName;
    }

    public String getTestId() {
        return testId;
    }

    public void setTestId(String testId) {
        this.testId = testId;
    }

    public String getTestResultComponentId() {
        return testResultComponentId;
    }

    public void setTestResultComponentId(String testResultComponentId) {
        this.testResultComponentId = testResultComponentId;
    }

    public String getResultValue() {
        return resultValue;
    }

    public void setResultValue(String results) {
        resultValue = results;
        setShadowResultValue(results);
    }

    public String getResultValueLog() {
        try {
            DecimalFormat df = new DecimalFormat("###.##");
            double val = Double.parseDouble(StringUtil.normalizeScientificNotation(this.resultValue));
            return df.format(Math.log10(val));
        } catch (Exception e) {
            return "--";
        }
    }

    public String getRawResultValue() {
        return rawResultValue;
    }

    public void setRawResultValue(String rawResultValue) {
        this.rawResultValue = rawResultValue;
    }

    public String getShadowResultValue() {
        return shadowResultValue;
    }

    public void setShadowResultValue(String shadowResultValue) {
        this.shadowResultValue = shadowResultValue;
    }

    public String getResultType() {
        return resultType;
    }

    public void setResultType(String resultType) {
        this.resultType = resultType;
    }

    public String getRemarks() {
        return remarks;
    }

    public void setRemarks(String remarks) {
        this.remarks = remarks;
    }

    public String getTechnician() {
        return technician;
    }

    public void setTechnician(String technicien) {
        technician = technicien;
    }

    public void setIsModified(boolean isModified) {
        this.isModified = isModified;
    }

    public boolean getIsModified() {
        return isModified;
    }

    public String getAnalysisId() {
        return analysisId;
    }

    public void setAnalysisId(String analysisId) {
        this.analysisId = analysisId;
    }

    public String getAnalysisLastupdated() {
        return analysisLastupdated;
    }

    public void setAnalysisLastupdated(String analysisLastupdated) {
        this.analysisLastupdated = analysisLastupdated;
    }

    public String getSampleItemExternalId() {
        return sampleItemExternalId;
    }

    public void setSampleItemExternalId(String sampleItemExternalId) {
        this.sampleItemExternalId = sampleItemExternalId;
    }

    public String getVectorPoolId() {
        return vectorPoolId;
    }

    public void setVectorPoolId(String vectorPoolId) {
        this.vectorPoolId = vectorPoolId;
    }

    public Integer getVectorPoolMemberCount() {
        return vectorPoolMemberCount;
    }

    public void setVectorPoolMemberCount(Integer vectorPoolMemberCount) {
        this.vectorPoolMemberCount = vectorPoolMemberCount;
    }

    public String getVectorPoolLabel() {
        return vectorPoolLabel;
    }

    public void setVectorPoolLabel(String vectorPoolLabel) {
        this.vectorPoolLabel = vectorPoolLabel;
    }

    public void setAnalysisStatusId(String analysisStatusId) {
        this.analysisStatusId = analysisStatusId;
    }

    public String getAnalysisStatusId() {
        return analysisStatusId;
    }

    public String getResultId() {
        return resultId;
    }

    public void setResultId(String resultId) {
        this.resultId = resultId;
    }

    public void setDictionaryResults(List<IdValuePair> dictonaryResults) {
        dictionaryResults = dictonaryResults;
    }

    public List<IdValuePair> getDictionaryResults() {
        return dictionaryResults == null ? new ArrayList<>() : dictionaryResults;
    }

    public void setMethods(List<IdValuePair> methods) {
        this.methods = methods;
    }

    public List<IdValuePair> getMethods() {
        return methods == null ? new ArrayList<>() : methods;
    }

    public String getResultLimitId() {
        return resultLimitId;
    }

    public void setResultLimitId(String resultLimitId) {
        this.resultLimitId = resultLimitId;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public void setAnalysisMethod(String analysisMethod) {
        this.analysisMethod = analysisMethod;
    }

    public String getAnalysisMethod() {
        return analysisMethod;
    }

    public void setValid(boolean valid) {
        this.valid = valid;
    }

    public boolean isValid() {
        return valid;
    }

    public void setNotIncludedInWorkplan(boolean include) {
        notIncludedInWorkplan = include;
    }

    public boolean isNotIncludedInWorkplan() {
        return notIncludedInWorkplan;
    }

    public void setReceivedDate(String receivedDate) {
        this.receivedDate = receivedDate;
    }

    public String getReceivedDate() {
        return receivedDate;
    }

    public void setResult(Result result) {
        setResultId(result == null ? "" : result.getId());
        this.result = result;
    }

    public Result getResult() {
        return result;
    }

    public void setUserChoiceReflex(boolean isUserChoiceReflex) {
        this.isUserChoiceReflex = isUserChoiceReflex;
    }

    public boolean isUserChoiceReflex() {
        return isUserChoiceReflex;
    }

    public void setSiblingReflexKey(String siblingReflexKey) {
        this.siblingReflexKey = siblingReflexKey;
    }

    public String getSiblingReflexKey() {
        return siblingReflexKey;
    }

    public void setThisReflexKey(String thisReflexKey) {
        this.thisReflexKey = thisReflexKey;
    }

    public String getThisReflexKey() {
        return thisReflexKey;
    }

    public void setReadOnly(boolean readOnly) {
        this.readOnly = readOnly;
    }

    public boolean isReadOnly() {
        return readOnly;
    }

    public String getMicrobiologyCaseId() {
        return microbiologyCaseId;
    }

    public void setMicrobiologyCaseId(String microbiologyCaseId) {
        this.microbiologyCaseId = microbiologyCaseId;
    }

    public void setReferralId(String referralId) {
        this.referralId = referralId;
    }

    public String getReferralId() {
        return referralId;
    }

    public void setReferralReasonId(String referralReasonId) {
        this.referralReasonId = referralReasonId;
    }

    public String getReferralReasonId() {
        return referralReasonId;
    }

    public void setReferralCanceled(boolean referralCanceled) {
        this.referralCanceled = referralCanceled;
    }

    public boolean isReferralCanceled() {
        return referralCanceled;
    }

    public void setMultiSelectResultValues(String newMultiSelectResults) {
        multiSelectResultValues = newMultiSelectResults;
    }

    public String getMultiSelectResultValues() {
        return multiSelectResultValues;
    }

    public void setInitialSampleCondition(String initialSampleCondition) {
        this.initialSampleCondition = initialSampleCondition;
    }

    public String getInitialSampleCondition() {
        return initialSampleCondition;
    }

    public void setSampleType(String sampleType) {
        this.sampleType = sampleType;
    }

    public String getSampleType() {
        return sampleType;
    }

    public void setFailedValidation(boolean failedValidation) {
        this.failedValidation = failedValidation;
    }

    public boolean isFailedValidation() {
        return failedValidation;
    }

    public void setPastNotes(String pastNotes) {
        this.pastNotes = pastNotes;
    }

    public String getPastNotes() {
        return pastNotes;
    }

    @Override
    public String getSequenceAccessionNumber() {
        return getAccessionNumber() + "-" + getSequenceNumber();
    }

    @Override
    public String getTestSortOrder() {
        return testSortOrder;
    }

    public void setTestSortOrder(String testSortOrder) {
        this.testSortOrder = testSortOrder;
    }

    public int getReflexParentGroup() {
        return reflexParentGroup;
    }

    public void setReflexParentGroup(int reflexParentGroup) {
        this.reflexParentGroup = reflexParentGroup;
    }

    public boolean isChildReflex() {
        return isChildReflex;
    }

    public void setChildReflex(boolean isChildReflex) {
        this.isChildReflex = isChildReflex;
    }

    public boolean isReflexGroup() {
        return isReflexGroup;
    }

    public void setReflexGroup(boolean isReflexGroup) {
        this.isReflexGroup = isReflexGroup;
    }

    public boolean isNormal() {
        return normal;
    }

    public void setNormal(boolean normal) {
        this.normal = normal;
    }

    public String getResultFlag() {
        return resultFlag;
    }

    public void setResultFlag(String resultFlag) {
        this.resultFlag = resultFlag;
    }

    public String getCriticalRange() {
        return criticalRange;
    }

    public void setCriticalRange(String criticalRange) {
        this.criticalRange = criticalRange;
    }

    public boolean isDisplayResultAsLog() {
        return displayResultAsLog;
    }

    public void setDisplayResultAsLog(boolean displayResultAsLog) {
        this.displayResultAsLog = displayResultAsLog;
    }

    public boolean isNonconforming() {
        return nonconforming;
    }

    /**
     * OGC-1200 FR-D3: the run an analyzer value for this pending test is waiting
     * in. Set by the server when the worklist loads; never read from a request.
     */
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    public WaitingRun getWaitingRun() {
        return waitingRun;
    }

    public void setWaitingRun(WaitingRun waitingRun) {
        this.waitingRun = waitingRun;
    }

    public Long getRunId() {
        return runId;
    }

    public void setRunId(Long runId) {
        this.runId = runId;
    }

    public boolean isRunOfOneOpen() {
        return runOfOneOpen;
    }

    public void setRunOfOneOpen(boolean runOfOneOpen) {
        this.runOfOneOpen = runOfOneOpen;
    }

    public void setNonconforming(boolean nonconforming) {
        this.nonconforming = nonconforming;
    }

    public boolean isEqaSample() {
        return isEqaSample;
    }

    public void setEqaSample(boolean eqaSample) {
        this.isEqaSample = eqaSample;
    }

    public String getEqaPriority() {
        return eqaPriority;
    }

    public void setEqaPriority(String eqaPriority) {
        this.eqaPriority = eqaPriority;
    }

    public boolean getEqaPerAnalyst() {
        return eqaPerAnalyst;
    }

    public void setEqaPerAnalyst(boolean eqaPerAnalyst) {
        this.eqaPerAnalyst = eqaPerAnalyst;
    }

    public boolean getInstrumentRequired() {
        return instrumentRequired;
    }

    public void setInstrumentRequired(boolean instrumentRequired) {
        this.instrumentRequired = instrumentRequired;
    }

    public String getEqaSchemeId() {
        return eqaSchemeId;
    }

    public void setEqaSchemeId(String eqaSchemeId) {
        this.eqaSchemeId = eqaSchemeId;
    }

    public String getEqaAnalystId() {
        return eqaAnalystId;
    }

    public void setEqaAnalystId(String eqaAnalystId) {
        this.eqaAnalystId = eqaAnalystId;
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

    public String getQualifiedResultId() {
        return qualifiedResultId;
    }

    public boolean isHasQualifiedResult() {
        return hasQualifiedResult;
    }

    public void setHasQualifiedResult(boolean hasQualifiedResult) {
        this.hasQualifiedResult = hasQualifiedResult;
    }

    public void setQualifiedResultId(String qualifiedResultId) {
        this.qualifiedResultId = qualifiedResultId;
    }

    public String getNextVisitDate() {
        return nextVisitDate;
    }

    /** Stored as an ISO date (OGC-1669); shown in the site's date format. */
    public void setNextVisitDate(String nextVisitDate) {
        this.nextVisitDate = IsoDateNormalizer.toDisplayFormat(nextVisitDate);
    }

    public String getForceTechApproval() {
        return forceTechApproval;
    }

    public void setForceTechApproval(String forceTechApproval) {
        this.forceTechApproval = forceTechApproval;
    }

    public String getForceTechApprovalNote() {
        return forceTechApprovalNote;
    }

    public void setForceTechApprovalNote(String forceTechApprovalNote) {
        this.forceTechApprovalNote = forceTechApprovalNote;
    }

    public String getReflexJSONResult() {
        return reflexJSONResult;
    }

    public void setReflexJSONResult(String reflexJSONResult) {
        this.reflexJSONResult = reflexJSONResult;
    }

    public String getNormalRange() {
        return normalRange;
    }

    public void setNormalRange(String normalRange) {
        this.normalRange = normalRange;
    }

    public int getReportingDecimalPlaces() {
        return reportingDecimalPlaces;
    }

    public void setReportingDecimalPlaces(int reportingDecimalPlaces) {
        this.reportingDecimalPlaces = reportingDecimalPlaces;
    }

    public String getExpandedUncertainty() {
        return expandedUncertainty;
    }

    public void setExpandedUncertainty(String expandedUncertainty) {
        this.expandedUncertainty = expandedUncertainty;
    }

    public String getCoverageFactor() {
        return coverageFactor;
    }

    public void setCoverageFactor(String coverageFactor) {
        this.coverageFactor = coverageFactor;
    }

    public boolean isServingAsTestGroupIdentifier() {
        return isServingAsTestGroupIdentifier;
    }

    public void setServingAsTestGroupIdentifier(boolean isServingAsTestGroupIdentifier) {
        this.isServingAsTestGroupIdentifier = isServingAsTestGroupIdentifier;
    }

    public String getNationalId() {
        return nationalId;
    }

    public void setNationalId(String nationalId) {
        this.nationalId = nationalId;
    }

    public boolean isRefer() {
        return refer;
    }

    public void setRefer(boolean refer) {
        this.refer = refer;
    }

    public String getDefaultResultValue() {
        return defaultResultValue;
    }

    public void setDefaultResultValue(String defaultResultValue) {
        this.defaultResultValue = defaultResultValue;
    }

    public ReferralItem getReferralItem() {
        return referralItem;
    }

    public void setReferralItem(ReferralItem referralItem) {
        this.referralItem = referralItem;
    }

    public String getPatientId() {
        return patientId;
    }

    public void setPatientId(String patientId) {
        this.patientId = patientId;
    }

    public String getSampleItemId() {
        return sampleItemId;
    }

    public void setSampleItemId(String sampleItemId) {
        this.sampleItemId = sampleItemId;
    }

    public ResultFileForm getResultFile() {
        return resultFile;
    }

    public void setResultFile(ResultFileForm resultFile) {
        this.resultFile = resultFile;
    }

    public static class ResultFileForm extends ResultFile {
        private static final long serialVersionUID = 3142138533368581327L;

        private String base64Content;

        public String getBase64Content() {
            return base64Content;
        }

        public void setBase64Content(String base64Content) {
            this.base64Content = base64Content;
            if (base64Content != null && base64Content.contains(";base64,")) {
                String[] contentInfo = base64Content.split(";base64,", 2);
                setFileType(contentInfo[0]);
                setContent(Base64.getDecoder().decode(contentInfo[1]));

            }
        }

    }

    public String getAnalyzerId() {
        return analyzerId;
    }

    public void setAnalyzerId(String analyzerId) {
        this.analyzerId = analyzerId;
    }

    public String getNoteVisibility() {
        return noteVisibility;
    }

    public void setNoteVisibility(String noteVisibility) {
        this.noteVisibility = noteVisibility;
    }

    public String getNoteContext() {
        return noteContext;
    }

    public void setNoteContext(String noteContext) {
        this.noteContext = noteContext;
    }

    public String getInterpretation() {
        return interpretation;
    }

    public void setInterpretation(String interpretation) {
        this.interpretation = interpretation;
    }

    public String getDilutionFactor() {
        return dilutionFactor;
    }

    public void setDilutionFactor(String dilutionFactor) {
        this.dilutionFactor = dilutionFactor;
    }

    public String getMeasuredValue() {
        return measuredValue;
    }

    public void setMeasuredValue(String measuredValue) {
        this.measuredValue = measuredValue;
    }

    public List<AnalysisNote> getAnalysisNotes() {
        return analysisNotes;
    }

    public void setAnalysisNotes(List<AnalysisNote> analysisNotes) {
        this.analysisNotes = analysisNotes;
    }

    public String getRangeNotAppliedReason() {
        return rangeNotAppliedReason;
    }

    public void setRangeNotAppliedReason(String rangeNotAppliedReason) {
        this.rangeNotAppliedReason = rangeNotAppliedReason;
    }
}
