package org.openelisglobal.referral.fhir.service;

import org.hl7.fhir.r4.model.Bundle;
import org.openelisglobal.dataexchange.fhir.exception.FhirLocalPersistingException;
import org.openelisglobal.dataexchange.fhir.service.FhirApiWorkFlowServiceImpl.ReferralResultsImportObjects;
import org.openelisglobal.referral.valueholder.Referral;

public interface FhirReferralService {

    class UnmatchedAnswerException extends IllegalStateException {
        private final String answer;

        public UnmatchedAnswerException(String answer) {
            super("The reference lab's answer does not match exactly one of the test's answers: " + answer);
            this.answer = answer;
        }

        public String getAnswer() {
            return answer;
        }
    }

    void setReferralResult(ReferralResultsImportObjects resultsImport);

    Bundle referAnalysisesToOrganization(Referral referral) throws FhirLocalPersistingException;

    /**
     * Sends the referral to its reference laboratory as
     * {@link #referAnalysisesToOrganization} does, and records whether it got
     * there: a referral whose Task did not reach a configured FHIR store is kept as
     * not sent, so that Reference Lab Results lists it as not sent and it is sent
     * again once the store answers (OGC-1802). A site with no store has nothing to
     * send and keeps nothing as not sent.
     *
     * @return false when the referral is kept as not sent
     */
    boolean sendReferral(Referral referral);

    /**
     * Sends again a referral kept as not sent that still awaits its reference
     * laboratory (OGC-1802).
     *
     * @return false when the store still did not take it
     * @throws IllegalArgumentException when there is no such referral
     * @throws IllegalStateException    when the referral is not waiting to be sent
     */
    boolean resendReferral(String referralId);

    /**
     * Publish the Manual Entry completion of a referral to the FHIR store: PUTs the
     * Task to status=completed (with an output reference to a fresh
     * DiagnosticReport), the ServiceRequest to status=completed, and publishes the
     * DiagnosticReport + Observations carrying the values typed in at Result Entry.
     *
     * <p>
     * Best-effort: skips silently when the referral has no fhir_uuid (legacy data);
     * throws {@link FhirLocalPersistingException} on FHIR-store errors so the
     * caller can log + continue without rolling back the local DB transition.
     */
    void publishManualEntryCompletion(Referral referral, String actorUserId) throws FhirLocalPersistingException;

    /**
     * Publish a "lost in transit" cancellation to the FHIR store: PUTs the Task to
     * status=cancelled (with statusReason "lost in transit" and a note carrying the
     * user-supplied reason) and the ServiceRequest to status=revoked so the
     * receiving lab sees the referral is no longer expected to complete.
     *
     * <p>
     * Best-effort: skips silently when the referral or its analysis has no
     * fhir_uuid (legacy data); throws {@link FhirLocalPersistingException} on
     * FHIR-store errors so the caller can log + continue without rolling back the
     * local DB transition.
     */
    void publishReferralLost(Referral referral, String reason, String actorUserId) throws FhirLocalPersistingException;

    /**
     * Publish an OGC-804 rejection to the FHIR store: PUTs the Task to
     * status=rejected (with statusReason "rejected by reference lab" and a note
     * carrying the rejection reason) and the ServiceRequest to status=revoked so
     * the receiving lab sees the returned result was declined.
     *
     * <p>
     * Best-effort: skips silently when the referral or its analysis has no
     * fhir_uuid; throws {@link FhirLocalPersistingException} on FHIR-store errors
     * so the caller can log + continue without rolling back the local DB
     * transition.
     */
    void publishReferralRejected(Referral referral, String reasonText, String actorUserId)
            throws FhirLocalPersistingException;

    // Bundle cancelReferralToOrganization(String organizationId, String sampleId,
    // List<String>
    // analysisIds)
    // throws FhirLocalPersistingException;

}
