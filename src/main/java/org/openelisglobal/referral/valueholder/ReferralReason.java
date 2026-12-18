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

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.GenericGenerator;
import org.hibernate.annotations.Parameter;
import org.hibernate.annotations.Type;
import org.openelisglobal.common.valueholder.BaseObject;
import org.openelisglobal.common.valueholder.SimpleBaseEntity;

@Entity
@Table(name = "referral_reason")
@Getter
@Setter
@DynamicUpdate
@AttributeOverride(name = "lastupdated", column = @Column(name = "LASTUPDATED"))
public class ReferralReason extends BaseObject<String> implements SimpleBaseEntity<String> {

    private static final long serialVersionUID = 1L;

    @Id
    @Column(name = "ID", precision = 10, scale = 0)
    @GeneratedValue(generator = "referral_reason_seq_gen")
    @GenericGenerator(name = "referral_reason_seq_gen", strategy = "org.openelisglobal.hibernate.resources.StringSequenceGenerator", parameters = @Parameter(name = "sequence_name", value = "referral_reason_seq"))
    @Type(type = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType")
    private String id;

    @Column(name = "name", length = 30, nullable = false)
    private String name;

    @Column(name = "description", length = 60, nullable = true)
    private String description;

    @Column(name = "display_key", length = 60, nullable = true)
    @Setter(AccessLevel.NONE)
    private String displayKey;

    @Override
    public String getDefaultLocalizedName() {
        return name;
    }

    @Override
    public String getNameKey() {
        return displayKey;
    }

    @Override
    public void setNameKey(String nameKey) {
        this.displayKey = nameKey;
        super.setNameKey(nameKey);
    }

    @PostLoad
    private void syncLoadedFields() {
        super.setNameKey(displayKey);
    }

    public void setDisplayKey(String displayKey) {
        setNameKey(displayKey);
    }
}
