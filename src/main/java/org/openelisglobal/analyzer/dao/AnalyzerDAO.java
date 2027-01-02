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
package org.openelisglobal.analyzer.dao;

import java.util.List;
import java.util.Optional;
import org.openelisglobal.analyzer.service.AnalyzerTestCapability;
import org.openelisglobal.analyzer.valueholder.Analyzer;
import org.openelisglobal.common.dao.BaseDAO;

public interface AnalyzerDAO extends BaseDAO<Analyzer, String> {

    Optional<Analyzer> findByName(String name);

    List<Analyzer> findAllWithMapping();

    Optional<Analyzer> findByIdWithMapping(String id);

    Optional<Analyzer> findByBridgeConnectionId(String bridgeConnectionId);

    Optional<Analyzer> findByBridgeConnectionIdForUpdate(String bridgeConnectionId);

    Optional<Analyzer> findByIdForUpdate(String id);

    /**
     * Takes the instrument register's lock until the transaction ends, so two saves
     * that check names and serial numbers run one after the other.
     */
    void lockRegister();

    List<AnalyzerTestCapability> findCapabilitiesByTestId(String testId);
}
