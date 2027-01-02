package org.openelisglobal.resultrun.daoimpl;

import java.util.List;
import java.util.Optional;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.resultrun.dao.QcLayoutDAO;
import org.openelisglobal.resultrun.valueholder.QcLayout;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class QcLayoutDAOImpl extends BaseDAOImpl<QcLayout, Long> implements QcLayoutDAO {

    public QcLayoutDAOImpl() {
        super(QcLayout.class);
    }

    @Override
    @Transactional(readOnly = true)
    public List<QcLayout> getAllWithDetails() {
        try {
            List<QcLayout> layouts = entityManager.unwrap(Session.class)
                    .createQuery("FROM QcLayout l ORDER BY lower(l.name), l.id", QcLayout.class).list();
            layouts.forEach(QcLayoutDAOImpl::initialize);
            return layouts;
        } catch (RuntimeException e) {
            throw new LIMSRuntimeException("Error getting the QC layouts", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<QcLayout> getWithDetails(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        try {
            QcLayout layout = entityManager.unwrap(Session.class).get(QcLayout.class, id);
            if (layout != null) {
                initialize(layout);
            }
            return Optional.ofNullable(layout);
        } catch (RuntimeException e) {
            throw new LIMSRuntimeException("Error getting a QC layout", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<QcLayout> getActiveForTest(String testId, String testSectionId) {
        if (testId == null || testSectionId == null) {
            return List.of();
        }
        try {
            List<QcLayout> layouts = entityManager.unwrap(Session.class).createQuery(
                    "SELECT DISTINCT l FROM QcLayout l JOIN l.tests t WHERE l.active = true AND t.testId = :test"
                            + " AND l.testSectionId = :section",
                    QcLayout.class).setParameter("test", testId).setParameter("section", testSectionId).list();
            layouts.forEach(QcLayoutDAOImpl::initialize);
            return layouts.stream()
                    .sorted((a, b) -> a.getName().compareToIgnoreCase(b.getName()) != 0
                            ? a.getName().compareToIgnoreCase(b.getName())
                            : a.getId().compareTo(b.getId()))
                    .toList();
        } catch (RuntimeException e) {
            throw new LIMSRuntimeException("Error getting the QC layouts of a test", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<QcLayout> getActiveDefaultsOf(List<String> testIds, Long excludingLayoutId) {
        if (testIds == null || testIds.isEmpty()) {
            return List.of();
        }
        try {
            String hql = "SELECT DISTINCT l FROM QcLayout l JOIN l.tests t WHERE l.active = true"
                    + " AND t.defaultForTest = true AND t.testId IN (:tests)"
                    + (excludingLayoutId == null ? "" : " AND l.id <> :excluding");
            Query<QcLayout> query = entityManager.unwrap(Session.class).createQuery(hql, QcLayout.class)
                    .setParameterList("tests", testIds);
            if (excludingLayoutId != null) {
                query.setParameter("excluding", excludingLayoutId);
            }
            List<QcLayout> layouts = query.list();
            layouts.forEach(QcLayoutDAOImpl::initialize);
            return layouts;
        } catch (RuntimeException e) {
            throw new LIMSRuntimeException("Error getting the default QC layouts of tests", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Long getLayoutIdOfRun(Long runId) {
        if (runId == null) {
            return null;
        }
        try {
            List<?> rows = entityManager.unwrap(Session.class)
                    .createNativeQuery("SELECT batch.qc_layout_id FROM clinlims.result_run run"
                            + " JOIN clinlims.batch_workplan batch ON batch.id = run.batch_workplan_id"
                            + " WHERE run.id = :run AND batch.qc_layout_id IS NOT NULL")
                    .setParameter("run", runId).getResultList();
            return rows.isEmpty() ? null : ((Number) rows.get(0)).longValue();
        } catch (RuntimeException e) {
            throw new LIMSRuntimeException("Error getting the QC layout of a workplan run", e);
        }
    }

    private static void initialize(QcLayout layout) {
        layout.getSlots().size();
        layout.getTests().size();
    }
}
