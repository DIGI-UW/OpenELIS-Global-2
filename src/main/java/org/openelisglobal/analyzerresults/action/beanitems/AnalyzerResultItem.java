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
package org.openelisglobal.analyzerresults.action.beanitems;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Pattern;
import java.io.Serializable;
import java.sql.Timestamp;
import java.util.List;
import org.openelisglobal.analyzerresults.service.AnalyzerResultPlacement;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.common.validator.ValidationHelper;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.result.form.AnalyzerResultsForm;
import org.openelisglobal.validation.annotations.SafeHtml;
import org.openelisglobal.validation.annotations.ValidDate;

public class AnalyzerResultItem implements Serializable {
    static final long serialVersionUID = 1L;

    private String id;
    private String analyzerId;
    private String analysisId;
    // OGC-1417: the reviewer who retyped the value has acknowledged it as
    // critical, or confirmed it although it lies outside the valid range
    private boolean criticalAcknowledged = false;
    private boolean invalidResultConfirmed = false;
    private String units;
    private String testName;

    // TODO move all accession number to the same format so they can be validated
    // properly
    // @ValidAccessionNumber(groups = { AnalyzerResultsForm.AnalyzerResuts.class })
    @Pattern(regexp = "^[0-9a-zA-Z_ -:]*$", groups = { AnalyzerResultsForm.AnalyzerResuts.class })
    private String accessionNumber;
    private String instrumentSpecimenId;
    private String chosenAnalysisId;
    private String redirectAccession;
    private String instrumentPatientId;
    private String instrumentPatientName;
    private String redirectReason;
    private AnalyzerResultPlacement placement;
    private String deliveryReceiptId;
    private Long runId;
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private Long heldRunId;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { AnalyzerResultsForm.AnalyzerResuts.class })
    private String result;

    private boolean isControl = false;

    private boolean isAccepted = false;

    private boolean isRejected = false;

    private boolean isDeleted = false;

    private boolean isManual = false;

    private String errorMessage;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { AnalyzerResultsForm.AnalyzerResuts.class })
    private String note;

    private String statusId;
    private String sampleId;

    @Pattern(regexp = ValidationHelper.ID_REGEX, groups = { AnalyzerResultsForm.AnalyzerResuts.class })
    private String testId;

    // OGC-1129 — the resolved result component (test_result_component.id); null =
    // PRIMARY. Carried from the staged AnalyzerResults row through to accept.
    private String componentId;
    private String componentLabel;

    // OGC-1145 FR-8 — the sample type the reviewer chose for a specimen-ambiguous
    // row (test runs on several sample types, message carried no specimen).
    @Pattern(regexp = ValidationHelper.ID_REGEX, groups = { AnalyzerResultsForm.AnalyzerResuts.class })
    private String typeOfSampleId;

    // Display-only: the candidate sample types offered by the review page's
    // chooser when the row is specimen-ambiguous; never bound from the request.
    private List<IdValuePair> sampleTypeOptions;

    @ValidDate(groups = { AnalyzerResultsForm.AnalyzerResuts.class })
    private String completeDate;
    private Timestamp completedAt;

    private boolean isPositive = false;
    private String duplicateAnalyzerResultId;
    private boolean isHighlighted = false;
    private Timestamp lastUpdated;

    private int sampleGroupingNumber = 0;

    private boolean groupIsReadOnly = false;

    private boolean readOnly = false;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { AnalyzerResultsForm.AnalyzerResuts.class })
    private String testResultType = "N";

    private boolean userChoiceReflex;
    private boolean userChoicePending;
    private String siblingReflexKey;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE, groups = { AnalyzerResultsForm.AnalyzerResuts.class })
    private String reflexSelectionId;

    private String selectionOneText = "";
    private String selectionOneValue = "";
    private String selectionTwoText = "";
    private String selectionTwoValue = "";
    private boolean nonconforming = false;
    private String reportingDecimalPlaces = "";
    private String importIssueReason;
    private String sourceProfileId;
    private Integer sourceProfileRevision;
    private String sourceProtocol;
    private String sourceTransport;
    private String rawTestCode;
    private String rawSubIdentity;
    private String rawResultValue;

    private String instrumentNote;
    private String instrumentFlags;
    /**
     * The warnings the instrument raised about the sample, read from the staged
     * row.
     */
    private String instrumentSampleFlags;
    /** A later reading of the test with another value than the ones before it. */
    private boolean differentReading;
    private String assayName;
    /**
     * A probe or cycle reading the instrument sent with an assay's result, not a
     * result of the sample.
     */
    private boolean instrumentReading;
    private String assayVersion;
    private String instrumentOperator;

    public String getReportingDecimalPlaces() {
        return reportingDecimalPlaces;
    }

    public void setReportingDecimalPlaces(String reportingDecimalPlaces) {
        this.reportingDecimalPlaces = reportingDecimalPlaces;
    }

    private List<Dictionary> dictionaryResultList;

    public AnalyzerResultItem() {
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

    public void setAnalyzerId(String analyzerId) {
        this.analyzerId = analyzerId;
    }

    public String getAnalyzerId() {
        return analyzerId;
    }

    public void setAnalysisId(String analysisId) {
        this.analysisId = analysisId;
    }

    public String getAnalysisId() {
        return analysisId;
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

    /** The specimen ID the instrument reported: an accession or a tube ID. */
    public String getInstrumentSpecimenId() {
        return instrumentSpecimenId;
    }

    public void setInstrumentSpecimenId(String instrumentSpecimenId) {
        this.instrumentSpecimenId = instrumentSpecimenId;
    }

    /**
     * Where this result would land and why; computed by the server, never read from
     * a request.
     */
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    public AnalyzerResultPlacement getPlacement() {
        return placement;
    }

    public void setPlacement(AnalyzerResultPlacement placement) {
        this.placement = placement;
    }

    /** The accepted delivery this result arrived in; its bundle is viewable. */
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    public String getDeliveryReceiptId() {
        return deliveryReceiptId;
    }

    public void setDeliveryReceiptId(String deliveryReceiptId) {
        this.deliveryReceiptId = deliveryReceiptId;
    }

    /**
     * OGC-1200: the run the value arrived in, restored from the staged row; never
     * read from a request.
     */
    @JsonIgnore
    public Long getRunId() {
        return runId;
    }

    @JsonIgnore
    public void setRunId(Long runId) {
        this.runId = runId;
    }

    /**
     * OGC-1200 FR-C4: the run that holds this value because a control for its test
     * failed there; shown, never read from a request.
     */
    public Long getHeldRunId() {
        return heldRunId;
    }

    public void setHeldRunId(Long heldRunId) {
        this.heldRunId = heldRunId;
    }

    /**
     * The patient the instrument reported, restored from the staged row; never read
     * from a request.
     */
    @JsonIgnore
    public String getInstrumentPatientId() {
        return instrumentPatientId;
    }

    @JsonIgnore
    public void setInstrumentPatientId(String instrumentPatientId) {
        this.instrumentPatientId = instrumentPatientId;
    }

    @JsonIgnore
    public String getInstrumentPatientName() {
        return instrumentPatientName;
    }

    @JsonIgnore
    public void setInstrumentPatientName(String instrumentPatientName) {
        this.instrumentPatientName = instrumentPatientName;
    }

    /** An existing order the reviewer placed this grouping's results on instead. */
    public String getRedirectAccession() {
        return redirectAccession;
    }

    public void setRedirectAccession(String redirectAccession) {
        this.redirectAccession = redirectAccession;
    }

    /**
     * Why the reviewer overrode the instrument's specimen ID; required with a
     * redirect.
     */
    public String getRedirectReason() {
        return redirectReason;
    }

    public void setRedirectReason(String redirectReason) {
        this.redirectReason = redirectReason;
    }

    /** The analysis the reviewer chose when several matched. */
    public String getChosenAnalysisId() {
        return chosenAnalysisId;
    }

    public void setChosenAnalysisId(String chosenAnalysisId) {
        this.chosenAnalysisId = chosenAnalysisId;
    }

    public void setResult(String result) {
        this.result = result;
    }

    public String getResult() {
        return result;
    }

    public void setIsControl(boolean isControl) {
        this.isControl = isControl;
    }

    public boolean getIsControl() {
        return isControl;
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

    public void setComponentId(String componentId) {
        this.componentId = componentId;
    }

    public String getComponentLabel() {
        return componentLabel;
    }

    public void setComponentLabel(String componentLabel) {
        this.componentLabel = componentLabel;
    }

    public String getComponentId() {
        return componentId;
    }

    public String getTypeOfSampleId() {
        return typeOfSampleId;
    }

    public void setTypeOfSampleId(String typeOfSampleId) {
        this.typeOfSampleId = typeOfSampleId;
    }

    public List<IdValuePair> getSampleTypeOptions() {
        return sampleTypeOptions;
    }

    public void setSampleTypeOptions(List<IdValuePair> sampleTypeOptions) {
        this.sampleTypeOptions = sampleTypeOptions;
    }

    public void setCompleteDate(String completeDate) {
        this.completeDate = completeDate;
    }

    public String getCompleteDate() {
        return completeDate;
    }

    @JsonIgnore
    public Timestamp getCompletedAt() {
        return completedAt;
    }

    @JsonIgnore
    public void setCompletedAt(Timestamp completedAt) {
        this.completedAt = completedAt;
    }

    public void setPositive(boolean isPositive) {
        this.isPositive = isPositive;
    }

    public boolean getPositive() {
        return isPositive;
    }

    public void setDuplicateAnalyzerResultId(String duplicateAnalyzerResultId) {
        this.duplicateAnalyzerResultId = duplicateAnalyzerResultId;
    }

    public String getDuplicateAnalyzerResultId() {
        return duplicateAnalyzerResultId;
    }

    public void setIsHighlighted(boolean isHighlighted) {
        this.isHighlighted = isHighlighted;
    }

    public boolean getIsHighlighted() {
        return isHighlighted && readOnly;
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

    public void setManual(boolean isManual) {
        this.isManual = isManual;
    }

    public boolean getManual() {
        return isManual;
    }

    public void setGroupIsReadOnly(boolean groupIsReadOnly) {
        this.groupIsReadOnly = groupIsReadOnly;
    }

    public boolean isGroupIsReadOnly() {
        return groupIsReadOnly;
    }

    public void setReadOnly(boolean readOnly) {
        this.readOnly = readOnly;
    }

    public boolean isReadOnly() {
        return readOnly;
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

    public void setTestResultType(String testResultType) {
        this.testResultType = testResultType;
    }

    public String getTestResultType() {
        return testResultType;
    }

    public void setDictionaryResultList(List<Dictionary> dictionaryResultList) {
        this.dictionaryResultList = dictionaryResultList;
    }

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    public List<Dictionary> getDictionaryResultList() {
        return dictionaryResultList;
    }

    public boolean isUserChoiceReflex() {
        return userChoiceReflex;
    }

    public void setUserChoiceReflex(boolean userChoiceReflex) {
        this.userChoiceReflex = userChoiceReflex;
    }

    public String getSiblingReflexKey() {
        return siblingReflexKey;
    }

    public void setSiblingReflexKey(String siblingReflexKey) {
        this.siblingReflexKey = siblingReflexKey;
    }

    public String getReflexSelectionId() {
        return reflexSelectionId;
    }

    public void setReflexSelectionId(String reflexSelectionId) {
        this.reflexSelectionId = reflexSelectionId;
    }

    public String getSelectionOneText() {
        return selectionOneText;
    }

    public void setSelectionOneText(String selectionOneText) {
        this.selectionOneText = selectionOneText;
    }

    public String getSelectionOneValue() {
        return selectionOneValue;
    }

    public void setSelectionOneValue(String selectionOneValue) {
        this.selectionOneValue = selectionOneValue;
    }

    public String getSelectionTwoText() {
        return selectionTwoText;
    }

    public void setSelectionTwoText(String selectionTwoText) {
        this.selectionTwoText = selectionTwoText;
    }

    public String getSelectionTwoValue() {
        return selectionTwoValue;
    }

    public void setSelectionTwoValue(String selectionTwoValue) {
        this.selectionTwoValue = selectionTwoValue;
    }

    public boolean isUserChoicePending() {
        return userChoicePending;
    }

    public void setUserChoicePending(boolean userChoicePending) {
        this.userChoicePending = userChoicePending;
    }

    public boolean getIsDeleted() {
        return isDeleted;
    }

    public void setIsDeleted(boolean isDeleted) {
        this.isDeleted = isDeleted;
    }

    public boolean isNonconforming() {
        return nonconforming;
    }

    public void setNonconforming(boolean nonconforming) {
        this.nonconforming = nonconforming;
    }

    public String getImportIssueReason() {
        return importIssueReason;
    }

    public void setImportIssueReason(String importIssueReason) {
        this.importIssueReason = importIssueReason;
    }

    public String getSourceProfileId() {
        return sourceProfileId;
    }

    public void setSourceProfileId(String sourceProfileId) {
        this.sourceProfileId = sourceProfileId;
    }

    public Integer getSourceProfileRevision() {
        return sourceProfileRevision;
    }

    public void setSourceProfileRevision(Integer sourceProfileRevision) {
        this.sourceProfileRevision = sourceProfileRevision;
    }

    public String getSourceProtocol() {
        return sourceProtocol;
    }

    public void setSourceProtocol(String sourceProtocol) {
        this.sourceProtocol = sourceProtocol;
    }

    public String getSourceTransport() {
        return sourceTransport;
    }

    public void setSourceTransport(String sourceTransport) {
        this.sourceTransport = sourceTransport;
    }

    public String getRawSubIdentity() {
        return rawSubIdentity;
    }

    public void setRawSubIdentity(String rawSubIdentity) {
        this.rawSubIdentity = rawSubIdentity;
    }

    public String getRawTestCode() {
        return rawTestCode;
    }

    public void setRawTestCode(String rawTestCode) {
        this.rawTestCode = rawTestCode;
    }

    public String getRawResultValue() {
        return rawResultValue;
    }

    public void setRawResultValue(String rawResultValue) {
        this.rawResultValue = rawResultValue;
    }

    public String getInstrumentFlags() {
        return instrumentFlags;
    }

    public void setInstrumentFlags(String instrumentFlags) {
        this.instrumentFlags = instrumentFlags;
    }

    public String getInstrumentSampleFlags() {
        return instrumentSampleFlags;
    }

    public void setInstrumentSampleFlags(String instrumentSampleFlags) {
        this.instrumentSampleFlags = instrumentSampleFlags;
    }

    public boolean isDifferentReading() {
        return differentReading;
    }

    public void setDifferentReading(boolean differentReading) {
        this.differentReading = differentReading;
    }

    public String getAssayName() {
        return assayName;
    }

    public void setAssayName(String assayName) {
        this.assayName = assayName;
    }

    public boolean isInstrumentReading() {
        return instrumentReading;
    }

    public void setInstrumentReading(boolean instrumentReading) {
        this.instrumentReading = instrumentReading;
    }

    public String getAssayVersion() {
        return assayVersion;
    }

    public void setAssayVersion(String assayVersion) {
        this.assayVersion = assayVersion;
    }

    public String getInstrumentOperator() {
        return instrumentOperator;
    }

    public void setInstrumentOperator(String instrumentOperator) {
        this.instrumentOperator = instrumentOperator;
    }

    public String getInstrumentNote() {
        return instrumentNote;
    }

    public void setInstrumentNote(String instrumentNote) {
        this.instrumentNote = instrumentNote;
    }
}
