package org.openelisglobal.common.services;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.sample.bean.SampleOrderItem;
import org.openelisglobal.sample.override.service.SampleOrderOverrideService;
import org.openelisglobal.sample.override.valueholder.OverrideReasonCode;
import org.openelisglobal.sample.override.valueholder.OverrideType;
import org.openelisglobal.sample.valueholder.Sample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * An order read back for Modify Order carries the no-patient decision recorded
 * with it, so the screen can say the order has no patient and why, and treat an
 * EQA panel as one. It read back as an ordinary order with a patient missing
 * (OGC-1239).
 */
@Transactional
public class SampleOrderServiceNoPatientIntegrationTest extends BaseWebContextSensitiveTest {

    @Autowired
    private MicrobiologyTestFixtures fixtures;

    @Autowired
    private SampleOrderOverrideService overrideService;

    private Sample newOrder() {
        return fixtures.createSampleWithSampleItem("NPRB").getSample();
    }

    private void decideNoPatient(Sample sample, OverrideReasonCode code, String reason) {
        overrideService.record(Long.valueOf(sample.getId()), OverrideType.NO_PATIENT, code, reason,
                Long.valueOf(fixtures.defaultUserId()));
    }

    @Test
    public void anEqaPanelReadsBackAsAnEqaOrderWithoutAPatient() {
        Sample sample = newOrder();
        decideNoPatient(sample, OverrideReasonCode.EQA, "EQA");

        SampleOrderItem items = new SampleOrderService(sample).getSampleOrderItem();

        assertTrue(items.getIsEQASample());
        assertTrue(items.isNoPatientOverride());
        assertEquals("EQA", items.getNoPatientReasonCode());
        assertEquals("EQA", items.getNoPatientReason());
    }

    @Test
    public void aManualDecisionReadsBackWithItsReasonAndIsNoEqaOrder() {
        Sample sample = newOrder();
        decideNoPatient(sample, OverrideReasonCode.MANUAL, "Unconscious, unidentified at admission");

        SampleOrderItem items = new SampleOrderService(sample).getSampleOrderItem();

        assertFalse(items.getIsEQASample());
        assertTrue(items.isNoPatientOverride());
        assertEquals("MANUAL", items.getNoPatientReasonCode());
        assertEquals("Unconscious, unidentified at admission", items.getNoPatientReason());
    }

    @Test
    public void anOrderWithoutADecisionReadsBackAsAnOrdinaryOrder() {
        SampleOrderItem items = new SampleOrderService(newOrder()).getSampleOrderItem();

        assertFalse(items.getIsEQASample());
        assertFalse(items.isNoPatientOverride());
        assertNull(items.getNoPatientReason());
    }
}
