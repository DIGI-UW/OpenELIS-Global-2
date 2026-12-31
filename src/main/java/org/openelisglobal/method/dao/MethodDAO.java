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
package org.openelisglobal.method.dao;

import java.util.List;
import java.util.Map;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.method.valueholder.Method;
import org.openelisglobal.testmethod.valueholder.TestMethod;

/**
 * @author diane benz
 *         <p>
 *         To change this generated comment edit the template variable
 *         "typecomment": Window>Preferences>Java>Templates. To enable and
 *         disable the creation of type comments go to
 *         Window>Preferences>Java>Code Generation.
 */
public interface MethodDAO extends BaseDAO<Method, String> {
    List<Method> getMethods(String filter) throws LIMSRuntimeException;

    List<Method> getAllInActiveMethods() throws LIMSRuntimeException;

    boolean duplicateMethodExists(Method method) throws LIMSRuntimeException;

    List<Method> getAllActiveMethods() throws LIMSRuntimeException;

    Method getManualMethod();

    Method getByPluginId(String pluginId);

    int countUsage(String methodId);

    Map<String, Integer> countLinkedTestsByMethod();

    /** The links to a method that were already removed from their tests. */
    List<TestMethod> getRemovedTestLinks(String methodId);

    /** Deletes what {@link #getRemovedTestLinks} returns. */
    void deleteRemovedTestLinks(String methodId);
}
