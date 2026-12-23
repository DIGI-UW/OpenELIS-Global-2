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
 * <p>Copyright (C) CIRG, University of Washington, Seattle WA. All Rights Reserved.
 */
package org.openelisglobal.referral.dao;

import java.sql.Date;
import java.sql.Timestamp;
import java.util.List;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.referral.form.ReferredOutTestsForm.ReferDateType;
import org.openelisglobal.referral.valueholder.Referral;
import org.openelisglobal.referral.valueholder.ReferralStatus;

public interface ReferralDAO extends BaseDAO<Referral, String> {

    List<Referral> getWorkspaceReferrals(List<String> sampleItemIds);

    // public boolean insertData(Referral referral) throws LIMSRuntimeException;

    public Referral getReferralById(String referralId) throws LIMSRuntimeException;

    public Referral getReferralByAnalysisId(String analysisId) throws LIMSRuntimeException;

    public List<Referral> getReferralsByStatus(List<ReferralStatus> status);

    /**
     * Records whether the referral's FHIR Task has yet to reach the store
     * (OGC-1802). Written on its own, so that it neither bumps the referral's
     * version nor is undone by a stale copy of the referral saved later.
     */
    void setFhirSendPending(String referralId, boolean pending);

    /**
     * The referrals still awaiting their reference laboratory (REQUESTED) whose
     * FHIR Task has yet to reach the store, oldest first.
     */
    List<String> getReferralIdsAwaitingFhirSend(int maxResults);

    // public void updateData(Referral referral) throws LIMSRuntimeException;

    public List<Referral> getAllReferralsBySampleId(String id) throws LIMSRuntimeException;

    /**
     * @param organizationId - the PK of an organization
     * @param lowDate        - referral request date low
     * @param highDate       - referral request date high
     * @return a list in the of referrals
     */
    public List<Referral> getAllReferralsByOrganization(String organizationId, Date lowDate, Date highDate);

    public List<Referral> getReferralsByAnalysisIds(List<String> analysisIds);

    public List<Referral> getReferralsByTestAndDate(ReferDateType dateType, Timestamp startTimestamp,
            Timestamp endTimestamp, List<String> testUnitIds, List<String> testIds);

    /**
     * Get all referrals that are not assigned to a shipping box
     * 
     * @return list of unassigned referrals
     */
    public List<Referral> getUnassignedReferrals();

    /**
     * Get all referrals assigned to a specific shipping box
     *
     * @param boxId - the PK of a shipping box
     * @return list of referrals assigned to the box
     */
    public List<Referral> getReferralsByBoxId(Integer boxId);

    /**
     * Get all referrals for a specific sample item. Used to group referrals by
     * sample item for shipment operations.
     *
     * @param sampleItemId - the PK of a SampleItem (a String, as on the entity —
     *                     binding a number here throws before the query even runs)
     * @return list of referrals for this sample item
     */
    public List<Referral> getReferralsBySampleItemId(String sampleItemId);

    /**
     * Get all unassigned referrals grouped by sample item. Returns distinct sample
     * items that have referrals not yet assigned to a box. Result format:
     * [sampleItemId, accessionNumber, typeOfSampleName, typeOfSampleId,
     * collectionDate]
     *
     * @param excludedSampleItemIds - List of sample item IDs already in boxes (to
     *                              exclude)
     * @return List of Object arrays representing unique sample items with
     *         unassigned referrals
     */
    public List<Object[]> getUnassignedReferralsGroupedBySampleItem(List<String> excludedSampleItemIds);

    /**
     * Search for sample items with unassigned referrals by accession number.
     * Returns distinct sample items that match the search term. Result format:
     * [sampleItemId, accessionNumber, typeOfSampleName, typeOfSampleId,
     * collectionDate]
     *
     * @param accessionNumber       - Partial or full accession number to search
     * @param excludedSampleItemIds - List of sample item IDs already in boxes (to
     *                              exclude)
     * @return List of Object arrays representing matching sample items
     */
    public List<Object[]> searchUnassignedByAccessionNumber(String accessionNumber, List<String> excludedSampleItemIds);
}
