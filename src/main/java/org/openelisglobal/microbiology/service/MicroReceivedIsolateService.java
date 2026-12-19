package org.openelisglobal.microbiology.service;

import org.openelisglobal.microbiology.dao.*;
import org.openelisglobal.microbiology.valueholder.*;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MicroReceivedIsolateService {
    private final MicroCaseDAO cases;
    private final MicroIsolateDAO isolates;
    private final MicroCaseActivityDAO activities;

    public MicroReceivedIsolateService(MicroCaseDAO cases, MicroIsolateDAO isolates, MicroCaseActivityDAO activities) {
        this.cases = cases;
        this.isolates = isolates;
        this.activities = activities;
    }

    static boolean receivedIsolate(SampleItem sample) {
        return sample.getTypeOfSample() != null && sample.getTypeOfSample().isMicrobiologyIsolate()
                && sample.getParentSampleItem() == null;
    }

    @Transactional
    public void receive(String caseId, SampleItem sample, String actor) {
        if (!receivedIsolate(sample))
            return;
        var c = cases.getForUpdate(caseId);
        MicroCaseMutationGuard.requireMutable(c);
        String data = "{\"sampleItemId\":\"" + sample.getId() + "\"}";
        if (isolates.getAllMatching("caseId", caseId).stream()
                .anyMatch(i -> sample.getId().equals(i.getSourceSampleItemId()))
                || activities.getByCaseId(caseId).stream().anyMatch(
                        a -> "RECEIVED_ISOLATE".equals(a.getActivityType()) && data.equals(a.getStructuredData())))
            return;
        var at = sample.getReceivedDate() == null ? sample.getSample().getReceivedTimestamp()
                : sample.getReceivedDate();
        var activity = new MicroCaseActivity();
        activity.setCaseId(caseId);
        activity.setActivityType("RECEIVED_ISOLATE");
        activity.setStructuredData(data);
        activity.setPerformedBy(actor);
        activity.setOccurredAt(at == null ? MicroCaseServiceImpl.now() : at);
        activity.setSysUserId(actor);
        activities.insert(activity);
    }
}
