package org.openelisglobal.resultrun.valueholder;

import jakarta.persistence.Access;
import jakarta.persistence.AccessType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import org.hibernate.annotations.Type;
import org.openelisglobal.common.valueholder.BaseObject;

/** A test a QC layout applies to, and whether it is that test's default. */
@Entity
@Access(AccessType.FIELD)
@Table(name = "qc_layout_test", schema = "clinlims")
public class QcLayoutTest extends BaseObject<Long> {

    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "qc_layout_test_generator")
    @SequenceGenerator(name = "qc_layout_test_generator", sequenceName = "qc_layout_test_seq", allocationSize = 1)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "layout_id", nullable = false)
    private QcLayout layout;

    @Column(name = "test_id", nullable = false, precision = 10, scale = 0)
    @Type(type = "org.openelisglobal.hibernate.resources.usertype.LIMSStringNumberUserType")
    private String testId;

    @Column(name = "is_default", nullable = false)
    private boolean defaultForTest;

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

    public String getTestId() {
        return testId;
    }

    public void setTestId(String testId) {
        this.testId = testId;
    }

    public boolean isDefaultForTest() {
        return defaultForTest;
    }

    public void setDefaultForTest(boolean defaultForTest) {
        this.defaultForTest = defaultForTest;
    }
}
