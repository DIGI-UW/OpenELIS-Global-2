package org.openelisglobal.esig.service;

import java.sql.Timestamp;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.common.services.registration.interfaces.IResultUpdate;
import org.openelisglobal.esig.valueholder.ElectronicSignature;
import org.openelisglobal.esig.valueholder.EsigFirstUseCertification;
import org.openelisglobal.esig.valueholder.SignatureMeaning;

/**
 * Service interface for electronic signatures per 21 CFR Part 11.
 *
 * <p>
 * Handles:
 * <ul>
 * <li>Signature execution (with credential verification)</li>
 * <li>First-use certification management</li>
 * <li>Signing session tracking</li>
 * <li>Signature queries</li>
 * </ul>
 */
public interface ElectronicSignatureService extends BaseObjectService<ElectronicSignature, Long> {

    // ========================
    // Signature Execution
    // ========================

    /**
     * Execute an electronic signature after verifying credentials.
     *
     * @param username        username of user attempting to sign
     * @param password        user's password for verification
     * @param meaning         signature meaning (AUTHORED, VALIDATED_AND_RELEASED,
     *                        REJECTED)
     * @param recordType      type of record being signed (e.g., "RESULT")
     * @param recordId        ID of the record being signed
     * @param rejectionReason required if meaning is REJECTED, otherwise null
     * @param clientIp        client IP address
     * @param userAgent       browser user agent
     * @return the created signature record
     * @throws IllegalArgumentException if user not certified or credentials invalid
     * @throws IllegalStateException    if e-signatures are disabled
     */
    ElectronicSignature executeSignature(String username, String password, SignatureMeaning meaning, String recordType,
            Long recordId, String rejectionReason, String clientIp, String userAgent);

    // ========================
    // Signature Queries
    // ========================

    /**
     * Get all signatures for a specific record.
     *
     * @param recordType type of record
     * @param recordId   ID of the record
     * @return list of signatures ordered chronologically
     */
    List<ElectronicSignature> getSignaturesForRecord(String recordType, Long recordId);

    /**
     * The validator signatures on a result: signed for that result alone
     * (VALIDATION), or for a batch released together (VALIDATION_BATCH) that
     * recorded releasing it, or, when the batch recorded no results, whose record
     * names it.
     *
     * @param analysisId ID of the result's analysis
     * @return list of signatures ordered chronologically
     */
    List<ElectronicSignature> getValidationSignatures(Long analysisId);

    /**
     * The signature of whoever entered the result's current value: the latest
     * Authored or Modified result signature that a save of the result recorded (see
     * {@link #enteredResultRecorder}). Results entry signs before it saves, so a
     * signature whose save was refused or rolled back is never the analyst.
     *
     * @param analysisId ID of the result's analysis
     * @return the signature, or empty when no signed save of the result recorded
     *         one
     */
    Optional<ElectronicSignature> getResultEntrySignature(Long analysisId);

    /**
     * The step that records, inside the result save's own transaction, the result
     * an entry signature was given for (OGC-1754). Only the saving user's own
     * Authored or Modified RESULT signature on that result, not yet recorded by
     * another save, records anything; any other signature id, or none, records
     * nothing and the save goes ahead as before.
     *
     * @param signatureId the signature the save was given under, or null
     * @param sysUserId   the saving user
     * @param analysisId  the analysis of the result saved
     * @return the step to run with the save
     */
    IResultUpdate enteredResultRecorder(Long signatureId, String sysUserId, String analysisId);

    /**
     * The step that records, inside the release's own transaction, every result a
     * batch validation signature released (OGC-1754). Only the releasing user's own
     * Validated & Released batch signature whose record is one of the results
     * requested, and which has recorded no earlier release, records anything, so a
     * signature given for another release is never attached to this one; any other
     * signature id, or none, records nothing.
     *
     * @param signatureId  the signature the release was given under, or null
     * @param sysUserId    the releasing user
     * @param requestedIds the analyses the release asked for
     * @param releasedIds  the analyses of the results released
     * @return the step to run with the release
     */
    IResultUpdate releasedResultsRecorder(Long signatureId, String sysUserId, Collection<String> requestedIds,
            Collection<String> releasedIds);

    /**
     * Get all signatures by a specific user.
     *
     * @param userId user ID
     * @return list of signatures ordered by most recent first
     */
    List<ElectronicSignature> getSignaturesByUser(Long userId);

