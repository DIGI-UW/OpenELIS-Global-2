package org.openelisglobal.distributionlist.valueholder;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import org.openelisglobal.common.valueholder.BaseObject;

/**
 * OGC-1506 FR-B7: a named group of people who receive priority result alerts.
 * Alert rules on a test pick a list, so a change of duty officer is one edit to
 * the list. A list is deactivated, never deleted; an inactive list receives
 * nothing.
 *
 * <p>
 * {@code mayReceiveIdentifiers} records whether alert messages to this list may
 * carry the patient's identifiers for contact tracing (FR-D1). It defaults to
 * false.
 */
@Entity
@Table(name = "distribution_list", schema = "clinlims")
public class DistributionList extends BaseObject<String> {

    private static final long serialVersionUID = 1L;

    @Id
    @Column(name = "id", length = 36)
    private String id;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "may_receive_identifiers", nullable = false)
    private Boolean mayReceiveIdentifiers = false;

    @Column(name = "is_active", nullable = false)
    private Boolean active = true;

    public DistributionList() {
        super();
        this.id = UUID.randomUUID().toString();
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public void setId(String id) {
        this.id = id;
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

    public Boolean getMayReceiveIdentifiers() {
        return mayReceiveIdentifiers;
    }

    public void setMayReceiveIdentifiers(Boolean mayReceiveIdentifiers) {
        this.mayReceiveIdentifiers = mayReceiveIdentifiers;
    }

    public Boolean getActive() {
        return active;
    }

    public void setActive(Boolean active) {
        this.active = active;
    }
}
