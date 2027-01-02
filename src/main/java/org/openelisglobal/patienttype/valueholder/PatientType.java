/**
 * Project : LIS<br>
 * File name : PatientType.java<br>
 * Description : Patienttype
 *
 * @author TienDH
 * @date Nov 20, 2007
 */
package org.openelisglobal.patienttype.valueholder;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.GenericGenerator;
import org.hibernate.annotations.Parameter;
import org.hibernate.annotations.Type;
import org.openelisglobal.common.valueholder.EnumValueItemImpl;

@Entity
@Table(name = "patient_type")
@Getter
@Setter
@AttributeOverride(name = "lastupdated", column = @Column(name = "lastupdated"))
public class PatientType extends EnumValueItemImpl {
    private static final long serialVersionUID = 1L;

    @Transient
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private int hashCodeValue = Integer.MIN_VALUE;

    @Id
    @Column(name = "ID", precision = 10, scale = 0)
    @GeneratedValue(generator = "patient_type_seq_gen")
    @GenericGenerator(name = "patient_type_seq_gen", strategy = "org.openelisglobal.hibernate.resources.StringSequenceGenerator", parameters = @Parameter(name = "sequence_name", value = "patient_type_seq"))
    @Type(type = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType")
    private String id;

    @Column(name = "type", length = 300)
    private String type;

    @Column(name = "description", length = 4000)
    private String description;

    // constructors
    public PatientType() {
    }

    /** Constructor for primary key */
    public PatientType(String id) {
        this.setId(id);
    }

    @Override
    public void setId(String id) {
        this.id = id;
        this.hashCodeValue = Integer.MIN_VALUE;
    }

    @Override
    public boolean equals(Object obj) {
        if (null == obj) {
            return false;
        }
        if (!(obj instanceof PatientType patientType)) {
            return false;
        } else {
            if (this == patientType) {
                return true;
            } else if (null == this.getId() || null == patientType.getId()) {
                return false;
            } else {
                return (this.getId().equals(patientType.getId()));
            }
        }
    }

    @Override
    public int hashCode() {
        if (Integer.MIN_VALUE == this.hashCodeValue) {
            if (null == this.getId()) {
                return super.hashCode();
            } else {
                String hashStr = this.getClass().getSimpleName() + ":" + this.getId().hashCode();
                this.hashCodeValue = hashStr.hashCode();
            }
        }
        return this.hashCodeValue;
    }

}
