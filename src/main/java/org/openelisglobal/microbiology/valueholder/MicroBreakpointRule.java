package org.openelisglobal.microbiology.valueholder;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;
import org.hibernate.annotations.Type;
import org.openelisglobal.common.valueholder.BaseObject;

@Entity
@Table(name = "micro_breakpoint_rule", schema = "clinlims")
public class MicroBreakpointRule extends BaseObject<String> {

    private static final long serialVersionUID = 1L;

    @Column(name = "clinical_context", length = 40)
    private String clinicalContext;

    public String getClinicalContext() {
        return clinicalContext;
    }

    public void setClinicalContext(String value) {
        clinicalContext = value;
    }

    @Id
    @Column(name = "id", length = 36)
    private String id = UUID.randomUUID().toString();

    @Column(name = "standard_id", nullable = false, length = 36)
    private String standardId;

    @Column(name = "organism_id", length = 36)
    private String organismId;

    @Column(name = "organism_group", length = 100)
    private String organismGroup;

    @Column(name = "antibiotic_id", nullable = false, length = 36)
    private String antibioticId;

    @Column(name = "method", length = 50)
    private String method;

    @Column(name = "specimen_type_id", precision = 10, scale = 0)
    @Type(type = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType")
    private String specimenTypeId;

    @Column(name = "breakpoint_type", nullable = false, length = 20)
    private String breakpointType;

    @Column(name = "susceptible_value", precision = 12, scale = 4)
    private BigDecimal susceptibleValue;

    @Column(name = "intermediate_lower_value", precision = 12, scale = 4)
    private BigDecimal intermediateLowerValue;

    @Column(name = "intermediate_upper_value", precision = 12, scale = 4)
    private BigDecimal intermediateUpperValue;

    @Column(name = "resistant_value", precision = 12, scale = 4)
    private BigDecimal resistantValue;

    // Null lower value: WHONET's "<=n", every non-susceptible reading up to n.
    @Column(name = "sdd_lower_value", precision = 12, scale = 4)
    private BigDecimal sddLowerValue;

    @Column(name = "sdd_upper_value", precision = 12, scale = 4)
    private BigDecimal sddUpperValue;

    @Column(name = "units", length = 40)
    private String units;

    @Column(name = "notes")
    private String notes;

    @Column(name = "seeded", nullable = false)
    private boolean seeded;

    @Column(name = "locally_customized", nullable = false)
    private boolean locallyCustomized;

    @Column(name = "source_row_hash", length = 64)
    private String sourceRowHash;

    @Column(name = "last_updated_by", length = 20)
    private String lastUpdatedBy;

    @Column(name = "is_active", nullable = false, length = 2)
    private String isActive = "Y";

    @Column(name = "resistant_inclusive", nullable = false)
    private boolean resistantInclusive = true;

    public boolean isResistantInclusive() {
        return resistantInclusive;
    }

    public void setResistantInclusive(boolean value) {
        resistantInclusive = value;
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public void setId(String id) {
        this.id = id;
    }

    public String getStandardId() {
        return standardId;
    }

    public void setStandardId(String standardId) {
        this.standardId = standardId;
    }

    public String getOrganismId() {
        return organismId;
    }

    public void setOrganismId(String organismId) {
        this.organismId = organismId;
    }

    public String getOrganismGroup() {
        return organismGroup;
    }

    public void setOrganismGroup(String organismGroup) {
        this.organismGroup = organismGroup;
    }

    public String getAntibioticId() {
        return antibioticId;
    }

    public void setAntibioticId(String antibioticId) {
        this.antibioticId = antibioticId;
    }

    public String getMethod() {
        return method;
    }

    public void setMethod(String method) {
        this.method = method;
    }

    public String getSpecimenTypeId() {
        return specimenTypeId;
    }

    public void setSpecimenTypeId(String specimenTypeId) {
        this.specimenTypeId = specimenTypeId;
    }

    public String getBreakpointType() {
        return breakpointType;
    }

    public void setBreakpointType(String breakpointType) {
        this.breakpointType = breakpointType;
    }

    public BigDecimal getSusceptibleValue() {
        return susceptibleValue;
    }

    public void setSusceptibleValue(BigDecimal susceptibleValue) {
        this.susceptibleValue = susceptibleValue;
    }

    public BigDecimal getIntermediateLowerValue() {
        return intermediateLowerValue;
    }

    public void setIntermediateLowerValue(BigDecimal intermediateLowerValue) {
        this.intermediateLowerValue = intermediateLowerValue;
    }

    public BigDecimal getIntermediateUpperValue() {
        return intermediateUpperValue;
    }

    public void setIntermediateUpperValue(BigDecimal intermediateUpperValue) {
        this.intermediateUpperValue = intermediateUpperValue;
    }

    public BigDecimal getSddLowerValue() {
        return sddLowerValue;
    }

    public void setSddLowerValue(BigDecimal sddLowerValue) {
        this.sddLowerValue = sddLowerValue;
    }

    public BigDecimal getSddUpperValue() {
        return sddUpperValue;
    }

    public void setSddUpperValue(BigDecimal sddUpperValue) {
        this.sddUpperValue = sddUpperValue;
    }

    public BigDecimal getResistantValue() {
        return resistantValue;
    }

    public void setResistantValue(BigDecimal resistantValue) {
        this.resistantValue = resistantValue;
    }

    public String getUnits() {
        return units;
    }

    public void setUnits(String units) {
        this.units = units;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public boolean isSeeded() {
        return seeded;
    }

    public void setSeeded(boolean seeded) {
        this.seeded = seeded;
    }

    public boolean isLocallyCustomized() {
        return locallyCustomized;
    }

    public void setLocallyCustomized(boolean locallyCustomized) {
        this.locallyCustomized = locallyCustomized;
    }

    public String getSourceRowHash() {
        return sourceRowHash;
    }

    public void setSourceRowHash(String sourceRowHash) {
        this.sourceRowHash = sourceRowHash;
    }

    public String getLastUpdatedBy() {
        return lastUpdatedBy;
    }

    public void setLastUpdatedBy(String lastUpdatedBy) {
        this.lastUpdatedBy = lastUpdatedBy;
    }

    public String getIsActive() {
        return isActive;
    }

    public void setIsActive(String isActive) {
        this.isActive = isActive;
    }

    @Column(name = "disk_content", length = 40)
    private String diskContent;

    public String getDiskContent() {
        return diskContent;
    }

    public void setDiskContent(String diskContent) {
        this.diskContent = diskContent;
    }

    /** WHONET's organism level, such as GENUS_CODE; null on other rules. */
    @Column(name = "organism_code_type", length = 40)
    private String organismCodeType;

    @Column(name = "organism_code", length = 40)
    private String organismCode;

    @Column(name = "site_of_infection", length = 255)
    private String siteOfInfection;

    public String getOrganismCodeType() {
        return organismCodeType;
    }

    public void setOrganismCodeType(String organismCodeType) {
        this.organismCodeType = organismCodeType;
    }

    public String getOrganismCode() {
        return organismCode;
    }

    public void setOrganismCode(String organismCode) {
        this.organismCode = organismCode;
    }

    public String getSiteOfInfection() {
        return siteOfInfection;
    }

    public void setSiteOfInfection(String siteOfInfection) {
        this.siteOfInfection = siteOfInfection;
    }
}
