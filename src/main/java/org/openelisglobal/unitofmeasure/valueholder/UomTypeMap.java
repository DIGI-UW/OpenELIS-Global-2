package org.openelisglobal.unitofmeasure.valueholder;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import org.openelisglobal.common.valueholder.BaseObject;

/**
 * A use a unit of measure is offered for, such as {@code SAMPLE_COLLECTION}.
 * The table's timestamp column is {@code lastupdated} (Liquibase 3.4.x.x/018),
 * not the {@code last_updated} {@link BaseObject} maps.
 */
@Entity
@Table(name = "uom_type_map")
@AttributeOverride(name = "lastupdated", column = @Column(name = "lastupdated"))
public class UomTypeMap extends BaseObject<Integer> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "uom_type_map_seq_gen")
    @SequenceGenerator(name = "uom_type_map_seq_gen", sequenceName = "uom_type_map_seq", allocationSize = 1)
    @Column(name = "id")
    private Integer id;

    @ManyToOne
    @JoinColumn(name = "uom_id", nullable = false)
    private UnitOfMeasure unitOfMeasure;

    @Column(name = "uom_type", nullable = false, length = 20)
    private String uomType;

    public UomTypeMap() {
        super();
    }

    @Override
    public Integer getId() {
        return id;
    }

    @Override
    public void setId(Integer id) {
        this.id = id;
    }

    public UnitOfMeasure getUnitOfMeasure() {
        return unitOfMeasure;
    }

    public void setUnitOfMeasure(UnitOfMeasure unitOfMeasure) {
        this.unitOfMeasure = unitOfMeasure;
    }

    public String getUomType() {
        return uomType;
    }

    public void setUomType(String uomType) {
        this.uomType = uomType;
    }
}
