package org.openelisglobal.testcalculated.valueholder;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.openelisglobal.common.valueholder.BaseObject;

@Entity
@Table(name = "calculation")
public class Calculation extends BaseObject<Integer> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "calculation_generator")
    @SequenceGenerator(name = "calculation_generator", sequenceName = "calculation_seq", allocationSize = 1)
    @Column(name = "id")
    private Integer id;

    @Column(name = "name")
    private String name;

    @Column(name = "sample_id")
    private Integer sampleId;

    @Column(name = "test_id")
    private Integer testId;

    @Column(name = "result")
    private String result;

    /**
     * The component of the resulting test that receives the calculated value. A
     * calculation produces one value and it has to land somewhere specific; null
     * means the test's primary, which is where a calculation authored before
     * components existed has always effectively written.
     */
    @Column(name = "component_id")
    private String componentId;

    @OneToMany(fetch = FetchType.EAGER, cascade = CascadeType.ALL)
    @JoinColumn(name = "calculation_id", referencedColumnName = "id")
    private List<Operation> operations;

    @Column(name = "toggled")
    private Boolean toggled;

    @Column(name = "active")
    private Boolean active = true;

    @Column(name = "note")
    private String note;

    @Transient
    String localizedName;

    @Transient
    String stringId;

    @Override
    public Integer getId() {
        return id;
    }

    @Override
    public void setId(Integer id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Integer getSampleId() {
        return sampleId;
    }

    public void setSampleId(Integer sampleId) {
        this.sampleId = sampleId;
    }

    public Integer getTestId() {
        return testId;
    }

    public void setTestId(Integer testId) {
        this.testId = testId;
    }

    /**
     * The operations in their order, as a sorted copy (OGC-1821, OGC-1822). Sorting
     * the stored list in place marked it changed, and every results save reads
     * every active rule, so each save rewrote every rule and moved its version: the
     * rule page then refused its next save as changed by someone else, and two
     * results saved at once refused each other.
     */
    public List<Operation> getOperations() {
        List<Operation> operations = this.operations;
        if (operations == null)
            return Collections.emptyList();
        if (operations.stream().anyMatch(operation -> operation == null || operation.getOrder() == null)) {
            throw new IllegalArgumentException("Every calculation operation needs an order");
        }
        List<Operation> sorted = new ArrayList<>(operations);
        Collections.sort(sorted);
        return sorted;
    }

    public void setOperations(List<Operation> operations) {
        this.operations = operations;
    }

    public Boolean getToggled() {
        return toggled;
    }

    public void setToggled(Boolean toggled) {
        this.toggled = toggled;
    }

    public Boolean getActive() {
        return active;
    }

    public void setActive(Boolean active) {
        this.active = active;
    }

    public String getLocalizedName() {
        return localizedName;
    }

    public void setLocalizedName(String localizedName) {
        this.localizedName = localizedName;
    }

    public String getStringId() {
        return stringId;
    }

    public void setStringId(String stringId) {
        this.stringId = stringId;
    }

    public String getComponentId() {
        return componentId;
    }

    public void setComponentId(String componentId) {
        this.componentId = componentId;
    }

    public String getResult() {
        return result;
    }

    public void setResult(String result) {
        this.result = result;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }
}
