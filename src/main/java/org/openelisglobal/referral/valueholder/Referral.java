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
package org.openelisglobal.referral.valueholder;

import java.sql.Timestamp;
import java.util.UUID;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.valueholder.BaseObject;
import org.openelisglobal.common.valueholder.ValueHolder;
import org.openelisglobal.common.valueholder.ValueHolderInterface;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.shipment.valueholder.ShippingBox;

public class Referral extends BaseObject<String> {

    private static final long serialVersionUID = 1L;
    private String id;
    private String organizationName;
    private Timestamp requestDate;
    private Timestamp sendReadyDate;
    private Timestamp sentDate;
    private Timestamp resultRecievedDate;
    private String referralReasonId;
    private String referralTypeId;
    private String requesterName;
    private ReferralStatus status;
    private UUID fhirUuid;

    // Shipment tracking fields
    private ValueHolderInterface assignedBox = new ValueHolder();
    private Boolean lostStatus = false;
    private Timestamp lostDate;
    private String lostReason;
    private String priority;
    private Timestamp cancelDate;
    private String cancelReason;
    private Boolean manuallyEntered = false;

    /**
     * Whether the referral's FHIR Task has yet to reach the configured store: its
     * hand-off failed because the store could not be reached (OGC-1802). Read-only
     * in the mapping; {@code ReferralService.markFhirSendPending} writes it.
     */
    private Boolean fhirSendPending = false;

    // OGC-803/804 reception actions
    private Boolean reconciled = false;
    private Timestamp reconciledAt;
    private String reconciledBy;
    private String rejectReasonCode;
    private String rejectReasonText;

    private ValueHolderInterface analysis = new ValueHolder();
    private ValueHolderInterface organization = new ValueHolder();
    private ValueHolderInterface subcontract = new ValueHolder();

    @Override
    public String getId() {
        return id;
    }

    @Override
    public void setId(String id) {
        this.id = id;
    }

    public String getOrganizationName() {
        return organizationName;
    }

    public void setOrganizationName(String organizationName) {
        this.organizationName = organizationName;
    }

    public Timestamp getSendReadyDate() {
        return sendReadyDate;
    }

    public void setSendReadyDate(Timestamp sendReadyDate) {
        this.sendReadyDate = sendReadyDate;
    }

    public Timestamp getSentDate() {
        return sentDate;
    }

    public void setSentDate(Timestamp sentDate) {
        this.sentDate = sentDate;
    }

    public Timestamp getResultRecievedDate() {
        return resultRecievedDate;
    }

    public void setResultRecievedDate(Timestamp resultRecievedDate) {
        this.resultRecievedDate = resultRecievedDate;
    }

    public String getReferralTypeId() {
        return referralTypeId;
    }

    public void setReferralTypeId(String referralTypeId) {
        this.referralTypeId = referralTypeId;
    }

    public String getRequesterName() {
        return requesterName;
    }

    public void setRequesterName(String requesterName) {
        this.requesterName = requesterName;
    }

    public Analysis getAnalysis() {
        return (Analysis) analysis.getValue();
    }

    public void setAnalysis(Analysis analysis) {
        this.analysis.setValue(analysis);
    }

    public Organization getOrganization() {
        return (Organization) organization.getValue();
    }

    public void setOrganization(Organization organization) {
        this.organization.setValue(organization);
    }

    public ReferralSubcontract getSubcontract() {
        return (ReferralSubcontract) subcontract.getValue();
    }

    public void setSubcontract(ReferralSubcontract subcontract) {
        this.subcontract.setValue(subcontract);
    }

    public boolean isCanceled() {
        return ReferralStatus.CANCELLED.equals(status);
    }

    public void setRequestDate(Timestamp requestDate) {
        this.requestDate = requestDate;
    }

    public Timestamp getRequestDate() {
        return requestDate;
    }

    public void setReferralReasonId(String referralReasonId) {
        this.referralReasonId = referralReasonId;
    }

    public String getReferralReasonId() {
        return referralReasonId;
    }

    public ReferralStatus getStatus() {
        return status;
    }

    public void setStatus(ReferralStatus status) {
        this.status = status;
    }

    public UUID getFhirUuid() {
        return fhirUuid;
    }

    public String getFhirUuidAsString() {
        return fhirUuid == null ? "" : fhirUuid.toString();
    }

    public void setFhirUuid(UUID fhirUuid) {
        this.fhirUuid = fhirUuid;
    }

    // Shipment tracking getters/setters

    public ShippingBox getAssignedBox() {
        return (ShippingBox) assignedBox.getValue();
    }

    public void setAssignedBox(ShippingBox assignedBox) {
        this.assignedBox.setValue(assignedBox);
    }

    public String getAssignedToBoxId() {
        ShippingBox box = getAssignedBox();
        return box != null ? box.getId().toString() : null;
    }

    public void setAssignedToBoxId(String assignedToBoxId) {
        // This method is kept for backward compatibility with service layer
        // The actual relationship is managed through setAssignedBox()
        if (assignedToBoxId != null) {
            ShippingBox box = new ShippingBox();
            box.setId(Integer.valueOf(assignedToBoxId));
            setAssignedBox(box);
        } else {
            setAssignedBox(null);
        }
    }

    public Boolean getLostStatus() {
        return lostStatus;
    }

    public void setLostStatus(Boolean lostStatus) {
        this.lostStatus = lostStatus;
    }

    public Timestamp getLostDate() {
        return lostDate;
    }

    public void setLostDate(Timestamp lostDate) {
        this.lostDate = lostDate;
    }

    public String getLostReason() {
        return lostReason;
    }

    public void setLostReason(String lostReason) {
        this.lostReason = lostReason;
    }

    public String getPriority() {
        return priority;
    }

    public void setPriority(String priority) {
        this.priority = priority;
    }

    public Timestamp getCancelDate() {
        return cancelDate;
    }

    public void setCancelDate(Timestamp cancelDate) {
        this.cancelDate = cancelDate;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public void setCancelReason(String cancelReason) {
        this.cancelReason = cancelReason;
    }

    public Boolean getManuallyEntered() {
        return manuallyEntered;
    }

    public void setManuallyEntered(Boolean manuallyEntered) {
        this.manuallyEntered = manuallyEntered;
    }

    public Boolean getFhirSendPending() {
        return fhirSendPending;
    }

    public void setFhirSendPending(Boolean fhirSendPending) {
        this.fhirSendPending = fhirSendPending;
    }

    public Boolean getReconciled() {
        return reconciled;
    }

    public void setReconciled(Boolean reconciled) {
        this.reconciled = reconciled;
    }

    public Timestamp getReconciledAt() {
        return reconciledAt;
    }

    public void setReconciledAt(Timestamp reconciledAt) {
        this.reconciledAt = reconciledAt;
    }

    public String getReconciledBy() {
        return reconciledBy;
    }

    public void setReconciledBy(String reconciledBy) {
        this.reconciledBy = reconciledBy;
    }

    public String getRejectReasonCode() {
        return rejectReasonCode;
    }

    public void setRejectReasonCode(String rejectReasonCode) {
        this.rejectReasonCode = rejectReasonCode;
    }

    public String getRejectReasonText() {
        return rejectReasonText;
    }

    public void setRejectReasonText(String rejectReasonText) {
        this.rejectReasonText = rejectReasonText;
    }

    public boolean isAssignedToBox() {
        return getAssignedBox() != null;
    }

    public boolean isLost() {
        return Boolean.TRUE.equals(lostStatus);
    }
}
