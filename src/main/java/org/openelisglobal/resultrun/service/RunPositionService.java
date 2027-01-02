package org.openelisglobal.resultrun.service;

import java.util.List;
import org.openelisglobal.qc.valueholder.QCResult;
import org.openelisglobal.resultrun.form.RunAliquotForm;
import org.openelisglobal.resultrun.form.RunPositionForm;
import org.openelisglobal.resultrun.form.RunPositionLine;
import org.openelisglobal.resultrun.valueholder.ResultRun;
import org.openelisglobal.resultrun.valueholder.ResultRunQcItem;

/**
 * OGC-1200 FR-I2: the planned positions of a workplan run, laid out from its
 * tests' placement rules (FR-I1) and worked by the technician. Analyzer runs
 * and runs of one never get positions (FR-I7).
 */
public interface RunPositionService {

    /**
     * Lays the run out from its tests' placement rules when it opens. A run whose
     * positions were not yet worked (nothing recorded, moved, added or removed) is
     * laid out again, so a batch edited and released again follows its new samples;
     * a worked run keeps its positions, drops the samples that left the batch and
     * places new ones last.
     */
    void planWorkplanRun(ResultRun run, String sysUserId);

    /** The run's positions in order; empty when it has none. */
    List<RunPositionLine> positionsOf(Long runId);

    /**
     * The given analyses in the order of their sample positions, analyses without a
     * position last in the order given.
     */
    List<String> inPositionOrder(Long runId, List<String> analysisIds);

    /** Moves a position to a new place (1 is first) and audits it. */
    List<RunPositionLine> move(Long runId, Long positionId, int toPosition, String sysUserId);

    /** Adds a blank, control or duplicate position by hand and audits it. */
    List<RunPositionLine> add(Long runId, RunPositionForm form, String sysUserId);

    /**
     * Removes a planned blank, control or duplicate position and audits it. A
     * recorded one stays; a sample is never removed here.
     */
    List<RunPositionLine> remove(Long runId, Long positionId, String sysUserId);

    /**
     * FR-I3: makes the aliquot of a planned duplicate, numbered
     * {@code {labNo}-{n}.{m}} from its parent's sample item, so the bench can tube
     * and label it, and audits it. A duplicate left for the technician to pick
     * takes the sample the form names. A volume is taken from the parent only when
     * the form gives one.
     */
    List<RunPositionLine> makeAliquot(Long runId, Long positionId, RunAliquotForm form, String sysUserId);

    /**
     * Fills the first open planned position of the blank's or duplicate's kind and
     * test; a duplicate fills the one planned for its sample, else one left for the
     * technician to pick.
     */
    void fillItem(ResultRunQcItem item);

    /** Fills the first open planned control position of the control's level. */
    void fillControl(Long runId, QCResult control, String level);
}
