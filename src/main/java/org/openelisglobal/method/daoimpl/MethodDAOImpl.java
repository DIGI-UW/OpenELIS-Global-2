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
package org.openelisglobal.method.daoimpl;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Vector;
import org.hibernate.HibernateException;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.util.StringUtil;
import org.openelisglobal.method.dao.MethodDAO;
import org.openelisglobal.method.valueholder.Method;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * @author diane benz
 */
@Component
@Transactional
public class MethodDAOImpl extends BaseDAOImpl<Method, String> implements MethodDAO {

    public MethodDAOImpl() {
        super(Method.class);
    }

    // this is for autocomplete
    @Override
    @Transactional(readOnly = true)
    public List<Method> getMethods(String filter) throws LIMSRuntimeException {
        List<Method> list = new Vector<>();
        try {
            String sql = "from Method m where upper(m.methodName) like upper(:param) and m.isActive='Y' order by"
                    + " upper(m.methodName)";
            Query<Method> query = entityManager.unwrap(Session.class).createQuery(sql, Method.class);
            query.setParameter("param", filter + "%");

            list = query.list();
        } catch (RuntimeException e) {
            // bugzilla 2154
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in Method getMethods(String filter)", e);
        }
        return list;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Method> getAllActiveMethods() {
        String sql = "from Method m where m.isActive = 'Y'";

        try {
            Query<Method> query = entityManager.unwrap(Session.class).createQuery(sql, Method.class);
            List<Method> sections = query.list();
            return sections;
        } catch (HibernateException e) {
            handleException(e, "getAllActiveMethods");
        }
        return null;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Method> getAllInActiveMethods() {
        String sql = "from Method m where m.isActive = 'N'";

        try {
            Query<Method> query = entityManager.unwrap(Session.class).createQuery(sql, Method.class);
            List<Method> sections = query.list();
            return sections;
        } catch (HibernateException e) {
            handleException(e, "getAllInActiveMethods");
        }
        return null;
    }

    // bugzilla 1482
    @Override
    public boolean duplicateMethodExists(Method method) throws LIMSRuntimeException {
        try {

            List<Method> list = new ArrayList<>();

            // not case sensitive hemolysis and Hemolysis are considered
            // duplicates
            String sql = "from Method t where trim(lower(t.methodName)) = :param AND t.id != CAST(:param2 AS integer)";
            Query<Method> query = entityManager.unwrap(Session.class).createQuery(sql, Method.class);
            query.setParameter("param", method.getMethodName().toLowerCase().trim());

            // initialize with 0 (for new records where no id has been generated yet
            String methodId = "0";
            if (!StringUtil.isNullorNill(method.getId())) {
                methodId = method.getId();
            }
            query.setParameter("param2", methodId);

            list = query.list();

            if (list.size() > 0) {
                return true;
            } else {
                return false;
            }

        } catch (RuntimeException e) {
            // bugzilla 2154
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in duplicateMethodExists()", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Method getManualMethod() {
        Query<Method> query = entityManager.unwrap(Session.class)
                .createQuery("from Method m where m.source = :source order by m.id", Method.class);
        query.setParameter("source", Method.SOURCE_MANUAL);
        query.setMaxResults(1);
        return query.uniqueResult();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean codeExists(String code) {
        Query<Long> query = entityManager.unwrap(Session.class)
                .createQuery("select count(m) from Method m where m.code = :code", Long.class);
        query.setParameter("code", code);
        return query.uniqueResult() > 0;
    }

    /** Every column that refers to method.id, except links already removed. */
    private static final String USAGE_SQL = "SELECT"
            + " (SELECT count(*) FROM clinlims.test_method WHERE is_active = 'Y' AND method_id = CAST(:id AS numeric))"
            + " + (SELECT count(*) FROM clinlims.test WHERE method_id = CAST(:id AS numeric))"
            + " + (SELECT count(*) FROM clinlims.analysis WHERE method_id = CAST(:id AS numeric))"
            + " + (SELECT count(*) FROM clinlims.micro_case WHERE culture_method_id = CAST(:id AS numeric))"
            + " + (SELECT count(*) FROM clinlims.micro_case_order_detail WHERE culture_method_id = :id)"
            + " + (SELECT count(*) FROM clinlims.micro_case_inoculation WHERE method_id = CAST(:id AS numeric))"
            + " + (SELECT count(*) FROM clinlims.instrument_analyte WHERE method_id = CAST(:id AS numeric))"
            + " + (SELECT count(*) FROM clinlims.method_analyte WHERE method_id = CAST(:id AS numeric))"
            + " + (SELECT count(*) FROM clinlims.method_result WHERE method_id = CAST(:id AS numeric))";

    @Override
    @Transactional(readOnly = true)
    public int countUsage(String methodId) {
        Object count = entityManager.createNativeQuery(USAGE_SQL).setParameter("id", methodId).getSingleResult();
        return ((Number) count).intValue();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Integer> countLinkedTestsByMethod() {
        List<Object[]> rows = entityManager.unwrap(Session.class)
                .createQuery(
                        "select tm.methodId, count(tm) from TestMethod tm where tm.isActive = 'Y' group by tm.methodId",
                        Object[].class)
                .list();
        Map<String, Integer> counts = new HashMap<>();
        for (Object[] row : rows) {
            counts.put((String) row[0], ((Number) row[1]).intValue());
        }
        return counts;
    }

    @Override
    public void deleteRemovedTestLinks(String methodId) {
        entityManager.unwrap(Session.class)
                .createQuery("delete from TestMethod tm where tm.methodId = :methodId and tm.isActive = 'N'")
                .setParameter("methodId", methodId).executeUpdate();
    }
}
