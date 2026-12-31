package org.openelisglobal.microbiology.dao;

import java.sql.Timestamp;
import java.util.List;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.microbiology.valueholder.MicroIsolate;

public interface MicroIsolateDAO extends BaseDAO<MicroIsolate, String> {

    List<MicroIsolate> getWorkspace(String caseId);

    List<MicroIsolate> getByCaseId(String caseId);

    List<MicroIsolate> getByCaseIds(List<String> caseIds);

    List<MicroIsolate> getByAmendmentId(String amendmentId);

    List<MicroIsolate> getReferredBetween(Timestamp from, Timestamp to);
}
