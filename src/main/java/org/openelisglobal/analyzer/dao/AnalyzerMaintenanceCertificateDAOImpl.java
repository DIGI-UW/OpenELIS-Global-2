package org.openelisglobal.analyzer.dao;

import org.openelisglobal.analyzer.valueholder.AnalyzerMaintenanceCertificate;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class AnalyzerMaintenanceCertificateDAOImpl extends BaseDAOImpl<AnalyzerMaintenanceCertificate, String>
        implements AnalyzerMaintenanceCertificateDAO {

    public AnalyzerMaintenanceCertificateDAOImpl() {
        super(AnalyzerMaintenanceCertificate.class);
    }
}
