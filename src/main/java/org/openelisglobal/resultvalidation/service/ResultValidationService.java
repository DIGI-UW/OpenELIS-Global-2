package org.openelisglobal.resultvalidation.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.services.IResultSaveService;
import org.openelisglobal.common.services.registration.interfaces.IResultUpdate;
import org.openelisglobal.note.valueholder.Note;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultvalidation.bean.AnalysisItem;
import org.openelisglobal.resultvalidation.valueholder.ValidationQcAcknowledgment;
import org.openelisglobal.sample.valueholder.Sample;

public interface ResultValidationService {

    void persistdata(List<Result> deletableList, List<Analysis> analysisUpdateList, ArrayList<Result> resultUpdateList,
            List<AnalysisItem> resultItemList, ArrayList<Sample> sampleUpdateList, ArrayList<Note> noteUpdateList,
            IResultSaveService resultSaveService, List<IResultUpdate> updaters, String sysUserId);

    void persistQcAcknowledgment(ValidationQcAcknowledgment acknowledgment);

    List<ValidationQcAcknowledgment> getQcAcknowledgmentsByAnalysisId(Integer analysisId);

    /** The analyses among the given ones that a validator has acknowledged. */
    Set<String> getAcknowledgedAnalysisIds(Collection<String> analysisIds);

    /**
     * Records the validator's acknowledgment (S-08 FR-04) of each given failed-QC
     * analysis that has none yet, so acknowledging again adds no duplicate.
     *
     * @return how many acknowledgments were recorded
     */
    int acknowledgeQcFailures(Collection<String> analysisIds, Integer acknowledgedBy, String justification);
}
