package org.openelisglobal.textmacro.daoimpl;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.textmacro.dao.TextMacroDAO;
import org.openelisglobal.textmacro.valueholder.TextMacro;
import org.openelisglobal.textmacro.valueholder.TextMacroCategory;
import org.openelisglobal.textmacro.valueholder.TextMacroContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class TextMacroDAOImpl extends BaseDAOImpl<TextMacro, String> implements TextMacroDAO {

    public TextMacroDAOImpl() {
        super(TextMacro.class);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TextMacro> findByCode(String code) {
        Query<TextMacro> query = entityManager.unwrap(Session.class).createQuery(
                "select distinct m from TextMacro m left join fetch m.contexts" + " where m.code = :code",
                TextMacro.class);
        query.setParameter("code", code);
        return query.list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TextMacro> findActiveForContext(TextMacroContext context) {
        Query<TextMacro> query = entityManager.unwrap(Session.class)
                .createQuery("select m from TextMacro m where m.active = true and " + offeredIn(context)
                        + " order by lower(m.code) asc", TextMacro.class);
        setContextParameters(query, context);
        return query.list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TextMacro> search(String search, TextMacroContext context, TextMacroCategory category, String status,
            String source, String sort, int offset, int limit) {
        String hql = "select m from TextMacro m" + where(search, context, category, status, source) + orderBy(sort);
        Query<TextMacro> query = entityManager.unwrap(Session.class).createQuery(hql, TextMacro.class);
        setParameters(query, search, context, category, status);
        query.setFirstResult(offset);
        query.setMaxResults(limit);
        return query.list();
    }

    @Override
    @Transactional(readOnly = true)
    public long countSearch(String search, TextMacroContext context, TextMacroCategory category, String status,
            String source) {
        Query<Long> query = entityManager.unwrap(Session.class).createQuery(
                "select count(distinct m.id) from TextMacro m" + where(search, context, category, status, source),
                Long.class);
        setParameters(query, search, context, category, status);
        return query.getSingleResult();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TextMacro> findAllWithContexts() {
        return entityManager.unwrap(Session.class)
                .createQuery("select distinct m from TextMacro m left join fetch m.contexts order by m.code asc",
                        TextMacro.class)
                .list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TextMacro> findByIdsWithContexts(Set<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        Query<TextMacro> query = entityManager.unwrap(Session.class).createQuery(
                "select distinct m from TextMacro m left join fetch m.contexts where m.id in :ids order by m.code asc",
                TextMacro.class);
        query.setParameter("ids", ids);
        return query.list();
    }

    private String where(String search, TextMacroContext context, TextMacroCategory category, String status,
            String source) {
        StringBuilder hql = new StringBuilder(" where 1 = 1");
        if (search != null && !search.isBlank()) {
            hql.append(" and (lower(m.code) like :search or lower(m.expansionText) like :search)");
        }
        if (context != null) {
            hql.append(" and ").append(offeredIn(context));
        }
        if (category != null) {
            hql.append(" and m.category = :category");
        }
        if (!"ALL".equals(status)) {
            hql.append(" and m.active = :active");
        }
        if ("PACKAGED".equals(source)) {
            hql.append(" and m.packageName is not null");
        } else if ("LOCAL".equals(source)) {
            hql.append(" and m.packageName is null");
        }
        return hql.toString();
    }

    private void setParameters(Query<?> query, String search, TextMacroContext context, TextMacroCategory category,
            String status) {
        if (search != null && !search.isBlank()) {
            query.setParameter("search", "%" + search.toLowerCase(Locale.ROOT) + "%");
        }
        if (context != null) {
            setContextParameters(query, context);
        }
        if (category != null) {
            query.setParameter("category", category);
        }
        if (!"ALL".equals(status)) {
            query.setParameter("active", "ACTIVE".equals(status));
        }
    }

    private String offeredIn(TextMacroContext context) {
        if (context.getCategories().isEmpty()) {
            return ":context member of m.contexts";
        }
        return "(:context member of m.contexts or m.category in (:contextCategories))";
    }

    private void setContextParameters(Query<?> query, TextMacroContext context) {
        query.setParameter("context", context);
        if (!context.getCategories().isEmpty()) {
            query.setParameterList("contextCategories", context.getCategories());
        }
    }

    private String orderBy(String sort) {
        if ("code:desc".equals(sort)) {
            return " order by lower(m.code) desc";
        }
        if ("updated:asc".equals(sort)) {
            return " order by m.lastupdated asc, lower(m.code) asc";
        }
        if ("updated:desc".equals(sort)) {
            return " order by m.lastupdated desc, lower(m.code) asc";
        }
        return " order by lower(m.code) asc";
    }
}
