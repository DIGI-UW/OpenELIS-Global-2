package org.openelisglobal.esig.daoimpl;

import java.util.Collection;
import java.util.List;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.esig.dao.ElectronicSignatureResultDAO;
import org.openelisglobal.esig.valueholder.ElectronicSignatureResult;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class ElectronicSignatureResultDAOImpl extends BaseDAOImpl<ElectronicSignatureResult, Long>
        implements ElectronicSignatureResultDAO {

    public ElectronicSignatureResultDAOImpl() {
        super(ElectronicSignatureResult.class);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ElectronicSignatureResult> findBySignatureIds(Collection<Long> signatureIds) {
        if (signatureIds == null || signatureIds.isEmpty()) {
            return List.of();
        }
        return entityManager.createQuery(
                "FROM ElectronicSignatureResult r WHERE r.electronicSignatureId IN (:ids) ORDER BY r.analysisId",
                ElectronicSignatureResult.class).setParameter("ids", signatureIds).getResultList();
    }
}
