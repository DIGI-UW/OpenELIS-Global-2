package org.openelisglobal.orderentry.service;

import java.util.LinkedHashSet;
import java.util.Set;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.panelitem.service.PanelItemService;
import org.openelisglobal.panelitem.valueholder.PanelItem;
import org.openelisglobal.sampletyperequest.service.SampleTypeRequestService;
import org.openelisglobal.sampletyperequest.valueholder.SampleTypeRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * The tests an order carries: those requested at Enter Order (directly or as
 * members of a requested panel) and those that already have an analysis. Read
 * inside the caller's transaction, so a save sees the requests and analyses it
 * has just written.
 */
@Component
public class OrderTests {

    @Autowired
    private SampleTypeRequestService sampleTypeRequestService;

    @Autowired
    private AnalysisService analysisService;

    @Autowired
    private PanelItemService panelItemService;

    public Set<String> testIdsOf(String sampleId) {
        Set<String> testIds = requestedTestIdsOf(sampleId);
        for (Analysis analysis : analysisService.getAnalysesBySampleId(sampleId)) {
            if (analysis.getTest() != null) {
                testIds.add(analysis.getTest().getId());
            }
        }
        return testIds;
    }

    /**
     * The tests requested at Enter Order, directly or as members of a requested
     * panel, in the order they were requested.
     */
    public Set<String> requestedTestIdsOf(String sampleId) {
        Set<String> testIds = new LinkedHashSet<>();
        for (SampleTypeRequest request : sampleTypeRequestService.getRequestsBySampleId(sampleId)) {
            addCsv(testIds, request.getRequestedTests());
            if (!GenericValidator.isBlankOrNull(request.getRequestedPanels())) {
                for (String panelId : request.getRequestedPanels().split(",")) {
                    if (GenericValidator.isBlankOrNull(panelId)) {
                        continue;
                    }
                    for (PanelItem item : panelItemService.getPanelItemsForPanel(panelId.trim())) {
                        if (item.getTest() != null) {
                            testIds.add(item.getTest().getId());
                        }
                    }
                }
            }
        }
        return testIds;
    }

    private static void addCsv(Set<String> into, String csv) {
        if (GenericValidator.isBlankOrNull(csv)) {
            return;
        }
        for (String id : csv.split(",")) {
            if (!GenericValidator.isBlankOrNull(id)) {
                into.add(id.trim());
            }
        }
    }
}
