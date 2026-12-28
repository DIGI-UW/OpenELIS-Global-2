package org.openelisglobal.referral.fhir.service;

import java.util.List;
import org.apache.commons.lang3.StringUtils;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceService;
import org.openelisglobal.referral.service.ReferralService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Sends again the referrals whose FHIR Task did not reach the store because it
 * could not be reached when they were saved (OGC-1802), once it answers. The
 * store is asked once per run, so an outage costs one timeout rather than one
 * per referral; a referral that still cannot be sent stays listed as not sent
 * and does not hold back the others.
 */
@Component
public class ReferralFhirResendScheduler {

    static final int REFERRALS_PER_RUN = 100;

    @Autowired
    private FhirConfig fhirConfig;

    @Autowired
    private FhirPersistanceService fhirPersistanceService;

    @Autowired
    private ReferralService referralService;

    @Autowired
    private FhirReferralService fhirReferralService;

    @Scheduled(initialDelayString = "${org.openelisglobal.referral.resend.startdelay:120000}", fixedDelayString = "${org.openelisglobal.referral.resend.frequency:300000}")
    public void resendPendingReferrals() {
        if (StringUtils.isBlank(fhirConfig.getLocalFhirStorePath())) {
            return;
        }
        try {
            List<String> referralIds = referralService.getReferralIdsAwaitingFhirSend(REFERRALS_PER_RUN);
            if (referralIds.isEmpty() || !fhirPersistanceService.storeReachable()) {
                return;
            }
            int sent = 0;
            for (String referralId : referralIds) {
                if (resend(referralId)) {
                    sent++;
                }
            }
            LogEvent.logInfo(this.getClass().getSimpleName(), "resendPendingReferrals",
                    "sent " + sent + " of " + referralIds.size() + " referrals not sent before to the FHIR store");
        } catch (RuntimeException e) {
            LogEvent.logError(this.getClass().getSimpleName(), "resendPendingReferrals",
                    "referrals not sent before could not be sent again: " + e.getMessage());
            LogEvent.logError(e);
        }
    }

    private boolean resend(String referralId) {
        try {
            return fhirReferralService.resendReferral(referralId);
        } catch (RuntimeException e) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "resendPendingReferrals",
                    "referral " + referralId + " was not sent again: " + e.getMessage());
            return false;
        }
    }
}
