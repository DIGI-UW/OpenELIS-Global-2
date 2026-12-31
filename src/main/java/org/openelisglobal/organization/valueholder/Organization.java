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
package org.openelisglobal.organization.valueholder;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.hibernate.validator.constraints.URL;
import org.openelisglobal.common.validator.ValidationHelper;
import org.openelisglobal.common.valueholder.EnumValueItemImpl;
import org.openelisglobal.common.valueholder.SimpleBaseEntity;
import org.openelisglobal.common.valueholder.ValueHolder;
import org.openelisglobal.common.valueholder.ValueHolderInterface;
import org.openelisglobal.validation.annotations.SafeHtml;

public class Organization extends EnumValueItemImpl implements SimpleBaseEntity<String> {
    private static final long serialVersionUID = 1L;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE)
    private String city;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE)
    private String cliaNum;

    @Pattern(regexp = ValidationHelper.PHONE_REGEX)
    private String phone;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE)
    private String fax;

    @Email
    private String email;

    private String reportEmail;

    @Pattern(regexp = ValidationHelper.PHONE_REGEX)
    private String reportPhone;

    @Pattern(regexp = ValidationHelper.ID_REGEX)
    private String id;

    @URL
    private String internetAddress;

    @Pattern(regexp = ValidationHelper.YES_NO_REGEX)
    private String isActive;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE)
    private String mlsLabFlag;

    @Pattern(regexp = ValidationHelper.YES_NO_REGEX)
    private String mlsSentinelLabFlag;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE)
    private String multipleUnit;

    @JsonIgnoreProperties({ "organization" })
    private ValueHolderInterface organization;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE)
    private String organizationName;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE)
    private String orgMltOrgMltId;

    @Pattern(regexp = ValidationHelper.ID_REGEX)
    private String pwsId;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE)
    private String shortName;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE)
    private String state;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE)
    private String streetAddress;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE)
    private String zipCode;

    @Pattern(regexp = ValidationHelper.ID_REGEX)
    private String selectedOrgId;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE)
    private String organizationLocalAbbreviation;

    @SafeHtml(level = SafeHtml.SafeListLevel.NONE)
    private String code;

    private Set<OrganizationType> organizationTypes;
    private UUID fhirUuid;

    private BigDecimal gpsLatitude;
    private BigDecimal gpsLongitude;
    private String gpsSource;
    private String contactName;
    private String description;
    private String categoryId;
    private String ownershipId;
    private String serviceType;
    private String source;
    private String approvalStatus;
    private String accreditationBody;
    private String accreditationNumber;
    private LocalDate accreditationExpiry;
    private LocalDate lastReviewDate;
    private LocalDate nextReviewDue;
    private String reviewNotes;
    /**
     * OGC-1753: the id of the facility this facility reports through (an aid post's
     * health centre). Its location ({@link #getOrganization()}) stays a geographic
     * area.
     */
    private String supervisingOrganizationId;

    public Organization() {
        super();
        organization = new ValueHolder();
    }

    public String getCity() {
        return city;
    }

    public String getCliaNum() {
        return cliaNum;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getFax() {
        return fax;
    }

    public void setFax(String fax) {
        this.fax = fax;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    /**
     * OGC-1506 FR-B1: the report email addresses as stored, separated by ";";
     * separate from the general {@link #getEmail() email}.
     */
    public String getReportEmail() {
        return reportEmail;
    }

    public void setReportEmail(String reportEmail) {
        this.reportEmail = reportEmail;
    }

    /** The report email addresses, one per entry; empty when none is set. */
    @JsonIgnore
    public List<String> getReportEmailList() {
        return ReportEmails.parse(reportEmail);
    }

    /**
     * OGC-1506 FR-B1: the number told by SMS or WhatsApp that reports are ready;
     * separate from the general {@link #getPhone() phone}. A ward has none.
     */
    public String getReportPhone() {
        return reportPhone;
    }

    public void setReportPhone(String reportPhone) {
        this.reportPhone = reportPhone;
    }

    @Override
    public String getId() {
        return id;
    }

    @JsonIgnore
    public String getConcatOrganizationLocalAbbreviationName() {
        return organizationLocalAbbreviation + "-" + organizationName;
    }

    public String getInternetAddress() {
        return internetAddress;
    }

    @Override
    public String getIsActive() {
        return isActive;
    }

    public String getMlsLabFlag() {
        return mlsLabFlag;
    }

    public String getMlsSentinelLabFlag() {
        return mlsSentinelLabFlag;
    }

    public String getMultipleUnit() {
        return multipleUnit;
    }

    public String getOrgMltOrgMltId() {
        return orgMltOrgMltId;
    }

    public Organization getOrganization() {
        return (Organization) organization.getValue();
    }

    public String getOrganizationName() {
        return organizationName;
    }

    public String getPwsId() {
        return pwsId;
    }

    public String getShortName() {
        return shortName;
    }

    public String getState() {
        return state;
    }

    public String getStreetAddress() {
        return streetAddress;
    }

    public String getZipCode() {
        return zipCode;
    }

    public void setCity(String city) {
        this.city = city;
    }

    public void setCliaNum(String cliaNum) {
        this.cliaNum = cliaNum;
    }

    @Override
    public void setId(String id) {
        this.id = id;
    }

    public void setInternetAddress(String internetAddress) {
        this.internetAddress = internetAddress;
    }

    @Override
    public void setIsActive(String isActive) {
        this.isActive = isActive;
    }

    public void setMlsLabFlag(String mlsLabFlag) {
        this.mlsLabFlag = mlsLabFlag;
    }

    public void setMlsSentinelLabFlag(String mlsSentinelLabFlag) {
        this.mlsSentinelLabFlag = mlsSentinelLabFlag;
    }

    public void setMultipleUnit(String multipleUnit) {
        this.multipleUnit = multipleUnit;
    }

    public void setOrgMltOrgMltId(String orgMltOrgMltId) {
        this.orgMltOrgMltId = orgMltOrgMltId;
    }

    public void setOrganization(Organization organization) {
        this.organization.setValue(organization);
    }

    public void setOrganizationName(String organizationName) {
        this.organizationName = organizationName;
    }

    public void setPwsId(String pwsId) {
        this.pwsId = pwsId;
    }

    public void setShortName(String shortName) {
        this.shortName = shortName;
    }

    public void setState(String state) {
        this.state = state;
    }

    public void setStreetAddress(String streetAddress) {
        this.streetAddress = streetAddress;
    }

    public void setZipCode(String zipCode) {
        this.zipCode = zipCode;
    }

    public void setSelectedOrgId(String selectedOrgId) {
        this.selectedOrgId = selectedOrgId;
    }

    public String getSelectedOrgId() {
        return selectedOrgId;
    }

    private Set testSections = new HashSet(0);

    public Set getTestSections() {
        return testSections;
    }

    public void setTestSections(Set testSections) {
        this.testSections = testSections;
    }

    public String getOrganizationLocalAbbreviation() {
        return organizationLocalAbbreviation;
    }

    public void setOrganizationLocalAbbreviation(String organizationLocalAbbreviation) {
        this.organizationLocalAbbreviation = organizationLocalAbbreviation;
    }

    @JsonIgnore
    public String getDoubleName() {
        return shortName + " = " + organizationName;
    }

    @Override
    public String toString() {
        return "Organization [id=" + id + ", isActive=" + isActive + ", organizationName=" + organizationName
                + ", organizationLocalAbbreviation=" + organizationLocalAbbreviation + ", shortName=" + shortName + "]";
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public Set<OrganizationType> getOrganizationTypes() {
        return organizationTypes;
    }

    public void setOrganizationTypes(Set<OrganizationType> organizationTypes) {
        this.organizationTypes = organizationTypes;
    }

    public UUID getFhirUuid() {
        return fhirUuid;
    }

    public void setFhirUuid(UUID fhirUuid) {
        this.fhirUuid = fhirUuid;
    }

    @JsonIgnore
    public String getFhirUuidAsString() {
        return fhirUuid == null ? "" : fhirUuid.toString();
    }

    public BigDecimal getGpsLatitude() {
        return gpsLatitude;
    }

    public void setGpsLatitude(BigDecimal gpsLatitude) {
        this.gpsLatitude = gpsLatitude;
    }

    public BigDecimal getGpsLongitude() {
        return gpsLongitude;
    }

    public void setGpsLongitude(BigDecimal gpsLongitude) {
        this.gpsLongitude = gpsLongitude;
    }

    public String getGpsSource() {
        return gpsSource;
    }

    public void setGpsSource(String gpsSource) {
        this.gpsSource = gpsSource;
    }

    public String getContactName() {
        return contactName;
    }

    public void setContactName(String contactName) {
        this.contactName = contactName;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(String categoryId) {
        this.categoryId = categoryId;
    }

    public String getOwnershipId() {
        return ownershipId;
    }

    public void setOwnershipId(String ownershipId) {
        this.ownershipId = ownershipId;
    }

    public String getServiceType() {
        return serviceType;
    }

    public void setServiceType(String serviceType) {
        this.serviceType = serviceType;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public String getApprovalStatus() {
        return approvalStatus;
    }

    public void setApprovalStatus(String approvalStatus) {
        this.approvalStatus = approvalStatus;
    }

    public String getAccreditationBody() {
        return accreditationBody;
    }

    public void setAccreditationBody(String accreditationBody) {
        this.accreditationBody = accreditationBody;
    }

    public String getAccreditationNumber() {
        return accreditationNumber;
    }

    public void setAccreditationNumber(String accreditationNumber) {
        this.accreditationNumber = accreditationNumber;
    }

    public LocalDate getAccreditationExpiry() {
        return accreditationExpiry;
    }

    public void setAccreditationExpiry(LocalDate accreditationExpiry) {
        this.accreditationExpiry = accreditationExpiry;
    }

    public LocalDate getLastReviewDate() {
        return lastReviewDate;
    }

    public void setLastReviewDate(LocalDate lastReviewDate) {
        this.lastReviewDate = lastReviewDate;
    }

    public LocalDate getNextReviewDue() {
        return nextReviewDue;
    }

    public void setNextReviewDue(LocalDate nextReviewDue) {
        this.nextReviewDue = nextReviewDue;
    }

    public String getReviewNotes() {
        return reviewNotes;
    }

    public void setReviewNotes(String reviewNotes) {
        this.reviewNotes = reviewNotes;
    }

    public String getSupervisingOrganizationId() {
        return supervisingOrganizationId;
    }

    public void setSupervisingOrganizationId(String supervisingOrganizationId) {
        this.supervisingOrganizationId = supervisingOrganizationId;
    }
}
