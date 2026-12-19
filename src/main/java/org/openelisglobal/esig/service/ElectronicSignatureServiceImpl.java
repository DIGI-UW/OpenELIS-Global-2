package org.openelisglobal.esig.service;

import java.sql.Timestamp;
import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.common.services.IResultSaveService;
import org.openelisglobal.common.services.registration.interfaces.IResultUpdate;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.esig.dao.ElectronicSignatureDAO;
import org.openelisglobal.esig.dao.ElectronicSignatureResultDAO;
import org.openelisglobal.esig.valueholder.AuthMethod;
import org.openelisglobal.esig.valueholder.ElectronicSignature;
import org.openelisglobal.esig.valueholder.ElectronicSignatureResult;
import org.openelisglobal.esig.valueholder.EsigFirstUseCertification;
import org.openelisglobal.esig.valueholder.SignatureMeaning;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.openelisglobal.test.service.TestServiceImpl;
import org.openelisglobal.validationpolicy.service.AnalysisReviewService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Service implementation for electronic signatures per 21 CFR Part 11.
 */
@Service
public class ElectronicSignatureServiceImpl extends AuditableBaseObjectServiceImpl<ElectronicSignature, Long>
        implements ElectronicSignatureService {

    @Autowired
    private ElectronicSignatureDAO electronicSignatureDAO;

    @Autowired
    private ElectronicSignatureResultDAO electronicSignatureResultDAO;

    @Autowired
    private SystemUserService systemUserService;

    @Autowired
    @Lazy
    private AnalysisService analysisService;

    @Autowired
    @Lazy
    private AnalysisReviewService analysisReviewService;

    @Autowired
    private CredentialVerificationService credentialVerificationService;

    // Injected rather than ConfigurationProperties.getInstance(): the static path
    // routes through SpringContext's static holder, which test slices must not
    // touch (mirrors the controller).
    @Autowired
    private ConfigurationProperties configurationProperties;

    /**
     * In-memory session tracking. Key: username, Value: session signing info. Note:
     * For distributed deployments, this should be replaced with Redis or similar.
     */
    private final Map<String, SigningSessionInfo> activeSessions = new ConcurrentHashMap<>();

    public ElectronicSignatureServiceImpl() {
        super(ElectronicSignature.class);
        this.auditTrailLog = true; // Enable audit trail for signatures
    }

    @Override
    protected ElectronicSignatureDAO getBaseObjectDAO() {
        return electronicSignatureDAO;
    }

    // ========================
    // Signature Execution
    // ========================

    private static final java.util.Set<String> VALID_RECORD_TYPES = java.util.Set.of("RESULT", "RESULT_BATCH",
            "ANALYSIS", "VALIDATION", "VALIDATION_BATCH", "QC_RESULT", "REPORT");

    /** Record types whose record id is an analysis id. */
    private static final Set<String> ANALYSIS_RECORD_TYPES = Set.of("RESULT", "ANALYSIS", "VALIDATION",
            "VALIDATION_BATCH");

    /**
     * Signed once for every result released together; record_id holds only the
     * first, so without sign-offs the batch is named by its order alone.
     */
    private static final Set<String> BATCH_RECORD_TYPES = Set.of("VALIDATION_BATCH");

    /**
     * A validator's signature: on one result (OGC-1754), or on a batch whose record
     * names its first.
     */
    private static final List<String> VALIDATION_RECORD_TYPES = List.of("VALIDATION", "VALIDATION_BATCH");

    /** Results entry signs each save of one result under this type. */
    private static final String RESULT_RECORD_TYPE = "RESULT";

    /** The meanings a save in results entry is signed under. */
    private static final Set<SignatureMeaning> RESULT_ENTRY_MEANINGS = Collections
            .unmodifiableSet(EnumSet.of(SignatureMeaning.AUTHORED, SignatureMeaning.MODIFIED));

    private static final int IN_LIST_CHUNK = 1000;

    @Override
    @Transactional
    public ElectronicSignature executeSignature(String username, String password, SignatureMeaning meaning,
            String recordType, Long recordId, String rejectionReason, String clientIp, String userAgent) {

        // 0. Validate required parameters
        if (meaning == null) {
            throw new IllegalArgumentException("Signature meaning is required");
        }
        if (recordId == null) {
            throw new IllegalArgumentException("Record ID is required");
        }
        if (recordType == null || !VALID_RECORD_TYPES.contains(recordType)) {
            throw new IllegalArgumentException("Invalid record type: must be one of " + VALID_RECORD_TYPES);
        }

        Signer signer = authenticateSigner(username, password);

        // 5. Validate rejection reason if meaning is REJECTED
        if (meaning == SignatureMeaning.REJECTED) {
            if (rejectionReason == null || rejectionReason.trim().isEmpty()) {
                throw new IllegalArgumentException("Rejection reason is required when rejecting");
            }
        }

        return recordSignature(signer, meaning, recordType, recordId, rejectionReason, clientIp, userAgent,
                Instant.now());
    }

    @Override
    @Transactional
    public List<ResultSigningGrant> grantResultSignatures(String username, String password,
            List<ResultSignature> results, String clientIp, String userAgent) {
        if (results == null || results.isEmpty()) {
            throw new IllegalArgumentException("At least one result to sign is required");
        }
        if (results.size() > MAX_RESULT_SIGNATURES) {
            throw new IllegalArgumentException(
                    "At most " + MAX_RESULT_SIGNATURES + " results can be signed together, not " + results.size());
        }
        for (ResultSignature result : results) {
            if (result == null || result.analysisId() == null) {
                throw new IllegalArgumentException("Each result to sign needs its analysis");
            }
            if (!RESULT_ENTRY_MEANINGS.contains(result.meaning())) {
                throw new IllegalArgumentException(
                        "A result entry is signed " + RESULT_ENTRY_MEANINGS + ", not " + result.meaning());
            }
        }

        Signer signer = authenticateSigner(username, password);
        requireAnalyses(results.stream().map(ResultSignature::analysisId).distinct().toList());

        Instant signedAt = Instant.now();
        dropExpiredGrants(signedAt);
        List<ResultSigningGrant> grants = new ArrayList<>(results.size());
        for (ResultSignature result : results) {
            String grant = UUID.randomUUID().toString();
            signingGrants.put(grant,
                    new SigningGrant(signer, result.meaning(), result.analysisId(), clientIp, userAgent, signedAt));
            grants.add(new ResultSigningGrant(result.analysisId(), result.meaning(), grant));
        }
        return grants;
    }

    @Override
    public IResultUpdate grantedResultRecorder(String signingGrant, String sysUserId, String analysisId) {
        if (signingGrant == null || signingGrant.isBlank()) {
            return NO_STEP;
        }
        SigningGrant grant = signingGrants.get(signingGrant);
        if (grant == null || expired(grant, Instant.now())
                || !Objects.equals(String.valueOf(grant.signer().userId()), sysUserId)
                || !Objects.equals(String.valueOf(grant.analysisId()), analysisId)
                || !signingGrants.remove(signingGrant, grant)) {
            if (grant != null && expired(grant, Instant.now())) {
                signingGrants.remove(signingGrant, grant);
            }
            throw new IllegalArgumentException("the signing grant presented is not one in force for user " + sysUserId
                    + " on analysis " + analysisId);
        }
        Integer analysis = Integer.valueOf(analysisId);
        return new Step(() -> {
            ElectronicSignature signature = recordSignature(grant.signer(), grant.meaning(), RESULT_RECORD_TYPE,
                    grant.analysisId(), null, grant.clientIp(), grant.userAgent(), grant.signedAt());
            electronicSignatureResultDAO.insert(new ElectronicSignatureResult(signature.getId(), analysis));
        });
    }

    /**
     * Results signed in a ceremony whose saves have not run yet, by grant. Held in
     * memory like the signing sessions: a grant outlives neither the server nor
     * {@link ElectronicSignatureService#SIGNING_GRANT_LIFETIME}.
     */
    private final Map<String, SigningGrant> signingGrants = new ConcurrentHashMap<>();

    /**
     * How long a grant can be used: {@link #SIGNING_GRANT_LIFETIME}, shorter in
     * tests.
     */
    private Duration signingGrantLifetime = SIGNING_GRANT_LIFETIME;

    /** A result signed in a ceremony, and who signed it, when and from where. */
    private record SigningGrant(Signer signer, SignatureMeaning meaning, Long analysisId, String clientIp,
            String userAgent, Instant signedAt) {
    }

    private boolean expired(SigningGrant grant, Instant now) {
        return grant.signedAt().plus(signingGrantLifetime).isBefore(now);
    }

    private void dropExpiredGrants(Instant now) {
        signingGrants.values().removeIf(grant -> expired(grant, now));
    }

    /**
     * Refuses analysis ids that name no analysis, so nothing is signed for them.
     */
    private void requireAnalyses(List<Long> analysisIds) {
        Set<String> found = analysisService
                .getAnalysesByIdsWithDetails(analysisIds.stream().map(String::valueOf).toList()).stream()
                .map(Analysis::getId).collect(Collectors.toSet());
        List<Long> missing = analysisIds.stream().filter(id -> !found.contains(String.valueOf(id))).toList();
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("No analysis " + missing + " to sign a result for");
        }
    }

    /** The user a signature is executed for, once their credentials passed. */
    private record Signer(String username, Long userId, String printedName, AuthMethod authMethod) {
    }

    /**
     * Checks that signatures are enabled, the user exists and is certified, and the
     * credentials are theirs (steps 1 to 4 of every ceremony).
     */
    private Signer authenticateSigner(String username, String password) {
        if (!isEsigEnabled()) {
            throw new IllegalStateException("Electronic signatures are not enabled for this site");
        }
        SystemUser user = systemUserService.getDataForLoginUser(username);
        if (user == null) {
            throw new IllegalArgumentException("User not found: " + username);
        }
        if (!isUserCertified(username)) {
            throw new IllegalArgumentException("User must complete first-use certification before signing");
        }
        AuthMethod authMethod = verifyCredentials(username, password);
        return new Signer(username, Long.parseLong(user.getId()), buildSignerName(user), authMethod);
    }

    /**
     * Records one signature, executed at {@code signedAt}, with the next place in
     * the signer's session. The place is given back if the transaction rolls back,
     * so the sequence stays accurate.
     */
    private ElectronicSignature recordSignature(Signer signer, SignatureMeaning meaning, String recordType,
            Long recordId, String rejectionReason, String clientIp, String userAgent, Instant signedAt) {
        int sessionSequence = advanceSessionSequence(signer.username());
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == TransactionSynchronization.STATUS_ROLLED_BACK) {
                    rollbackSessionSequence(signer.username());
                }
            }
        });

        ElectronicSignature signature = new ElectronicSignature();
        signature.setSignerId(signer.userId());
        signature.setSignerNamePrinted(signer.printedName());
        signature.setSignatureMeaning(meaning);
        signature.setSignedAt(Timestamp.from(signedAt.truncatedTo(ChronoUnit.MICROS)));
        signature.setRecordType(recordType);
        signature.setRecordId(recordId);
        signature.setRejectionReason(rejectionReason);
        signature.setSessionSigningSequence(sessionSequence);
        signature.setAuthMethod(signer.authMethod());
        signature.setClientIp(clientIp);
        signature.setUserAgent(truncateUserAgent(userAgent));
        signature.setSysUserId(signer.userId().toString());

        Long id = insert(signature);
        return get(id);
    }

    // ========================
    // Signature Queries
    // ========================

    @Override
    @Transactional(readOnly = true)
    public List<ElectronicSignature> getSignaturesForRecord(String recordType, Long recordId) {
        return electronicSignatureDAO.getSignaturesByRecord(recordType, recordId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ElectronicSignature> getValidationSignatures(Long analysisId) {
        return electronicSignatureDAO.getSignaturesOnResult(VALIDATION_RECORD_TYPES, analysisId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ElectronicSignature> getResultEntrySignature(Long analysisId) {
        List<ElectronicSignature> entries = electronicSignatureDAO.getSignaturesByRecord(RESULT_RECORD_TYPE, analysisId)
                .stream().filter(this::entersAResult).toList();
        if (entries.isEmpty()) {
            return Optional.empty();
        }
        Set<Long> saved = electronicSignatureResultDAO
                .findBySignatureIds(entries.stream().map(ElectronicSignature::getId).toList()).stream()
                .filter(link -> Objects.equals(Long.valueOf(link.getAnalysisId()), analysisId))
                .map(ElectronicSignatureResult::getElectronicSignatureId).collect(Collectors.toSet());
        return entries.stream().filter(signature -> saved.contains(signature.getId()))
                .max(Comparator
                        .comparing(ElectronicSignature::getSignedAt, Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(ElectronicSignature::getId));
    }

    private boolean entersAResult(ElectronicSignature signature) {
        return signature.getSignatureMeaning() == SignatureMeaning.AUTHORED
                || signature.getSignatureMeaning() == SignatureMeaning.MODIFIED;
    }

    @Override
    @Transactional(readOnly = true)
    public IResultUpdate enteredResultRecorder(Long signatureId, String sysUserId, String analysisId) {
        if (signatureId == null || analysisId == null) {
            return NO_STEP;
        }
        ElectronicSignature signature = electronicSignatureDAO.get(signatureId).orElse(null);
        if (signature == null || !Objects.equals(String.valueOf(signature.getSignerId()), sysUserId)
                || !entersAResult(signature) || !RESULT_RECORD_TYPE.equals(signature.getRecordType())
                || !Objects.equals(String.valueOf(signature.getRecordId()), analysisId)) {
            LogEvent.logWarn(getClass().getSimpleName(), "enteredResultRecorder",
                    "signature " + signatureId + " is not a result entry signed by user " + sysUserId + " for analysis "
                            + analysisId + ": the save is not recorded under it");
            return NO_STEP;
        }
        Integer analysis = Integer.valueOf(analysisId);
        return new Step(() -> {
            if (!electronicSignatureResultDAO.findBySignatureIds(List.of(signatureId)).isEmpty()) {
                LogEvent.logWarn(getClass().getSimpleName(), "enteredResultRecorder",
                        "signature " + signatureId + " already recorded a save: this save of analysis " + analysisId
                                + " is not recorded under it");
                return;
            }
            electronicSignatureResultDAO.insert(new ElectronicSignatureResult(signatureId, analysis));
        });
    }

    @Override
    @Transactional(readOnly = true)
    public IResultUpdate releasedResultsRecorder(Long signatureId, String sysUserId, Collection<String> requestedIds,
            Collection<String> releasedIds) {
        if (signatureId == null || releasedIds == null || releasedIds.isEmpty()) {
            return NO_STEP;
        }
        ElectronicSignature signature = electronicSignatureDAO.get(signatureId).orElse(null);
        if (signature == null || !Objects.equals(String.valueOf(signature.getSignerId()), sysUserId)
                || signature.getSignatureMeaning() != SignatureMeaning.VALIDATED_AND_RELEASED
                || !BATCH_RECORD_TYPES.contains(signature.getRecordType()) || requestedIds == null
                || !requestedIds.contains(String.valueOf(signature.getRecordId()))) {
            LogEvent.logWarn(getClass().getSimpleName(), "releasedResultsRecorder",
                    "signature " + signatureId + " is not a batch validation signed by user " + sysUserId
                            + " for the results requested: the results released are not recorded");
            return NO_STEP;
        }
        List<Integer> released = releasedIds.stream().filter(Objects::nonNull).map(Integer::valueOf).distinct()
                .toList();
        return new Step(() -> {
            if (!electronicSignatureResultDAO.findBySignatureIds(List.of(signatureId)).isEmpty()) {
                LogEvent.logWarn(getClass().getSimpleName(), "releasedResultsRecorder", "signature " + signatureId
                        + " already recorded a release: the results released now are not recorded under it");
                return;
            }
            released.forEach(analysisId -> electronicSignatureResultDAO
                    .insert(new ElectronicSignatureResult(signatureId, analysisId)));
        });
    }

    private static final IResultUpdate NO_STEP = new Step(() -> {
    });

    /** Work done inside the result save's transaction, as its other updaters. */
    private record Step(Runnable run) implements IResultUpdate {

        @Override
        public void transactionalUpdate(IResultSaveService resultService) {
            run.run();
        }

        @Override
        public void postTransactionalCommitUpdate(IResultSaveService resultService) {
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<ElectronicSignature> getSignaturesByUser(Long userId) {
        return electronicSignatureDAO.getSignaturesBySigner(userId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ElectronicSignature> getSignaturesByMeaning(SignatureMeaning meaning) {
        return electronicSignatureDAO.getSignaturesByMeaning(meaning);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ElectronicSignature> getSignaturesInDateRange(Timestamp startDate, Timestamp endDate) {
        return electronicSignatureDAO.getSignaturesInDateRange(startDate, endDate);
    }

    @Override
    @Transactional(readOnly = true)
    public long countSignaturesInDateRange(Timestamp startDate, Timestamp endDate) {
        return electronicSignatureDAO.countSignaturesInDateRange(startDate, endDate);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ElectronicSignature> searchSignatures(Timestamp startDate, Timestamp endDate, Long signerId,
            SignatureMeaning meaning, String recordType, int page, int pageSize) {
        return electronicSignatureDAO.searchSignatures(startDate, endDate, signerId, meaning, recordType, page,
                pageSize);
    }

    @Override
    @Transactional(readOnly = true)
    public long countSearchSignatures(Timestamp startDate, Timestamp endDate, Long signerId, SignatureMeaning meaning,
            String recordType) {
        return electronicSignatureDAO.countSearchSignatures(startDate, endDate, signerId, meaning, recordType);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ElectronicSignature> searchSignatures(Timestamp startDate, Timestamp endDate, Long signerId,
            SignatureMeaning meaning, String recordType, String text, int page, int pageSize) {
        return electronicSignatureDAO.searchSignatures(startDate, endDate, signerId, meaning, recordType, text,
                typesNamedBy(text), page, pageSize);
    }

    @Override
    @Transactional(readOnly = true)
    public long countSearchSignatures(Timestamp startDate, Timestamp endDate, Long signerId, SignatureMeaning meaning,
            String recordType, String text) {
        return electronicSignatureDAO.countSearchSignatures(startDate, endDate, signerId, meaning, recordType, text,
                typesNamedBy(text));
    }

    /**
     * The record types whose name, as the Subject column shows it, holds the typed
     * text, ignoring case and accents.
     */
    private Set<String> typesNamedBy(String text) {
        if (text == null || text.isBlank()) {
            return Set.of();
        }
        String typed = folded(text);
        return VALID_RECORD_TYPES.stream().filter(type -> folded(recordTypeLabel(type)).contains(typed))
                .collect(Collectors.toSet());
    }

    private static String folded(String value) {
        return Normalizer.normalize(value.trim().toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}",
                "");
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, String> describeSubjects(List<ElectronicSignature> signatures) {
        List<ElectronicSignature> onAnalyses = signatures.stream().filter(this::recordsAnalysis).toList();
        Map<Long, List<String>> signedOff = new HashMap<>();
        for (List<Long> ids : chunks(onAnalyses.stream().map(ElectronicSignature::getId).toList())) {
            analysisReviewService.analysisIdsSignedBy(ids)
                    .forEach((signatureId, analysisIds) -> signedOff.put(signatureId, new ArrayList<>(analysisIds)));
            for (ElectronicSignatureResult released : electronicSignatureResultDAO.findBySignatureIds(ids)) {
                List<String> analysisIds = signedOff.computeIfAbsent(released.getElectronicSignatureId(),
                        id -> new ArrayList<>());
                String analysisId = String.valueOf(released.getAnalysisId());
                if (!analysisIds.contains(analysisId)) {
                    analysisIds.add(analysisId);
                }
            }
        }
        Set<String> analysisIds = new LinkedHashSet<>();
        for (ElectronicSignature signature : onAnalyses) {
            analysisIds.add(String.valueOf(signature.getRecordId()));
            analysisIds.addAll(signedOff.getOrDefault(signature.getId(), List.of()));
        }
        Map<String, Analysis> analyses = new HashMap<>();
        for (List<String> ids : chunks(new ArrayList<>(analysisIds))) {
            analysisService.getAnalysesByIdsWithDetails(ids)
                    .forEach(analysis -> analyses.put(analysis.getId(), analysis));
        }
        Map<Long, String> subjects = new HashMap<>();
        for (ElectronicSignature signature : signatures) {
            subjects.put(signature.getId(),
                    describe(signature, signedOff.getOrDefault(signature.getId(), List.of()), analyses));
        }
        return subjects;
    }

    /**
     * Whether the signature's record id can name a result: analysis keys are read
     * as int, so a larger id names none and is shown as the plain record.
     */
    private boolean recordsAnalysis(ElectronicSignature signature) {
        Long recordId = signature.getRecordId();
        return ANALYSIS_RECORD_TYPES.contains(signature.getRecordType()) && recordId != null && recordId > 0
                && recordId <= Integer.MAX_VALUE;
    }

    /**
     * A batch of one names the one result it signed off or released, which need not
     * be its record: a batch skips a row that was released elsewhere first.
     */
    private String describe(ElectronicSignature signature, List<String> signedOff, Map<String, Analysis> analyses) {
        String type = signature.getRecordType();
        if (type == null) {
            return "";
        }
        if (recordsAnalysis(signature)) {
            if (signedOff.size() > 1) {
                String labNumbers = signedOff.stream().map(analyses::get).map(this::labNumber).filter(Objects::nonNull)
                        .distinct().collect(Collectors.joining(", "));
                return MessageUtil.getMessage("esig.subject.many",
                        new String[] { recordTypeLabel(type), String.valueOf(signedOff.size()), labNumbers });
            }
            Analysis analysis = analyses
                    .get(signedOff.size() == 1 ? signedOff.get(0) : String.valueOf(signature.getRecordId()));
            String labNumber = labNumber(analysis);
            if (labNumber != null && signedOff.isEmpty() && BATCH_RECORD_TYPES.contains(type)) {
                return MessageUtil.getMessage("esig.subject.batch", new String[] { recordTypeLabel(type), labNumber });
            }
            if (labNumber != null && analysis.getTest() != null) {
                return MessageUtil.getMessage("esig.subject.analysis", new String[] { recordTypeLabel(type),
                        TestServiceImpl.getUserLocalizedTestName(analysis.getTest()), labNumber });
            }
        }
        if (signature.getRecordId() == null) {
            return recordTypeLabel(type);
        }
        return MessageUtil.getMessage("esig.subject.record",
                new String[] { recordTypeLabel(type), String.valueOf(signature.getRecordId()) });
    }

    private String labNumber(Analysis analysis) {
        if (analysis == null || analysis.getSampleItem() == null || analysis.getSampleItem().getSample() == null) {
            return null;
        }
        return analysis.getSampleItem().getSample().getAccessionNumber();
    }

    private String recordTypeLabel(String type) {
        return VALID_RECORD_TYPES.contains(type) ? MessageUtil.getMessage("esig.recordType." + type) : type;
    }

    private static <T> List<List<T>> chunks(List<T> values) {
        List<List<T>> chunks = new ArrayList<>();
        for (int start = 0; start < values.size(); start += IN_LIST_CHUNK) {
            chunks.add(values.subList(start, Math.min(values.size(), start + IN_LIST_CHUNK)));
        }
        return chunks;
    }

    // ========================
    // First-Use Certification
    // ========================

    @Override
    @Transactional(readOnly = true)
    public boolean isUserCertified(String username) {
        Long userId = getUserIdByUsername(username);
        if (userId == null) {
            return false;
        }
        return electronicSignatureDAO.isUserCertified(userId);
    }

    @Override
    @Transactional
    public EsigFirstUseCertification certifyUser(String username, String password, String certificationText,
            String clientIp, String userAgent) {

        // 1. Look up user by username
        SystemUser user = systemUserService.getDataForLoginUser(username);
        if (user == null) {
            throw new IllegalArgumentException("User not found: " + username);
        }
        Long userId = Long.parseLong(user.getId());

        // 2. Check if already certified
        if (electronicSignatureDAO.isUserCertified(userId)) {
            throw new IllegalArgumentException("User is already certified");
        }

        // 3. Validate certification text is non-empty
        if (certificationText == null || certificationText.trim().isEmpty()) {
            throw new IllegalArgumentException("Certification text is required");
        }

        // 4. Verify credentials
        verifyCredentials(username, password);

        // 5. Create certification record
        EsigFirstUseCertification certification = new EsigFirstUseCertification();
        certification.setUserId(userId);
        certification.setCertifiedAt(Timestamp.from(Instant.now()));
        certification.setCertificationText(certificationText);
        certification.setClientIp(clientIp);
        certification.setUserAgent(truncateUserAgent(userAgent));
        certification.setSysUserId(userId.toString());

        // 5. Save and return (entity is already managed after persist+flush)
        electronicSignatureDAO.insertCertification(certification);
        return certification;
    }

    @Override
    @Transactional
    public void revokeCertification(String username) {
        Long userId = getUserIdByUsername(username);
        if (userId == null) {
            throw new IllegalArgumentException("User not found: " + username);
        }
        EsigFirstUseCertification certification = electronicSignatureDAO.getCertificationByUserId(userId);
        if (certification == null) {
            return; // Already not certified — idempotent
        }
        electronicSignatureDAO.deleteCertification(certification);
    }

    @Override
    @Transactional(readOnly = true)
    public List<EsigFirstUseCertification> getAllCertifications() {
        return electronicSignatureDAO.getAllCertifications();
    }

    // ========================
    // Signing Session
    // ========================

    @Override
    public boolean hasActiveSigningSession(String username) {
        SigningSessionInfo session = activeSessions.get(username);
        return session != null && !session.isExpired(getSessionTimeoutMinutes());
    }

    @Override
    public int getSessionSigningCount(String username) {
        SigningSessionInfo session = activeSessions.get(username);
        if (session != null && !session.isExpired(getSessionTimeoutMinutes())) {
            return session.getSigningCount();
        }
        return 0;
    }

    @Override
    public void clearSigningSession(String username) {
        activeSessions.remove(username);
    }

    // ========================
    // Feature Toggle
    // ========================

    @Override
    public boolean isEsigEnabled() {
        String enabled = configurationProperties.getPropertyValue(Property.ELECTRONIC_SIGNATURE_ENABLED);
        return "true".equalsIgnoreCase(enabled);
    }

    // ========================
    // Private Helper Methods
    // ========================

    /**
     * Verify user credentials against the authentication provider.
     *
     * @return the authentication method used
     * @throws IllegalArgumentException if credentials are invalid
     */
    private AuthMethod verifyCredentials(String username, String password) {
        return credentialVerificationService.verifyCredentialsByLoginName(username, password);
    }

    /**
     * Look up user ID by username.
     *
     * @return user ID or null if not found
     */
    private Long getUserIdByUsername(String username) {
        if (username == null || username.isEmpty()) {
            return null;
        }
        SystemUser user = systemUserService.getDataForLoginUser(username);
        if (user == null) {
            return null;
        }
        return Long.parseLong(user.getId());
    }

    /**
     * Build the printed name for signature manifestation.
     */
    private String buildSignerName(SystemUser user) {
        String firstName = user.getFirstName();
        String lastName = user.getLastName();

        if (firstName != null && lastName != null) {
            return firstName + " " + lastName;
        } else if (lastName != null) {
            return lastName;
        } else if (firstName != null) {
            return firstName;
        } else {
            return user.getLoginName();
        }
    }

    /**
     * Atomically advance the session counter and return the new sequence number.
     * Uses ConcurrentHashMap.compute() so concurrent calls for the same username
     * are serialized — no two threads can get the same sequence number.
     */
    private int advanceSessionSequence(String username) {
        SigningSessionInfo session = activeSessions.compute(username, (key, existing) -> {
            if (existing == null || existing.isExpired(getSessionTimeoutMinutes())) {
                return new SigningSessionInfo();
            } else {
                existing.incrementSigningCount();
                return existing;
            }
        });
        return session.getSigningCount();
    }

    /**
     * Roll back the session counter on transaction failure so the sequence stays
     * accurate.
     */
    private void rollbackSessionSequence(String username) {
        activeSessions.computeIfPresent(username, (key, existing) -> {
            int count = existing.decrementSigningCount();
            return count <= 0 ? null : existing;
        });
    }

    /**
     * Truncate user agent to fit database column.
     */
    private String truncateUserAgent(String userAgent) {
        if (userAgent == null) {
            return null;
        }
        return userAgent.length() > 500 ? userAgent.substring(0, 500) : userAgent;
    }

    // ========================
    // Inner Classes
    // ========================

    /**
     * Get the configured session timeout in minutes. Defaults to 30 minutes per
     * industry standard for 21 CFR Part 11 compliance.
     */
    private long getSessionTimeoutMinutes() {
        String value = configurationProperties.getPropertyValue(Property.ESIG_SESSION_TIMEOUT_MINUTES);
        if (value != null && !value.isEmpty()) {
            try {
                long minutes = Long.parseLong(value);
                if (minutes > 0) {
                    return minutes;
                }
            } catch (NumberFormatException e) {
                LogEvent.logWarn(getClass().getSimpleName(), "getSessionTimeoutMinutes",
                        "Invalid ESIG_SESSION_TIMEOUT_MINUTES value: " + value + ". Using default "
                                + DEFAULT_SESSION_TIMEOUT_MINUTES + " minutes.");
            }
        }
        return DEFAULT_SESSION_TIMEOUT_MINUTES;
    }

    private static final long DEFAULT_SESSION_TIMEOUT_MINUTES = 30;

    /**
     * Tracks signing session state for a user.
     */
    private static class SigningSessionInfo {
        private volatile Instant lastActivityAt;
        private final AtomicInteger signingCount;

        public SigningSessionInfo() {
            this.lastActivityAt = Instant.now();
            this.signingCount = new AtomicInteger(1);
        }

        public int getSigningCount() {
            return signingCount.get();
        }

        public void incrementSigningCount() {
            this.signingCount.incrementAndGet();
            this.lastActivityAt = Instant.now();
        }

        public int decrementSigningCount() {
            return this.signingCount.decrementAndGet();
        }

        public boolean isExpired(long timeoutMinutes) {
            return Instant.now().isAfter(lastActivityAt.plusSeconds(timeoutMinutes * 60));
        }
    }
}
