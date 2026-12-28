package org.openelisglobal.orderentry.dao;

import java.util.ArrayList;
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

    @Override
    public void recordResultSent(Integer analysisId, String channel) {
        try {
            entityManager
                    .createNativeQuery("INSERT INTO clinlims.order_patient_result_sent (analysis_id, channel)"
                            + " VALUES (:analysisId, :channel) ON CONFLICT DO NOTHING")
                    .setParameter("analysisId", analysisId).setParameter("channel", channel).executeUpdate();
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in OrderPatientMessageDAOImpl recordResultSent()", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<String[]> resultsSent(Integer sampleId) {
        try {
            List<?> rows = entityManager.createNativeQuery("SELECT CAST(r.analysis_id AS text), r.channel"
                    + " FROM clinlims.order_patient_result_sent r JOIN clinlims.analysis a ON a.id = r.analysis_id"
                    + " JOIN clinlims.sample_item si ON si.id = a.sampitem_id WHERE si.samp_id = :sampleId")
                    .setParameter("sampleId", sampleId).getResultList();
            List<String[]> sent = new ArrayList<>();
            for (Object row : rows) {
                Object[] columns = (Object[]) row;
                sent.add(new String[] { String.valueOf(columns[0]), String.valueOf(columns[1]) });
            }
            return sent;
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in OrderPatientMessageDAOImpl resultsSent()", e);
        }
    }
}
