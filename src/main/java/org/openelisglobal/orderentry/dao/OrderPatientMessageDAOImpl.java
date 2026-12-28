package org.openelisglobal.orderentry.dao;

import java.util.List;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.orderentry.valueholder.OrderPatientMessage;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class OrderPatientMessageDAOImpl extends BaseDAOImpl<OrderPatientMessage, Integer>
        implements OrderPatientMessageDAO {

    private static final int ORDER_PATIENT_MESSAGE_LOCK_NAMESPACE = 15061;

    public OrderPatientMessageDAOImpl() {
        super(OrderPatientMessage.class);
    }

    @Override
    @Transactional(readOnly = true)
    public List<OrderPatientMessage> forSample(Integer sampleId) {
        return getAllMatchingOrdered("sampleId", sampleId, "id", false);
    }

    @Override
    public void lockOrder(Integer sampleId) {
        try {
            entityManager.createNativeQuery("SELECT CAST(pg_advisory_xact_lock(:namespace, :sampleId) AS text)")
                    .setParameter("namespace", ORDER_PATIENT_MESSAGE_LOCK_NAMESPACE).setParameter("sampleId", sampleId)
                    .getSingleResult();
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in OrderPatientMessageDAOImpl lockOrder()", e);
        }
    }
}
