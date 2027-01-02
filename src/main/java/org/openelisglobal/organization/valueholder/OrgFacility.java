package org.openelisglobal.organization.valueholder;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.util.UUID;
import org.openelisglobal.common.valueholder.BaseObject;
import org.openelisglobal.organization.valueholder.OrgRegion.OrgSource;

/**
 * OrgFacility — third level in the organizational hierarchy. Each facility
 * belongs to exactly one district.
 */
@Entity
@Table(name = "org_facility")
public class OrgFacility extends BaseObject<Integer> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "org_facility_seq")
    @SequenceGenerator(name = "org_facility_seq", sequenceName = "org_facility_seq", allocationSize = 1)
    @Column(name = "id")
    private Integer id;

    @Column(name = "fhir_uuid", nullable = false, unique = true)
    private UUID fhirUuid;

    @Column(name = "code", length = 20, nullable = false, unique = true)
    private String code;

    @Column(name = "name", length = 255, nullable = false)
    private String name;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "district_id", nullable = false)
    private OrgDistrict district;

    @Column(name = "facility_type", length = 50)
    private String facilityType;

    @Column(name = "lab_type", length = 50)
    private String labType;

    @Column(name = "is_referral_lab", nullable = false)
    private Boolean referralLab = Boolean.FALSE;

    @Column(name = "operational_partner", length = 255)
    private String operationalPartner;

    @Column(name = "address", length = 500)
    private String address;

    @Column(name = "contact", length = 255)
    private String contact;

    @Column(name = "active", nullable = false)
    private Boolean active = Boolean.TRUE;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", length = 10, nullable = false)
    private OrgSource source = OrgSource.LOCAL;

    @Column(name = "sys_user_id")
    private String sysUserId;

    @PrePersist
    protected void onCreate() {
        if (fhirUuid == null) {
            fhirUuid = UUID.randomUUID();
        }
        if (active == null) {
            active = Boolean.TRUE;
        }
        if (referralLab == null) {
            referralLab = Boolean.FALSE;
        }
        if (source == null) {
            source = OrgSource.LOCAL;
        }
    }

    @Override
    public Integer getId() {
        return id;
    }

    @Override
    public void setId(Integer id) {
        this.id = id;
    }

    public UUID getFhirUuid() {
        return fhirUuid;
    }

    public void setFhirUuid(UUID fhirUuid) {
        this.fhirUuid = fhirUuid;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public OrgDistrict getDistrict() {
        return district;
    }

    public void setDistrict(OrgDistrict district) {
        this.district = district;
    }

    public String getFacilityType() {
        return facilityType;
    }

    public void setFacilityType(String facilityType) {
        this.facilityType = facilityType;
    }

    public String getLabType() {
        return labType;
    }

    public void setLabType(String labType) {
        this.labType = labType;
    }

    public Boolean getReferralLab() {
        return referralLab;
    }

    public void setReferralLab(Boolean referralLab) {
        this.referralLab = referralLab;
    }

    public String getOperationalPartner() {
        return operationalPartner;
    }

    public void setOperationalPartner(String operationalPartner) {
        this.operationalPartner = operationalPartner;
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public String getContact() {
        return contact;
    }

    public void setContact(String contact) {
        this.contact = contact;
    }

    public Boolean getActive() {
        return active;
    }

    public void setActive(Boolean active) {
        this.active = active;
    }

    public OrgSource getSource() {
        return source;
    }

    public void setSource(OrgSource source) {
        this.source = source;
    }

    @Override
    public String getSysUserId() {
        return sysUserId;
    }

    @Override
    public void setSysUserId(String sysUserId) {
        this.sysUserId = sysUserId;
    }
}
