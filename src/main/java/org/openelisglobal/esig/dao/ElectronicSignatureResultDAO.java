package org.openelisglobal.esig.dao;

import java.util.Collection;
import java.util.List;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.esig.valueholder.ElectronicSignatureResult;

public interface ElectronicSignatureResultDAO extends BaseDAO<ElectronicSignatureResult, Long> {

    /** Every result recorded as released under the e-signatures. */
    List<ElectronicSignatureResult> findBySignatureIds(Collection<Long> signatureIds);
}
