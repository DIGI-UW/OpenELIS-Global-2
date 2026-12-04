package org.openelisglobal.organization.valueholder;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.util.UUID;
import org.openelisglobal.common.valueholder.BaseObject;

/**
 * OrgRegion — top level of the organizational hierarchy: Region → District →
 * Facility → Ward/Unit.
 *
 * <p>
 * Source indicates whether the record was created locally (LOCAL) or received
 * from a connected hub (HUB). Hub records may not be deleted and have limited
 * field editability, enforced by the service layer.
 */
@Entity
@Table(name = "org_region")
public class OrgRegion extends BaseObject<Integer> {

    public enum OrgSource {
        LOCAL, HUB
    }

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "org_region_seq")
    @SequenceGenerator(name = "org_region_seq", sequenceName = "org_region_seq", allocationSize = 1)
    @Column(name = "id")
    private Integer id;

    @Column(name = "fhir_uuid", nullable = false, unique = true)
    private UUID fhirUuid;

    @Column(name = "code", length = 20, nullable = false, unique = true)
    private String code;

    @Column(name = "name", length = 255, nullable = false)
    private String name;

    @Column(name = "description", length = 500)
    private String description;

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

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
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
