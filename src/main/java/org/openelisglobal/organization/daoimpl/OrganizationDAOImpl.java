/**
 * The contents of this file are subject to the Mozilla Public License Version 1.1 (the "License");
 * you may not use this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.mozilla.org/MPL/
 *
 * <p>Software distributed under the License is distributed on an "AS IS" basis, WITHOUT WARRANTY OF
 * ANY KIND, either express or implied. See the License for the specific language governing rights
 * and limitations under the License.
 *
 * <p>The Original Code is OpenELIS code.
 *
 * <p>Copyright (C) The Minnesota Department of Health. All Rights Reserved.
 */
package org.openelisglobal.organization.daoimpl;

import jakarta.persistence.TypedQuery;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.commons.beanutils.PropertyUtils;
import org.apache.commons.validator.GenericValidator;
import org.hibernate.HibernateException;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.StringUtil;
import org.openelisglobal.organization.dao.OrganizationDAO;
import org.openelisglobal.organization.valueholder.Organization;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * @author diane benz
 */
@Component
@Transactional
public class OrganizationDAOImpl extends BaseDAOImpl<Organization, String> implements OrganizationDAO {

    public OrganizationDAOImpl() {
        super(Organization.class);
    }

    @Override
    @Transactional(readOnly = true)
    public void getData(Organization organization) throws LIMSRuntimeException {
        try {
            Organization org = entityManager.find(Organization.class, organization.getId());
            if (org != null) {
                PropertyUtils.copyProperties(organization, org);
            } else {
                // bugzilla 1366
                organization.setId(null);
            }
        } catch (IllegalAccessException | InvocationTargetException | NoSuchMethodException e) {
            // bugzilla 2154
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in Organization getData()", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<Organization> getAllOrganizations() throws LIMSRuntimeException {
        List<Organization> list;
        try {
            String sql = "from Organization";
            TypedQuery<Organization> query = entityManager.createQuery(sql, Organization.class);
            list = query.getResultList();
        } catch (RuntimeException e) {
            // bugzilla 2154
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in Organization getAllOrganizations()", e);
        }

        return list;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Organization> getPageOfOrganizations(int startingRecNo) throws LIMSRuntimeException {
        List<Organization> list;
        try {
            // calculate maxRow to be one more than the page size
            int endingRecNo = startingRecNo
                    + (Integer.parseInt(ConfigurationProperties.getInstance().getPropertyValue("page.defaultPageSize"))
                            + 1);

            // bugzilla 1399
            String sql = "from Organization o order by o.organizationName";
            TypedQuery<Organization> query = entityManager.createQuery(sql, Organization.class);
            query.setFirstResult(startingRecNo - 1);
            query.setMaxResults(endingRecNo - 1);

            list = query.getResultList();
        } catch (RuntimeException e) {
            // bugzilla 2154
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in Organization getPageOfOrganizations()", e);
        }

        return list;
    }

    // bugzilla 2372
    @Override
    @Transactional(readOnly = true)
    public List<Organization> getPagesOfSearchedOrganizations(int startingRecNo, String searchString)
            throws LIMSRuntimeException {
        List<Organization> list;
        String wildCard = "*";
        String newSearchStr;
        String sql;

        try {
            int endingRecNo = startingRecNo
                    + (Integer.parseInt(ConfigurationProperties.getInstance().getPropertyValue("page.defaultPageSize"))
                            + 1);
            int wCdPosition = searchString.indexOf(wildCard);

            if (wCdPosition == -1) // no wild card looking for exact match
            {
                newSearchStr = searchString.toLowerCase().trim();
                sql = "from Organization o where trim(lower (o.organizationName)) = :param  order by"
                        + " o.organizationName";
            } else {
                newSearchStr = searchString.replace(wildCard, "%").toLowerCase().trim();
                sql = "from Organization o where trim(lower (o.organizationName)) like :param  order by"
                        + " o.organizationName";
            }
            TypedQuery<Organization> query = entityManager.createQuery(sql, Organization.class);
            query.setParameter("param", newSearchStr);
            query.setFirstResult(startingRecNo - 1);
            query.setMaxResults(endingRecNo - 1);

            list = query.getResultList();
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in OrganizationDAOImpl getPageOfSearchedOrganizations()", e);
        }

        return list;
    }
    // end bugzilla 2372

    public Organization readOrganization(String idString) {
        Organization org = null;
        try {
            org = entityManager.find(Organization.class, idString);
        } catch (RuntimeException e) {
            // bugzilla 2154
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in Organization readOrganization()", e);
        }

        return org;
    }

    // this is for autocomplete
    @Override
    @Transactional(readOnly = true)
    public List<Organization> getOrganizations(String filter) throws LIMSRuntimeException {
        List<Organization> list;
        try {
            String sql = "from Organization o where upper(o.organizationName) like upper(:param) and"
                    + " o.isActive='Y' order by upper(o.organizationName)";
            TypedQuery<Organization> query = entityManager.createQuery(sql, Organization.class);
            query.setParameter("param", filter + "%");

            list = query.getResultList();
        } catch (RuntimeException e) {
            // bugzilla 2154
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in Organization getOrganizations(String filter)", e);
        }

        return list;
    }

    @Override
    @Transactional(readOnly = true)
    public Organization getActiveOrganizationByName(Organization organization, boolean ignoreCase)
            throws LIMSRuntimeException {
        String sql = null;
        try {
            if (ignoreCase) {
                sql = "from Organization o where trim(lower(o.organizationName)) = :param and o.isActive='Y'";
            } else {
                sql = "from Organization o where o.organizationName = :param and o.isActive='Y'";
            }

            TypedQuery<Organization> query = entityManager.createQuery(sql, Organization.class);
            if (ignoreCase) {
                query.setParameter("param", organization.getOrganizationName().trim().toLowerCase());
            } else {
                query.setParameter("param", organization.getOrganizationName());
            }

            List<Organization> list = query.getResultList();
            Organization org = null;
            if (list.size() > 0) {
                org = list.get(0);
            }

            return org;

        } catch (RuntimeException e) {
            // bugzilla 2154
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in Organization getActiveOrganizationByName()", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<Organization> getActiveOrganizations() throws LIMSRuntimeException {
        String sql = null;
        try {
            sql = "from Organization o where o.isActive='Y'";

            TypedQuery<Organization> query = entityManager.createQuery(sql, Organization.class);
            List<Organization> list = query.getResultList();

            return list;

        } catch (RuntimeException e) {
            // bugzilla 2154
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in Organization getActiveOrganizations()", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Organization getOrganizationByName(Organization organization, boolean ignoreCase)
            throws LIMSRuntimeException {
        String sql = null;
        try {
            if (ignoreCase) {
                sql = "from Organization o where trim(lower(o.organizationName)) = :param";
            } else {
                sql = "from Organization o where o.organizationName = :param";
            }

            TypedQuery<Organization> query = entityManager.createQuery(sql, Organization.class);
            if (ignoreCase) {
                query.setParameter("param", organization.getOrganizationName().trim().toLowerCase());
            } else {
                query.setParameter("param", organization.getOrganizationName());
            }

            List<Organization> list = query.getResultList();
            Organization org = null;
            if (list.size() > 0) {
                org = list.get(0);
            }

            return org;

        } catch (RuntimeException e) {
            // bugzilla 2154
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in Organization getOrganizationByName()", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Organization getOrganizationByShortName(String shortName, boolean ignoreCase) throws LIMSRuntimeException {
        String sql = null;
        try {
            if (ignoreCase) {
                sql = "from Organization o where trim(lower(o.shortName)) = :param";
            } else {
                sql = "from Organization o where o.shortName = :param";
            }

            TypedQuery<Organization> query = entityManager.createQuery(sql, Organization.class);
            if (ignoreCase) {
                query.setParameter("param", shortName.trim().toLowerCase());
            } else {
                query.setParameter("param", shortName);
            }

            List<Organization> list = query.getResultList();
            Organization org = null;
            if (list.size() > 0) {
                org = list.get(0);
            }

            return org;

        } catch (RuntimeException e) {
            // bugzilla 2154
            LogEvent.logError(e.toString(), e);
            throw new LIMSRuntimeException("Error in Organization getOrganizationByShortName()", e);
        }
    }

    // bugzilla 2069
    @Override
    @Transactional(readOnly = true)
    public Organization getOrganizationByLocalAbbreviation(Organization organization, boolean ignoreCase)
            throws LIMSRuntimeException {
        String sql = null;
        try {
            if (ignoreCase) {
                sql = "from Organization o where trim(lower(o.organizationLocalAbbreviation)) = :param and"
                        + " o.isActive='Y'";
            } else {
                sql = "from Organization o where o.organizationLocalAbbreviation = :param and o.isActive='Y'";
            }

            TypedQuery<Organization> query = entityManager.createQuery(sql, Organization.class);
            if (ignoreCase) {
                query.setParameter("param", organization.getOrganizationLocalAbbreviation().trim().toLowerCase());
            } else {
                query.setParameter("param", organization.getOrganizationLocalAbbreviation());
            }

            List<Organization> list = query.getResultList();
            Organization org = null;
            if (list.size() > 0) {
                org = list.get(0);
            }

            return org;

        } catch (RuntimeException e) {
            // bugzilla 2154
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in Organization getOrganizationByLocalAbbreviation()", e);
        }
    }

    // bugzilla 1411
    @Override
    @Transactional(readOnly = true)
    public Integer getTotalOrganizationCount() throws LIMSRuntimeException {
        return getCount();
    }

    @Override
    public boolean duplicateOrganizationExists(Organization organization) throws LIMSRuntimeException {
        try {

            List<Organization> list = new ArrayList<>();

            // only check if the test to be inserted/updated is active
            if (organization.getIsActive().equalsIgnoreCase(IActionConstants.YES)) {
                // not case sensitive hemolysis and Hemolysis are considered
                // duplicates
                String sql = "from Organization o where ((trim(lower(o.organizationName))) = :organizationName and"
                        + " ((:parentOrgId is null and o.organization is null) or o.organization.id ="
                        + " :parentOrgId) and o.isActive='Y' and o.id != :orgId)";
                TypedQuery<Organization> query = entityManager.createQuery(sql, Organization.class);
                // initialize with 0 (for new records where no id has been generated yet
                String orgId = "0";
                if (!StringUtil.isNullorNill(organization.getId())) {
                    orgId = organization.getId();
                }
                if (organization.getOrganization() != null
                        && !StringUtil.isNullorNill(organization.getOrganization().getId())) {
                    query.setParameter("parentOrgId", organization.getOrganization().getId());
                } else {
                    query.setParameter("parentOrgId", (String) null);
                }

                LogEvent.logDebug(this.getClass().getSimpleName(), "duplicateOrganizationExists", "org id is " + orgId);
                query.setParameter("orgId", orgId);
                query.setParameter("organizationName", organization.getOrganizationName().trim().toLowerCase());

                list = query.getResultList();
            }

            if (list.size() > 0) {
                return true;
            } else {
                return false;
            }

        } catch (RuntimeException e) {
            // bugzilla 2154
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in duplicateOrganizationExists()", e);
        }
    }

    // bugzilla 2372 get total searched results
    @Override
    @Transactional(readOnly = true)
    public Integer getTotalSearchedOrganizationCount(String searchString) throws LIMSRuntimeException {

        String wildCard = "*";
        String newSearchStr;
        String sql;
        Integer count = null;

        try {

            int wCdPosition = searchString.indexOf(wildCard);

            if (wCdPosition == -1) // no wild card looking for exact match
            {
                newSearchStr = searchString.toLowerCase().trim();
                sql = "select count (*) from Organization o where trim(lower (o.organizationName)) = :param ";
            } else {
                newSearchStr = searchString.replace(wildCard, "%").toLowerCase().trim();
                sql = "select count (*) from Organization o where trim(lower (o.organizationName)) like" + " :param ";
            }
            TypedQuery<Long> query = entityManager.createQuery(sql, Long.class);
            query.setParameter("param", newSearchStr);

            List<Long> results = query.getResultList();
            if (results != null && results.get(0) != null) {
                if (results.get(0) != null) {
                    count = results.get(0).intValue();
                }
            }

        } catch (RuntimeException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in OrganizationDAOImpl getTotalSearchedOrganizations()", e);
        }

        return count;
    }
    // end bugzilla 2372

    /**
     * @see org.openelisglobal.organization.dao.OrganizationDAO#getOrganizationsByOrgTypeName(java.lang.String,
     *      java.lang.String[])
     */
    @Override
    @Transactional(readOnly = true)
    public List<Organization> getOrganizationsByTypeName(String orderByProperty, String... typeNames) {
        try {
            String sql = "SELECT o FROM Organization o INNER JOIN o.organizationTypes ot WHERE ot.name IN (:names)"
                    + " ";
            sql += " AND o.isActive = 'Y' ";
            if (null != orderByProperty && columnNameIsInjectionSafe(orderByProperty)) {
                sql += " ORDER BY o." + orderByProperty;
            }
            TypedQuery<Organization> query = entityManager.createQuery(sql, Organization.class);
            query.setParameter("names", List.of(typeNames));

            List<Organization> orgs = query.getResultList();
            return orgs;
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in OrganizationType getOrganizationTypeByName()", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<Organization> getOrganizationsByTypeNameAndLeadingChars(String partialName, String typeName) {

        try {
            String sql = "SELECT o FROM Organization AS o INNER JOIN o.organizationTypes AS ot WHERE ot.name ="
                    + " :typeName  AND o.isActive = 'Y' AND upper(o.organizationName) like"
                    + " upper(:partialName) order by upper(o.organizationName)";
            TypedQuery<Organization> query = entityManager.createQuery(sql, Organization.class);
            query.setParameter("typeName", typeName);
            query.setParameter("partialName", partialName + "%");

            List<Organization> orgs = query.getResultList();
            return orgs;
        } catch (RuntimeException e) {
            handleException(e, "getOrganizationsByTypeNameAndLeadingChars");
        }

        return null;
    }

    @Override
    @Transactional(readOnly = true)
    public Organization getOrganizationById(String organizationId) throws LIMSRuntimeException {
        if (!GenericValidator.isBlankOrNull(organizationId)) {
            String sql = "from Organization o where o.id = :organizationId";

            try {
                TypedQuery<Organization> query = entityManager.createQuery(sql, Organization.class);
                query.setParameter("organizationId", organizationId);
                Organization organization = query.getResultStream().findFirst().orElse(null);

                return organization;
            } catch (HibernateException e) {
                handleException(e, "getOrganizationById");
            }
        }

        return null;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Organization> getOrganizationsByParentId(String parentId) throws LIMSRuntimeException {
        if (GenericValidator.isBlankOrNull(parentId)) {
            return new ArrayList<>();
        }

        String sql = "from Organization o where o.organization.id = :parentId order by o.id";

        try {
            TypedQuery<Organization> query = entityManager.createQuery(sql, Organization.class);
            query.setParameter("parentId", parentId);
            List<Organization> orgs = query.getResultList();

            return orgs;
        } catch (HibernateException e) {
            handleException(e, "getOrganizationsByParentId");
        }

        return null;
    }

    @Override
    public Organization getOrganizationByFhirId(String uuid) {
        if (GenericValidator.isBlankOrNull(uuid)) {
            return null;
        }

        String sql = "from Organization o where o.fhirUuid = :uuid";

        try {
            TypedQuery<Organization> query = entityManager.createQuery(sql, Organization.class);
            query.setParameter("uuid", UUID.fromString(uuid));
            List<Organization> list = query.getResultList();
            Organization org = null;
            if (list.size() > 0) {
                org = list.get(0);
            }

            return org;
        } catch (HibernateException e) {
            handleException(e, "getOrganizationByFhirId");
        }

        return null;
    }

    @Override
    public Organization getOrganizationByCode(String code) {
        if (GenericValidator.isBlankOrNull(code)) {
            return null;
        }

        String sql = "from Organization o where o.code = :code";

        try {
            TypedQuery<Organization> query = entityManager.createQuery(sql, Organization.class);
            query.setParameter("code", code);
            List<Organization> list = query.getResultList();
            if (!list.isEmpty()) {
                return list.get(0);
            }
            return null;
        } catch (HibernateException e) {
            handleException(e, "getOrganizationByCode");
        }

        return null;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Organization> getAllWithTypes() throws LIMSRuntimeException {
        try {
            return entityManager.createQuery(
                    "select distinct o from Organization o left join fetch o.organizationTypes order by o.id",
                    Organization.class).getResultList();
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in Organization getAllWithTypes()", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<Organization> getChildrenWithTypes(String parentId) throws LIMSRuntimeException {
        if (GenericValidator.isBlankOrNull(parentId)) {
            return new ArrayList<>();
        }
        try {
            TypedQuery<Organization> query = entityManager.createQuery(
                    "select distinct o from Organization o left join fetch o.organizationTypes where"
                            + " o.organization.id = :parentId and o.id <> :parentId order by o.organizationName",
                    Organization.class);
            query.setParameter("parentId", parentId);
            return query.getResultList();
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in Organization getChildrenWithTypes()", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<Organization> getByTypeIdWithTypes(String typeId) throws LIMSRuntimeException {
        try {
            TypedQuery<Organization> query = entityManager.createQuery(
                    "select distinct o from Organization o left join fetch o.organizationTypes where o.id in"
                            + " (select o2.id from Organization o2 join o2.organizationTypes t where t.id = :typeId)"
                            + " order by o.organizationName",
                    Organization.class);
            query.setParameter("typeId", typeId);
            return query.getResultList();
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in Organization getByTypeIdWithTypes()", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Long> countActiveChildren(Collection<String> parentIds) throws LIMSRuntimeException {
        Map<String, Long> counts = new HashMap<>();
        if (parentIds == null || parentIds.isEmpty()) {
            return counts;
        }
        try {
            List<Object[]> rows = entityManager.createQuery(
                    "select o.organization.id, count(o) from Organization o where o.organization.id in (:ids) and"
                            + " o.id <> o.organization.id and o.isActive = 'Y' group by o.organization.id",
                    Object[].class).setParameter("ids", new ArrayList<>(parentIds)).getResultList();
            for (Object[] row : rows) {
                counts.put(String.valueOf(row[0]), ((Number) row[1]).longValue());
            }
            return counts;
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in Organization countActiveChildren()", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<Organization> searchAreas(String text, int limit) throws LIMSRuntimeException {
        try {
            TypedQuery<Organization> query = entityManager.createQuery(
                    "select distinct o from Organization o left join fetch o.organizationTypes where o.id in"
                            + " (select o2.id from Organization o2 join o2.organizationTypes t where t.hierarchyLevel"
                            + " > 0 and (lower(o2.organizationName) like :text or lower(o2.code) like :text))"
                            + " order by o.organizationName",
                    Organization.class);
            query.setParameter("text", "%" + text.trim().toLowerCase() + "%");
            query.setMaxResults(limit);
            return query.getResultList();
        } catch (RuntimeException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in Organization searchAreas()", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<Organization> searchOrganizationsWithTypes(String filter) throws LIMSRuntimeException {
        List<Organization> list;
        try {
            String sql = "FROM Organization o " + "WHERE upper(o.organizationName) LIKE upper(:param) "
                    + "AND o.isActive='Y' " + "ORDER BY upper(o.organizationName)";
            TypedQuery<Organization> query = entityManager.createQuery(sql, Organization.class);
            query.setParameter("param", "%" + filter + "%");
            query.setMaxResults(100); // Limit results for performance

            list = query.getResultList();

            // Force initialization of all organization types and parent chain within the
            // transaction
            // This supports any number of hierarchy levels
            for (Organization org : list) {
                initializeOrganizationHierarchy(org, new HashSet<String>());
            }
        } catch (RuntimeException e) {
            LogEvent.logError(this.getClass().getSimpleName(), "searchOrganizationsWithTypes", e.getMessage());
            throw new LIMSRuntimeException("Error in Organization searchOrganizationsWithTypes()", e);
        }

        return list;
    }

    /**
     * Recursively initialize organization types and parent hierarchy. Supports any
     * number of levels.
     */
    private void initializeOrganizationHierarchy(Organization org, Set<String> visitedIds) {
        if (org == null || visitedIds.contains(org.getId())) {
            return;
        }

        visitedIds.add(org.getId());
        // Initialize organization types
        if (org.getOrganizationTypes() != null) {
            org.getOrganizationTypes().size();
        }
        // Recursively initialize parent
        if (org.getOrganization() != null) {
            initializeOrganizationHierarchy(org.getOrganization(), visitedIds);
        }
    }
}
