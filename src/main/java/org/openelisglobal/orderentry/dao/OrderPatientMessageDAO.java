package org.openelisglobal.orderentry.dao;

import java.util.List;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.orderentry.valueholder.OrderPatientMessage;

public interface OrderPatientMessageDAO extends BaseDAO<OrderPatientMessage, Integer> {

    List<OrderPatientMessage> forSample(Integer sampleId);

    /**
     * Holds every other save of this order's patient messages until the calling
     * transaction ends, so two saves at once never both add the same test's row.
     */
    void lockOrder(Integer sampleId);

    /**
     * Records that a result's message reached the patient's outbox on one channel,
     * SMS or EMAIL. Recording it again changes nothing.
     */
    void recordResultSent(Integer analysisId, String channel);

    /**
     * Each result of the order whose message reached the patient's outbox, as pairs
     * of analysis id and channel.
     */
    List<String[]> resultsSent(Integer sampleId);
}
