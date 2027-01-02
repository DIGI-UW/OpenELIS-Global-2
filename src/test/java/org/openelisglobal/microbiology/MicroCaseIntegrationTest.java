package org.openelisglobal.microbiology;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.microbiology.dao.MicroIsolateDAO;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures.ReferenceData;
import org.openelisglobal.microbiology.form.MicroCaseDetailForm;
import org.openelisglobal.microbiology.service.MicroCaseService;
import org.openelisglobal.microbiology.service.MicroCaseStateService;
import org.openelisglobal.microbiology.service.MicroIsolateService;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroCaseStage;
import org.openelisglobal.microbiology.valueholder.MicroIsolate;
import org.openelisglobal.microbiology.valueholder.MicroIsolateIdentificationStatus;
import org.openelisglobal.microbiology.valueholder.MicroIsolateSignificance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class MicroCaseIntegrationTest extends BaseWebContextSensitiveTest {

    @Autowired
    private MicrobiologyTestFixtures fixtures;

    @Autowired
    private MicroCaseService caseService;

    @Autowired
    private MicroCaseStateService stateService;

    @Autowired
    private MicroIsolateService isolateService;

    @Autowired
    private MicroIsolateDAO isolateDAO;

    private String sampleItemId;
    private String methodId;
    private ReferenceData referenceData;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        methodId = fixtures.createMethodId();
        sampleItemId = fixtures.createSampleWithSampleItem("OGC782M2").getId();
        referenceData = fixtures.createReferenceData(methodId);
    }

    @Test
    public void caseIdentityIsUniquePerSampleItem() {
        MicroCase first = caseService.createOrGetCase(sampleItemId, methodId, fixtures.defaultUserId());
        MicroCase duplicate = caseService.createOrGetCase(sampleItemId, methodId, fixtures.defaultUserId());

        assertEquals(first.getId(), duplicate.getId());
        assertEquals(sampleItemId, first.getSampleItemId());
        assertEquals(1, caseService.getSiblingCases(sampleItemId).size());
    }

    @Test
    public void compiledCaseDetailIncludesTimelineAndIsolatesWithoutControllerTraversal() {
        MicroCase microCase = caseService.createOrGetCase(sampleItemId, methodId, fixtures.defaultUserId());
        stateService.advanceStage(microCase.getId(), MicroCaseStage.SETUP_RECORDED, fixtures.defaultUserId(),
                "setup complete");
        var isolate = isolateService.createIsolate(microCase.getId(), "ISO-1", "Gram negative rods",
                "Lactose fermenting colonies", MicroIsolateSignificance.CLINICALLY_SIGNIFICANT,
                fixtures.defaultUserId());
        isolateService.updateIdentification(isolate.getId(), referenceData.organism().getId(),
                referenceData.organism().getDisplayName(), MicroIsolateSignificance.CLINICALLY_SIGNIFICANT,
                MicroIsolateIdentificationStatus.CONFIRMED, "MALDI_TOF", new java.math.BigDecimal("99.5"),
                fixtures.defaultUserId());

        MicroCaseDetailForm detail = caseService.getCaseDetail(microCase.getId());

        assertEquals(microCase.getId(), detail.id);
        assertEquals(1, detail.isolates.size());
        assertEquals("ISO-1", detail.isolates.get(0).isolateLabel);
        assertTrue(detail.activities.size() >= 3);
    }

    @Test
    public void isolatesListInNumberOrder() {
        String caseId = caseService.createOrGetCase(sampleItemId, methodId, fixtures.defaultUserId()).getId();
        List<String> labels = List.of("ISO-1", "ISO-2", "ISO-10");
        for (String label : labels)
            isolateService.createIsolate(caseId, label, "Gram negative rods", null, null, fixtures.defaultUserId());

        assertEquals(labels, caseService.getCaseDetail(caseId).isolates.stream().map(i -> i.isolateLabel).toList());
        assertEquals(labels,
                isolateDAO.getByCaseIds(List.of(caseId)).stream().map(MicroIsolate::getIsolateLabel).toList());
    }

}
