package org.openelisglobal.containertype.daoimpl;

import java.util.Optional;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.containertype.dao.ContainerTypeDAO;
import org.openelisglobal.containertype.valueholder.ContainerType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class ContainerTypeDAOImpl extends BaseDAOImpl<ContainerType, Long> implements ContainerTypeDAO {

    /**
     * Joins a dictionary row {@code d} to its category and keeps the entries of the
     * Sample Container list, the one the environmental containers are imported
     * from.
     */
    private static final String SAMPLE_CONTAINER_ENTRY = " JOIN clinlims.dictionary_category dc"
            + " ON dc.id = d.dictionary_category_id WHERE dc.name = 'Sample Container'";

    public ContainerTypeDAOImpl() {
        super(ContainerType.class);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ContainerType> findByCode(String code) {
        return entityManager.createQuery("FROM ContainerType c WHERE upper(c.code) = upper(:code)", ContainerType.class)
                .setParameter("code", code).getResultList().stream().findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public int countSamplesUsing(ContainerType type) {
        Number count = (Number) entityManager
                .createNativeQuery("SELECT count(*) FROM clinlims.sample_item WHERE container_type_id = :id"
                        + " OR (container_type_id IS NULL AND (container = :name OR container IN"
                        + " (SELECT d.dict_entry FROM clinlims.dictionary d" + SAMPLE_CONTAINER_ENTRY
                        + " AND 'ENV-' || d.id = :code)))")
                .setParameter("id", type.getId()).setParameter("name", type.getName())
                .setParameter("code", type.getCode() == null ? "" : type.getCode()).getSingleResult();
        return count.intValue();
    }

    @Override
    public int importEnvironmentalDictionary() {
        int added = entityManager
                .createNativeQuery("INSERT INTO clinlims.container_type (id, code, name, is_active,"
                        + " edited, last_updated) SELECT nextval('clinlims.container_type_seq'), 'ENV-' || d.id,"
                        + " left(d.dict_entry, 120), d.is_active = 'Y', false, now() FROM clinlims.dictionary d"
                        + " JOIN clinlims.dictionary_category dc ON dc.id = d.dictionary_category_id"
                        + " WHERE dc.name = 'Sample Container'"
                        + " AND NOT EXISTS (SELECT 1 FROM clinlims.container_type ct WHERE ct.code = 'ENV-' || d.id)")
                .executeUpdate();
        entityManager.createNativeQuery("INSERT INTO clinlims.container_type_domain (container_type_id, domain)"
                + " SELECT ct.id, 'ENVIRONMENTAL' FROM clinlims.container_type ct JOIN clinlims.dictionary d"
                + " ON ct.code = 'ENV-' || d.id" + SAMPLE_CONTAINER_ENTRY
                + " AND NOT EXISTS (SELECT 1 FROM clinlims.container_type_domain x"
                + " WHERE x.container_type_id = ct.id AND x.domain = 'ENVIRONMENTAL')").executeUpdate();
        return added;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isSampleContainerEntryCode(String code) {
        if (code == null || !code.startsWith("ENV-")) {
            return false;
        }
        Number count = (Number) entityManager.createNativeQuery(
                "SELECT count(*) FROM clinlims.dictionary d" + SAMPLE_CONTAINER_ENTRY + " AND 'ENV-' || d.id = :code")
                .setParameter("code", code).getSingleResult();
        return count.intValue() > 0;
    }
}
