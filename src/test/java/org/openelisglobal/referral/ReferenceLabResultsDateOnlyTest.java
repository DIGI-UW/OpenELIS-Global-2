package org.openelisglobal.referral;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.sql.Timestamp;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.referral.dto.ReferenceLabReferralDTO;
import org.openelisglobal.referral.service.ReferenceLabResultsService;
import org.openelisglobal.referral.service.ReferenceLabResultsService.DashboardView;
import org.openelisglobal.referral.service.ReferralService;
import org.openelisglobal.referral.valueholder.Referral;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A referral date typed at Results Entry is a calendar date with no time of
 * day. Reference Lab Results receives it as that date, so the page neither
 * invents a time for it nor moves it to another day in a browser west of the
 * server.
 */
public class ReferenceLabResultsDateOnlyTest extends BaseWebContextSensitiveTest {

    private static final String DRAFT_REFERRAL = "1";
    private static final String REQUESTED_REFERRAL = "2";

    @Autowired
    private ReferenceLabResultsService referenceLabResultsService;

    @Autowired
    private ReferralService referralService;

    @Before
    public void init() throws Exception {
        executeDataSetWithStateManagement("testdata/referral.xml");
    }

    @Test
    public void aReferralDateWithoutATimeIsListedAsThatDay() {
        sentOn(Timestamp.valueOf("2026-12-20 00:00:00"));

        assertEquals("2026-12-20", outstanding().getSentDate());
    }

    @Test
    public void aDispatchTimeIsListedAsTheInstantItHappened() {
        Timestamp handoff = Timestamp.valueOf("2026-12-20 08:40:41");
        sentOn(handoff);

        assertEquals(handoff.toInstant().toString(), outstanding().getSentDate());
    }

    @Test
    public void aHandOffLaterThatDayIsListedBeforeTheTypedDate() {
        sentOn(Timestamp.valueOf("2026-12-20 00:00:00"));
        referralService.dispatchReferral(DRAFT_REFERRAL, Timestamp.valueOf("2026-12-20 02:00:00"), "1", null);

        List<String> order = referenceLabResultsService.getDashboardReferrals(DashboardView.OUTSTANDING).stream()
                .map(ReferenceLabReferralDTO::getId)
                .filter(id -> DRAFT_REFERRAL.equals(id) || REQUESTED_REFERRAL.equals(id)).toList();
        assertEquals(List.of(DRAFT_REFERRAL, REQUESTED_REFERRAL), order);
    }

    private void sentOn(Timestamp sentDate) {
        Referral referral = referralService.getReferralById(REQUESTED_REFERRAL);
        referral.setSentDate(sentDate);
        referralService.update(referral);
    }

    private ReferenceLabReferralDTO outstanding() {
        ReferenceLabReferralDTO row = referenceLabResultsService.getDashboardReferrals(DashboardView.OUTSTANDING)
                .stream().filter(r -> REQUESTED_REFERRAL.equals(r.getId())).findFirst().orElse(null);
        assertNotNull("referral " + REQUESTED_REFERRAL + " must be outstanding", row);
        return row;
    }
}
