package org.openelisglobal.batchworkplan.service;

import java.util.List;
import org.openelisglobal.batchworkplan.form.BatchQcStatusResponse;
import org.openelisglobal.batchworkplan.form.BatchReagentRequest;
import org.openelisglobal.batchworkplan.form.BatchSetupOptionsResponse;
import org.openelisglobal.batchworkplan.form.BatchWorkplanRequest;
import org.openelisglobal.batchworkplan.form.BatchWorkplanResponse;
import org.openelisglobal.batchworkplan.form.PendingBatchTestResponse;
import org.openelisglobal.batchworkplan.form.PendingTestsPageResponse;
import org.openelisglobal.batchworkplan.form.PendingTestsQuery;
import org.openelisglobal.batchworkplan.form.ReagentOptionResponse;
import org.openelisglobal.batchworkplan.valueholder.BatchWorkplanStatus;
import org.openelisglobal.resultrun.form.QcLayoutOption;

public interface BatchWorkplanService {

    /**
     * Pending tests the given user is allowed to work, scoped to the lab units
     * their Results role covers. A user with no lab unit assignment sees nothing,
     * which is how every other workplan screen behaves.
     */
    List<PendingBatchTestResponse> getPendingTests(Integer limit, String sysUserId);

    /**
     * One page of the pending tests the user may work, filtered, searched and
     * sorted in the query, with the total and the values each filter can take
     * across the whole pool (OGC-1588: the list used to hold only the 500 oldest).
     */
    PendingTestsPageResponse getPendingTestsPage(PendingTestsQuery query, String sysUserId);

    /**
     * The caller's own batches that are still work in hand. Archived batches are
     * kept for audit but drop out of the working view, and their analyses return to
     * the pending pool.
     */
    List<BatchWorkplanResponse> getBatches(String sysUserId);

    BatchWorkplanResponse createBatch(BatchWorkplanRequest request, String sysUserId);

    BatchWorkplanResponse transitionBatch(Long id, BatchWorkplanStatus nextStatus, String sysUserId);

    /** One of the caller's batches, with its reagent, QC standing and releases. */
    BatchWorkplanResponse getBatch(Long id, String sysUserId);

    /**
     * Rename a draft batch and replace its tests (FR-BL-002). Tests already in the
     * batch stay; added ones must be pending, in the caller's lab units and in no
     * other open batch.
     */
    BatchWorkplanResponse updateBatch(Long id, BatchWorkplanRequest request, String sysUserId);

    /**
     * The reagents and analyzers a draft batch can be set up with (FR-RA-001/002).
     */
    BatchSetupOptionsResponse getSetupOptions(Long id, String sysUserId);

    /**
     * OGC-1200 FR-B4 "Batch these": two or more pending analyses of one test,
     * picked on the Results worklist, become a batch that is released at once as a
     * run. The run's controls are its QC and its lot is chosen on it (FR-E3,
     * FR-G4), so no release QC is taken; rows of different tests are refused.
     */
    default BatchWorkplanResponse batchFromWorklist(List<String> analysisIds, String sysUserId) {
        return batchFromWorklist(analysisIds, null, sysUserId);
    }

    /**
     * "Batch these" laid out by a QC layout (OGC-1200 FR-I6); a null layout uses
     * the placement rules. Samples beyond the layout's sample places go into
     * further batches, each released as its own run with the same layout, and are
     * returned in {@code continuedIn}.
     */
    BatchWorkplanResponse batchFromWorklist(List<String> analysisIds, Long qcLayoutId, String sysUserId);

    /**
     * OGC-1200 FR-I6: the active QC layouts of the test's lab unit that apply to
     * it, for a test the user has Results rights on; empty otherwise. The lab unit
     * is the test's own when none is given.
     */
    List<QcLayoutOption> qcLayoutOptions(String testId, String testSectionId, String sysUserId);

    /**
     * FR-E3: the reagents linked to the tests of a batch, each with its usable
     * lots, for the lot chosen on the batch's run. The run's lab unit, not the
     * batch's owner, decides who may see it.
     */
    List<ReagentOptionResponse> runReagentOptions(Long id);

    /** FR-E3: the reagent lot chosen on the batch's run becomes the batch's lot. */
    void setRunReagentLot(Long id, Long reagentId, Long reagentLotId, String sysUserId);

    /**
     * FR-E5 Mark complete on the batch's run: the batch is complete, and so is its
     * run. A batch taken back to setup is refused.
     */
    void completeFromRun(Long id, String sysUserId);

    /**
     * Phase 2: the reagent, lot and analyzer a draft batch runs with
     * (FR-RA-001-004). The lot must be one the Results page would offer for that
     * reagent today.
     */
    BatchWorkplanResponse assignReagent(Long id, BatchReagentRequest request, String sysUserId);

    /** The batch's current QC standing (FR-QC-003). */
    BatchQcStatusResponse getQcStatus(Long id, String sysUserId);

    /**
     * Release a draft batch for printing (FR-WG-001-003). QC Pass releases it. Any
     * other overridable status releases it only when {@code override} is set and
     * the caller {@code mayOverride} and gives a {@code reason}, which is kept with
     * the release and written on the NCE it raises (FR-NCE-002). No lot, or a
     * retired lot, never releases (BR-012).
     *
     * @throws BatchReleaseRefusedException when the release is refused
     * @throws IllegalArgumentException     when an override comes without a reason
     */
    BatchWorkplanResponse generate(Long id, boolean override, String reason, boolean mayOverride, String sysUserId);

    /** Archive every batch the caller still has in hand (FR-BL-009). */
    int archiveAll(String sysUserId);

    /**
     * Move the caller's active batches whose every test is finalized to COMPLETED
     * (BR-009), and archive completed batches older than 30 days (FR-BL-010).
     */
    int refreshLifecycle(String sysUserId);
}
