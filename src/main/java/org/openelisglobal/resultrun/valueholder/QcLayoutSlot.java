package org.openelisglobal.resultrun.valueholder;

import jakarta.persistence.Access;
import jakarta.persistence.AccessType;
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
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import org.openelisglobal.common.valueholder.BaseObject;

/**
 * A slot of a QC layout that holds a blank, a control of a level, or a
 * duplicate: of the sample in another slot, or, with no slot named, of the next
 * sample placed.
 */
@Entity
@Access(AccessType.FIELD)
@Table(name = "qc_layout_slot", schema = "clinlims")
public class QcLayoutSlot extends BaseObject<Long> {

    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "qc_layout_slot_generator")
    @SequenceGenerator(name = "qc_layout_slot_generator", sequenceName = "qc_layout_slot_seq", allocationSize = 1)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "layout_id", nullable = false)
    private QcLayout layout;

    @Column(name = "slot", nullable = false)
    private int slot;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 10)
    private RunPositionKind kind;

    @Column(name = "control_level", length = 10)
    private String controlLevel;

    @Column(name = "duplicate_of_slot")
    private Integer duplicateOfSlot;

    @Override
    public Long getId() {
        return id;
    }

    @Override
    public void setId(Long id) {
        this.id = id;
    }

    public QcLayout getLayout() {
        return layout;
    }

    public void setLayout(QcLayout layout) {
        this.layout = layout;
    }

    public int getSlot() {
        return slot;
    }

    public void setSlot(int slot) {
        this.slot = slot;
    }

    public RunPositionKind getKind() {
        return kind;
    }

    public void setKind(RunPositionKind kind) {
        this.kind = kind;
    }

    public String getControlLevel() {
        return controlLevel;
    }

    public void setControlLevel(String controlLevel) {
        this.controlLevel = controlLevel;
    }

    public Integer getDuplicateOfSlot() {
        return duplicateOfSlot;
    }

    public void setDuplicateOfSlot(Integer duplicateOfSlot) {
        this.duplicateOfSlot = duplicateOfSlot;
    }
}
