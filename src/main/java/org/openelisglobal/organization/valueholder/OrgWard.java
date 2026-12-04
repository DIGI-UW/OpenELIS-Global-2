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
import jakarta.persistence.UniqueConstraint;
import java.util.UUID;
import org.openelisglobal.common.valueholder.BaseObject;
import org.openelisglobal.organization.valueholder.OrgRegion.OrgSource;

/**
 * OrgWard — leaf level in the organizational hierarchy: Ward / Department /
 * Unit. Each ward belongs to exactly one facility. Ward codes are unique within
 * a facility (enforced by the DB unique constraint uq_org_ward_facility_code).
 */
@Entity
@Table(name = "org_ward", uniqueConstraints = @UniqueConstraint(name = "uq_org_ward_facility_code", columnNames = {
        "facility_id", "code" }))
public class OrgWard extends BaseObject<Integer> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "org_ward_seq")
    @SequenceGenerator(name = "org_ward_seq", sequenceName = "org_ward_seq", allocationSize = 1)
    @Column(name = "id")
    private Integer id;

    @Column(name = "fhir_uuid", nullable = false, unique = true)
    private UUID fhirUuid;

    @Column(name = "code", length = 20, nullable = false)
    private String code;

    @Column(name = "name", length = 255, nullable = false)
    private String name;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "facility_id", nullable = false)
    private OrgFacility facility;

    @Column(name = "unit_type", length = 50)
    private String unitType;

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

    public OrgFacility getFacility() {
        return facility;
    }

    public void setFacility(OrgFacility facility) {
        this.facility = facility;
    }

    public String getUnitType() {
        return unitType;
    }

    public void setUnitType(String unitType) {
        this.unitType = unitType;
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
