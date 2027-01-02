package org.openelisglobal.analyzer.dao;

import java.util.List;
import org.openelisglobal.analyzer.valueholder.AnalyzerServiceRemoval;
import org.openelisglobal.common.dao.BaseDAO;

public interface AnalyzerServiceRemovalDAO extends BaseDAO<AnalyzerServiceRemoval, String> {

    /** Every removal not yet returned to service, one at most per instrument. */
    List<AnalyzerServiceRemoval> findOpen();
}
