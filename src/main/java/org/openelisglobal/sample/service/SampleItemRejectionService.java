package org.openelisglobal.sample.service;

import java.util.List;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.sampleacceptance.service.SampleAcceptanceBlockedException;

public interface SampleItemRejectionService {

    static void requireUnreleased(List<Analysis> analyses) {
        if (analyses.stream().anyMatch(analysis -> analysis.getReleasedDate() != null)) {
            throw new SampleAcceptanceBlockedException(
                    "This specimen has a released result and cannot be rejected or recollected.");
        }
    }

    void reject(String sampleItemId, String reason, String authenticatedUserId);
}
