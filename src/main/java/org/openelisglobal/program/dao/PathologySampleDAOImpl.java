package org.openelisglobal.program.dao;

import jakarta.persistence.LockModeType;
import java.sql.Timestamp;
import java.util.List;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.program.valueholder.pathology.PathologyRequest.RequestStatus;
import org.openelisglobal.program.valueholder.pathology.PathologySample;
import org.openelisglobal.program.valueholder.pathology.PathologySample.PathologyStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class PathologySampleDAOImpl extends BaseDAOImpl<PathologySample, Integer> implements PathologySampleDAO {
    PathologySampleDAOImpl() {
        super(PathologySample.class);
    }

    @Override
    public List<PathologySample> getWithStatus(List<PathologyStatus> statuses) {
        String sql = "from PathologySample ps where status in (:statuses)";
        Query<PathologySample> query = entityManager.unwrap(Session.class).createQuery(sql, PathologySample.class);
        query.setParameterList("statuses", statuses);
        List<PathologySample> list = query.list();

        return list;
    }

    @Override
    public Long getCountWithStatus(List<PathologyStatus> statuses) {
        String sql = "select count(*) from PathologySample ps where status in (:statuses)";
        Query<Long> query = entityManager.unwrap(Session.class).createQuery(sql, Long.class);
        query.setParameterList("statuses", statuses);
        Long count = query.uniqueResult();

        return count;
    }

    @Override
    @Transactional(readOnly = true)
    public Long getCountWithOpenRequests() {
        String sql = "select count(distinct ps.id) from PathologySample ps join ps.requests r where r.status = :status";
        Query<Long> query = entityManager.unwrap(Session.class).createQuery(sql, Long.class);
        query.setParameter("status", RequestStatus.OPENED);
        Long count = query.uniqueResult();

        return count;
    }

    @Override
    public List<PathologySample> searchWithStatusAndAccesionNumber(List<PathologyStatus> statuses, String labNumber) {
        String sql = "from PathologySample ps where ps.status in (:statuses) and ps.sample.accessionNumber ="
                + " :labNumber";
        Query<PathologySample> query = entityManager.unwrap(Session.class).createQuery(sql, PathologySample.class);
        query.setParameterList("statuses", statuses);
        query.setParameter("labNumber", labNumber);
        List<PathologySample> list = query.list();

        return list;
    }

    @Override
    public Long getCountWithStatusBetweenDates(List<PathologyStatus> statuses, Timestamp from, Timestamp to) {
        String sql = "select count(*) from PathologySample ps where ps.status in (:statuses) and ps.lastupdated"
                + " between :datefrom and :dateto";
        Query<Long> query = entityManager.unwrap(Session.class).createQuery(sql, Long.class);
        query.setParameterList("statuses", statuses);
        query.setParameter("datefrom", from);
        query.setParameter("dateto", to);
        Long count = query.uniqueResult();
        return count;
    }

    @Override
    @Transactional(readOnly = true)
    public PathologySample getCaseOfBlock(Integer blockId) {
        Query<PathologySample> query = entityManager.unwrap(Session.class).createQuery(
                "select ps from PathologySample ps join ps.blocks b where b.id = :id", PathologySample.class);
        query.setParameter("id", blockId);
        return query.list().stream().findFirst().orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public PathologySample getCaseOfSlide(Integer slideId) {
        Query<PathologySample> query = entityManager.unwrap(Session.class).createQuery(
                "select ps from PathologySample ps join ps.slides s where s.id = :id", PathologySample.class);
        query.setParameter("id", slideId);
        return query.list().stream().findFirst().orElse(null);
    }

    @Override
    public List<PathologySample> searchWithStatusAndTerm(List<PathologyStatus> statuses, String term) {
        String sql = "from PathologySample ps where ps.status in (:statuses) and " + CaseSearchTerms.clause("ps", term);
        Query<PathologySample> query = entityManager.unwrap(Session.class).createQuery(sql, PathologySample.class);
        query.setParameterList("statuses", statuses);
        CaseSearchTerms.bind(query, term);
        return query.list();
    }

    @Override
    public void forceVersionIncrement(PathologySample pathologySample) {
        entityManager.lock(pathologySample, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
    }
}
