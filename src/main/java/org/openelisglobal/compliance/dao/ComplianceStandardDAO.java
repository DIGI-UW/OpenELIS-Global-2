package org.openelisglobal.compliance.dao;

import java.util.List;
import java.util.Map;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.compliance.form.ComplianceStandardListQuery;
import org.openelisglobal.compliance.valueholder.ComplianceStandard;
import org.openelisglobal.compliance.valueholder.ComplianceStandard.ComplianceStandardStatus;

/**
 * DAO interface for ComplianceStandard entity operations.
 *
 * Follows OpenELIS DAO patterns with proper exception handling and
 * constitutional compliance for transaction management.
 */
public interface ComplianceStandardDAO extends BaseDAO<ComplianceStandard, String> {

    /** Retrieve standards by status. Used by getActiveComplianceStandards. */
    List<ComplianceStandard> getStandardsByStatus(ComplianceStandardStatus status) throws LIMSRuntimeException;

    /**
     * One page of the standards list: the standards that match the query's search
     * and filters, in its sort order, at most {@code query.size()} of them.
     */
    List<ComplianceStandard> getPageOfStandards(ComplianceStandardListQuery query) throws LIMSRuntimeException;

    /** Each sample type a standard declares, once, in alphabetical order. */
    List<String> getDistinctSampleTypes() throws LIMSRuntimeException;

    /** Check if a standard with the same natural key already exists. */
    boolean duplicateStandardExists(ComplianceStandard standard) throws LIMSRuntimeException;

    /**
     * Distinct, alphabetised list of {@code country_region} values across all
     * compliance standards. Drives the FR-1-007 type-ahead ComboBox so admins see
     * existing entries first but can still type free text.
     */
    List<String> getDistinctCountryRegions() throws LIMSRuntimeException;

    /** Search standards by multiple criteria. */
    List<ComplianceStandard> searchStandards(String name, String issuingBody, String regulationNumber,
            ComplianceStandardStatus status, String countryRegion, String sampleType) throws LIMSRuntimeException;

    /** Get compliance standard by regulation number and name. */
    ComplianceStandard getByRegulationNumberAndName(String regulationNumber, String name) throws LIMSRuntimeException;

    /** Get tests linked to a compliance standard. */
    List<Map<String, Object>> getLinkedTests(String standardId) throws LIMSRuntimeException;

    /**
     * OGC-768: the active thresholds that link a test to any of the standards, with
     * their group, standard and test loaded.
     */
    List<org.openelisglobal.compliance.valueholder.ComplianceThreshold> getActiveTestThresholds(
            java.util.Collection<String> standardIds) throws LIMSRuntimeException;
}
