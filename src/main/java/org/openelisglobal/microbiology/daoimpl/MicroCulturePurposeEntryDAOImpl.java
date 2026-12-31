package org.openelisglobal.microbiology.daoimpl;

import java.util.List;
import java.util.Optional;
import org.hibernate.Session;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.microbiology.dao.MicroCulturePurposeEntryDAO;
import org.openelisglobal.microbiology.valueholder.MicroCulturePurposeEntry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class MicroCulturePurposeEntryDAOImpl extends BaseDAOImpl<MicroCulturePurposeEntry, String>
        implements MicroCulturePurposeEntryDAO {

    public MicroCulturePurposeEntryDAOImpl() {
        super(MicroCulturePurposeEntry.class);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroCulturePurposeEntry> getActive(boolean environmental) {
        return entityManager.unwrap(Session.class)
                .createQuery(
                        "from MicroCulturePurposeEntry p where p.isActive = 'Y' and p.environmental = :environmental"
                                + " order by p.sortOrder, p.displayName",
                        MicroCulturePurposeEntry.class)
                .setParameter("environmental", environmental).list();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<MicroCulturePurposeEntry> getByCode(String code) {
        return entityManager.unwrap(Session.class)
                .createQuery("from MicroCulturePurposeEntry p where p.code = :code", MicroCulturePurposeEntry.class)
                .setParameter("code", code).uniqueResultOptional();
    }

    @Override
    public long countCases(String code) {
        return entityManager.unwrap(Session.class)
                .createQuery("select count(c) from MicroCase c where c.culturePurpose = :code", Long.class)
                .setParameter("code", code).uniqueResult();
    }
}
