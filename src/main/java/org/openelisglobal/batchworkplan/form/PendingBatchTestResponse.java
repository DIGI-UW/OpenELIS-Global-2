package org.openelisglobal.batchworkplan.form;

public class PendingBatchTestResponse {

    private String analysisId;
    private String accessionNumber;
    private String sampleId;
    private String sampleItemId;
    private String receivedDate;
    private String testId;
    private String testName;
    private String testSectionId;
    private String testSectionName;
    private String methodId;
    private String methodName;
    private String sampleType;
    private String statusId;
    private String statusName;
    private String groupKey;
    private boolean nonconforming;
    private String patientName;
    private String priority;
    private String panelId;
    private String panelName;
    private String orderDate;
    private String orderDateForDisplay;
    private String subjectNumber;
    private String nextVisitDate;
    private boolean eqaSample;
    private String eqaPriority;

    public String getAnalysisId() {
        return analysisId;
    }

    public void setAnalysisId(String analysisId) {
        this.analysisId = analysisId;
    }

    public String getAccessionNumber() {
        return accessionNumber;
    }

    public void setAccessionNumber(String accessionNumber) {
        this.accessionNumber = accessionNumber;
    }

    public String getSampleId() {
        return sampleId;
    }

    public void setSampleId(String sampleId) {
        this.sampleId = sampleId;
    }

    public String getSampleItemId() {
        return sampleItemId;
    }

    public void setSampleItemId(String sampleItemId) {
        this.sampleItemId = sampleItemId;
    }

    public String getReceivedDate() {
        return receivedDate;
    }

    public void setReceivedDate(String receivedDate) {
        this.receivedDate = receivedDate;
    }

    public String getTestId() {
        return testId;
    }

    public void setTestId(String testId) {
        this.testId = testId;
    }

    public String getTestName() {
        return testName;
    }

    public void setTestName(String testName) {
        this.testName = testName;
    }

    public String getTestSectionId() {
        return testSectionId;
    }

    public void setTestSectionId(String testSectionId) {
        this.testSectionId = testSectionId;
    }

    public String getTestSectionName() {
        return testSectionName;
    }

    public void setTestSectionName(String testSectionName) {
        this.testSectionName = testSectionName;
    }

    public String getMethodId() {
        return methodId;
    }

    public void setMethodId(String methodId) {
        this.methodId = methodId;
    }

    public String getMethodName() {
        return methodName;
    }

    public void setMethodName(String methodName) {
        this.methodName = methodName;
    }

    public String getSampleType() {
        return sampleType;
    }

    public void setSampleType(String sampleType) {
        this.sampleType = sampleType;
    }

    public String getStatusId() {
        return statusId;
    }

    public void setStatusId(String statusId) {
        this.statusId = statusId;
    }

    public String getStatusName() {
        return statusName;
    }

    public void setStatusName(String statusName) {
        this.statusName = statusName;
    }

    public String getGroupKey() {
        return groupKey;
    }

    public void setGroupKey(String groupKey) {
        this.groupKey = groupKey;
    }

    public boolean isNonconforming() {
        return nonconforming;
    }

    public void setNonconforming(boolean nonconforming) {
        this.nonconforming = nonconforming;
    }

    public String getPatientName() {
        return patientName;
    }

    public void setPatientName(String patientName) {
        this.patientName = patientName;
    }

    public String getPriority() {
        return priority;
    }

    public void setPriority(String priority) {
        this.priority = priority;
    }

    public String getPanelId() {
        return panelId;
    }

    public void setPanelId(String panelId) {
        this.panelId = panelId;
    }

    public String getPanelName() {
        return panelName;
    }

    public void setPanelName(String panelName) {
        this.panelName = panelName;
    }

    public String getOrderDate() {
        return orderDate;
    }

    public void setOrderDate(String orderDate) {
        this.orderDate = orderDate;
    }

    public String getOrderDateForDisplay() {
        return orderDateForDisplay;
    }

    public void setOrderDateForDisplay(String orderDateForDisplay) {
        this.orderDateForDisplay = orderDateForDisplay;
    }

    /**
     * The patient's subject number, only while the Workplan setting asks for it.
     */
    public String getSubjectNumber() {
        return subjectNumber;
    }

    public void setSubjectNumber(String subjectNumber) {
        this.subjectNumber = subjectNumber;
    }

    /**
     * The next visit date entered with the order, only while the Workplan setting
     * asks for it.
     */
    public String getNextVisitDate() {
        return nextVisitDate;
    }

    public void setNextVisitDate(String nextVisitDate) {
        this.nextVisitDate = nextVisitDate;
    }

    /** Whether the test belongs to an EQA order, for the EQA badge. */
    public boolean isEqaSample() {
        return eqaSample;
    }

    public void setEqaSample(boolean eqaSample) {
        this.eqaSample = eqaSample;
    }

    /** The EQA order's priority name, when it has one. */
    public String getEqaPriority() {
        return eqaPriority;
    }

    public void setEqaPriority(String eqaPriority) {
        this.eqaPriority = eqaPriority;
    }
}
