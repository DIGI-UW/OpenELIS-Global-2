package org.openelisglobal.orderentry.dao;

import java.util.List;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.orderentry.valueholder.OrderPatientMessageEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class OrderPatientMessageEventDAOImpl extends BaseDAOImpl<OrderPatientMessageEvent, Integer>
        implements OrderPatientMessageEventDAO {

    public OrderPatientMessageEventDAOImpl() {
        super(OrderPatientMessageEvent.class);
    }

    @Override
    @Transactional(readOnly = true)
    public List<OrderPatientMessageEvent> forSample(Integer sampleId) {
        return getAllMatchingOrdered("sampleId", sampleId, "id", false);
    }
}
