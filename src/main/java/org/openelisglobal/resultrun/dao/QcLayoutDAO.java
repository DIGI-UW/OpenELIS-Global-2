package org.openelisglobal.resultrun.dao;

import java.util.List;
import java.util.Optional;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.resultrun.valueholder.QcLayout;

public interface QcLayoutDAO extends BaseDAO<QcLayout, Long> {

    /** Every layout, active or not, with its slots and tests, by name. */
    List<QcLayout> getAllWithDetails();

    /** A layout with its slots and tests. */
    Optional<QcLayout> getWithDetails(Long id);

    /** The active layouts of a lab unit that apply to a test, by name. */
    List<QcLayout> getActiveForTest(String testId, String testSectionId);

    /**
     * The active layouts other than the given one that are the default of any of
     * the given tests.
     */
    List<QcLayout> getActiveDefaultsOf(List<String> testIds, Long excludingLayoutId);

    /** The QC layout chosen for the batch of a workplan run, or null. */
    Long getLayoutIdOfRun(Long runId);
}
