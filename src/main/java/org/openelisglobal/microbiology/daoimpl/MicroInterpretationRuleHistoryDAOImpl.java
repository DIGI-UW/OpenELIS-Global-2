package org.openelisglobal.microbiology.daoimpl;

import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.microbiology.dao.MicroInterpretationRuleHistoryDAO;
import org.openelisglobal.microbiology.valueholder.MicroInterpretationRuleHistory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class MicroInterpretationRuleHistoryDAOImpl extends BaseDAOImpl<MicroInterpretationRuleHistory, String>
        implements MicroInterpretationRuleHistoryDAO {

    public MicroInterpretationRuleHistoryDAOImpl() {
        super(MicroInterpretationRuleHistory.class);
    }
}
