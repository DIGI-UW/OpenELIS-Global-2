package org.openelisglobal.orderentry.dao;

import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.orderentry.valueholder.OrderPatientMessageAsked;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class OrderPatientMessageAskedDAOImpl extends BaseDAOImpl<OrderPatientMessageAsked, Integer>
        implements OrderPatientMessageAskedDAO {

    public OrderPatientMessageAskedDAOImpl() {
        super(OrderPatientMessageAsked.class);
    }
}
