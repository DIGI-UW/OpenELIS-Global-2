package org.openelisglobal.analyzer.dao;

import java.util.List;
import org.openelisglobal.analyzer.valueholder.AnalyzerServiceStatusChange;
import org.openelisglobal.common.dao.BaseDAO;

public interface AnalyzerServiceStatusChangeDAO extends BaseDAO<AnalyzerServiceStatusChange, String> {

    /** The newest recorded change of every instrument that has one. */
    List<AnalyzerServiceStatusChange> findLatestPerAnalyzer();

    /** An instrument's recorded changes, newest first. */
    List<AnalyzerServiceStatusChange> findByAnalyzer(String analyzerId);
}