    /**
     * Get all signatures with a specific meaning (e.g., all rejections).
     *
     * @param meaning signature meaning to filter by
     * @return list of signatures ordered by most recent first
     */
    List<ElectronicSignature> getSignaturesByMeaning(SignatureMeaning meaning);

    /**
     * Get signatures within a date range (QA Overview activity feed).
     *
     * @param startDate start of range (inclusive)
     * @param endDate   end of range (inclusive)
     * @return list of signatures ordered by most recent first
     */
    List<ElectronicSignature> getSignaturesInDateRange(Timestamp startDate, Timestamp endDate);

    /**
     * Count signatures within a date range (QA Overview weekly counter).
     *
     * @param startDate start of range (inclusive)
     * @param endDate   end of range (inclusive)
     * @return number of signatures executed in the range
     */
    long countSignaturesInDateRange(Timestamp startDate, Timestamp endDate);

    /**
     * Search signatures with combined optional filters, paginated (E-Sig Log).
     *
     * @param startDate  start of range (inclusive, required)
     * @param endDate    end of range (inclusive, required)
     * @param signerId   optional signer filter
     * @param meaning    optional meaning filter
     * @param recordType optional record type filter
     * @param page       0-based page index
     * @param pageSize   rows per page
     * @return matching page of signatures ordered by most recent first
     */
    List<ElectronicSignature> searchSignatures(Timestamp startDate, Timestamp endDate, Long signerId,
            SignatureMeaning meaning, String recordType, int page, int pageSize);

    /**
     * Count signatures matching the same filters as searchSignatures.
     *
     * @return total matching rows across all pages
     */
    long countSearchSignatures(Timestamp startDate, Timestamp endDate, Long signerId, SignatureMeaning meaning,
            String recordType);

    /**
     * The same search narrowed to the signatures whose signer, rejection reason,
     * record type or record id contains the typed text, ignoring case and accents.
     * A blank text narrows nothing.
     */
    List<ElectronicSignature> searchSignatures(Timestamp startDate, Timestamp endDate, Long signerId,
            SignatureMeaning meaning, String recordType, String text, int page, int pageSize);

    /** Count for the search with typed text. */
    long countSearchSignatures(Timestamp startDate, Timestamp endDate, Long signerId, SignatureMeaning meaning,
            String recordType, String text);

    /**
     * What each signature was given on, in words, by signature id (OGC-1496). A
     * result, analysis or validation signature names the test and lab number of the
     * analysis it records, or, for a validation whose sign-offs show it covered
     * several results, their count and lab numbers. Other signatures name the kind
     * of record and its id.
     */
    Map<Long, String> describeSubjects(List<ElectronicSignature> signatures);

    // ========================
    // First-Use Certification
    // ========================

    /**
     * Check if a user has completed first-use certification.
     *
     * @param username username
     * @return true if certified
     */
    boolean isUserCertified(String username);

    /**
     * Complete first-use certification for a user.
     *
     * @param username          username
     * @param password          user's password for verification
     * @param certificationText the legal text being acknowledged
     * @param clientIp          client IP address
     * @param userAgent         browser user agent
     * @return the created certification record
     * @throws IllegalArgumentException if credentials invalid or already certified
     */
    EsigFirstUseCertification certifyUser(String username, String password, String certificationText, String clientIp,
            String userAgent);

    /**
     * Revoke a user's certification (admin action). User will need to re-certify
     * before signing.
     *
     * @param username username whose certification to revoke
     */
    void revokeCertification(String username);

    /**
     * Get all certifications (for admin view).
     *
     * @return list of all certifications
     */
    List<EsigFirstUseCertification> getAllCertifications();

    // ========================
    // Signing Session
    // ========================

    /**
     * Check if the current user has an active signing session.
     *
     * @param username username
     * @return true if session is active (user has signed at least once)
     */
    boolean hasActiveSigningSession(String username);

    /**
     * Get the number of signatures executed in the current session.
     *
     * @param username username
     * @return count of signatures in session, or 0 if no active session
     */
    int getSessionSigningCount(String username);

    /**
     * Clear the signing session for a user (called on logout/timeout).
     *
     * @param username username
     */
    void clearSigningSession(String username);

    // ========================
    // Feature Toggle
    // ========================

    /**
     * Check if electronic signatures are enabled for this site.
     *
     * @return true if e-signatures are enabled
     */
    boolean isEsigEnabled();
}
