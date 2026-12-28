package org.openelisglobal.orderentry.dao;

import java.util.List;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.orderentry.valueholder.OrderPatientMessageEvent;

public interface OrderPatientMessageEventDAO extends BaseDAO<OrderPatientMessageEvent, Integer> {

    /** The order's ticks and unticks, oldest first. */
    List<OrderPatientMessageEvent> forSample(Integer sampleId);
}
