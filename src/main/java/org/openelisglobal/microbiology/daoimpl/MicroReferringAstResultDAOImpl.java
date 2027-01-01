package org.openelisglobal.microbiology.daoimpl;

import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.microbiology.dao.MicroReferringAstResultDAO;
import org.openelisglobal.microbiology.valueholder.MicroReferringAstResult;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class MicroReferringAstResultDAOImpl extends BaseDAOImpl<MicroReferringAstResult, String>
        implements MicroReferringAstResultDAO {

    public MicroReferringAstResultDAOImpl() {
        super(MicroReferringAstResult.class);
    }
}
