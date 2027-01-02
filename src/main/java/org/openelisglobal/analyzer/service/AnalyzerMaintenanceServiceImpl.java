package org.openelisglobal.analyzer.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.openelisglobal.alert.service.AlertService;
import org.openelisglobal.alert.valueholder.Alert;
import org.openelisglobal.alert.valueholder.AlertSeverity;
import org.openelisglobal.alert.valueholder.AlertType;
import org.openelisglobal.analyzer.dao.AnalyzerMaintenanceCertificateDAO;
import org.openelisglobal.analyzer.dao.AnalyzerMaintenanceEventDAO;
import org.openelisglobal.analyzer.form.MaintenanceEventRequest;
import org.openelisglobal.analyzer.valueholder.Analyzer;
import org.openelisglobal.analyzer.valueholder.AnalyzerMaintenanceCertificate;
import org.openelisglobal.analyzer.valueholder.AnalyzerMaintenanceEvent;
import org.openelisglobal.analyzer.valueholder.MaintenanceOutcome;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.dictionarycategory.service.DictionaryCategoryService;
import org.openelisglobal.dictionarycategory.valueholder.DictionaryCategory;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AnalyzerMaintenanceServiceImpl extends AuditableBaseObjectServiceImpl<AnalyzerMaintenanceEvent, String>
        implements AnalyzerMaintenanceService {

    private static final byte[] PDF_SIGNATURE = "%PDF-".getBytes(StandardCharsets.US_ASCII);

    private static final String PDF = "application/pdf";

    /**
     * The largest values numeric(8,2) downtime_hours and numeric(12,2) cost hold.
     */
    static final BigDecimal MAX_DOWNTIME_HOURS = new BigDecimal("999999.99");

    static final BigDecimal MAX_COST = new BigDecimal("9999999999.99");

    private static final Pattern AUDITED_FIELD = Pattern.compile("<([A-Za-z][A-Za-z0-9._-]*)>");

    private static final Set<String> STATUS_FIELDS = Set.of("archived", "archivedByUserId", "archivedAt",
            "verifiedByUserId", "verifiedAt", "lastupdated");

    private final AnalyzerMaintenanceEventDAO eventDAO;
    private final AnalyzerMaintenanceCertificateDAO certificateDAO;
    private final AnalyzerService analyzerService;
    private final InstrumentRegisterService instrumentRegisterService;
    private final DictionaryService dictionaryService;
    private final DictionaryCategoryService dictionaryCategoryService;
    private final SystemUserService systemUserService;
    private final AlertService alertService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public AnalyzerMaintenanceServiceImpl(AnalyzerMaintenanceEventDAO eventDAO,
            AnalyzerMaintenanceCertificateDAO certificateDAO, AnalyzerService analyzerService,
            InstrumentRegisterService instrumentRegisterService, DictionaryService dictionaryService,
            DictionaryCategoryService dictionaryCategoryService, SystemUserService systemUserService,
            AlertService alertService) {
        super(AnalyzerMaintenanceEvent.class);
        this.auditTrailLog = true;
        this.eventDAO = eventDAO;
        this.certificateDAO = certificateDAO;
        this.analyzerService = analyzerService;
        this.instrumentRegisterService = instrumentRegisterService;
        this.dictionaryService = dictionaryService;
        this.dictionaryCategoryService = dictionaryCategoryService;
        this.systemUserService = systemUserService;
        this.alertService = alertService;
    }

    @Override
    protected AnalyzerMaintenanceEventDAO getBaseObjectDAO() {
        return eventDAO;
    }

    @Override
    @Transactional(readOnly = true)
    public List<InstrumentKindOption> eventTypes() {
        DictionaryCategory category = dictionaryCategoryService.getDictionaryCategoryByName(TYPE_CATEGORY);
        if (category == null || category.getId() == null) {
            return List.of();
        }
        List<Dictionary> entries = dictionaryService.getDictionaryEntriesByCategoryId(category.getId());
        if (entries == null) {
            return List.of();
        }
        return entries.stream()
                .sorted((left, right) -> Integer.compare(left.getSortOrder() == null ? 0 : left.getSortOrder(),
                        right.getSortOrder() == null ? 0 : right.getSortOrder()))
                .map(entry -> new InstrumentKindOption(entry.getId(), entry.getLocalAbbreviation(),
                        entry.getLocalizedName(), IActionConstants.YES.equals(entry.getIsActive())))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MaintenanceInstrumentOption> instruments() {
        return instrumentRegisterService.detailsByAnalyzerId().values().stream()
                .map(details -> new MaintenanceInstrumentOption(details.analyzerId(), details.name(),
                        details.kindLabel(), isRetired(details.status())))
                .sorted((left, right) -> String.CASE_INSENSITIVE_ORDER.compare(nullToEmpty(left.name()),
                        nullToEmpty(right.name())))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public MaintenanceLog log(Collection<String> analyzerIds, boolean includeArchived, LocalDate today) {
        Set<String> scope = analyzerIds == null ? Set.of()
                : analyzerIds.stream().filter(id -> id != null && !id.isBlank()).map(String::trim)
                        .collect(Collectors.toSet());
        List<AnalyzerMaintenanceEvent> withArchived = eventDAO.findEvents(scope, true);
        List<AnalyzerMaintenanceEvent> events = includeArchived ? withArchived
                : withArchived.stream().filter(event -> !event.isArchived()).toList();
        Map<String, InstrumentDetails> instruments = instrumentRegisterService.detailsByAnalyzerId();
        Map<String, MaintenanceDue.State> dueStates = new HashMap<>();
        int overdue = 0;
        int dueSoon = 0;
        int dueIn30Days = 0;
        for (AnalyzerMaintenanceEvent current : MaintenanceDue.current(withArchived)) {
            InstrumentDetails instrument = instruments.get(current.getAnalyzerId());
            if (instrument == null || isRetired(instrument.status())) {
                continue;
            }
            MaintenanceDue.State state = MaintenanceDue.state(current.getNextDueDate(), today);
            if (state != null) {
                dueStates.put(current.getId(), state);
            }
            if (state == MaintenanceDue.State.OVERDUE) {
                overdue++;
            } else if (state == MaintenanceDue.State.DUE_SOON) {
                dueSoon++;
            }
            if (!current.getNextDueDate().isBefore(today)
                    && !current.getNextDueDate().isAfter(today.plusDays(MaintenanceDue.DUE_WITHIN_DAYS))) {
                dueIn30Days++;
            }
        }
        Map<String, InstrumentKindOption> types = typesById();
        Map<String, String> names = new HashMap<>();
        List<MaintenanceEventView> views = events.stream()
                .map(event -> view(event, instruments, types, names, dueStates.get(event.getId()))).toList();
        return new MaintenanceLog(views, overdue, dueSoon, dueIn30Days);
    }

    @Override
    @Transactional
    public MaintenanceEventView create(MaintenanceEventRequest request, String userId) {
        AnalyzerMaintenanceEvent event = new AnalyzerMaintenanceEvent();
        describe(event, require(request), null);
        event.setLoggedByUserId(userId);
        event.setLoggedAt(OffsetDateTime.now());
        event.setArchived(false);
        event.setSysUserId(userId);
        String id = insert(event);
        refreshDueAlerts(LocalDate.now(), userId);
        return view(find(id));
    }

    @Override
    @Transactional
    public MaintenanceEventView update(String eventId, MaintenanceEventRequest request, String userId) {
        AnalyzerMaintenanceEvent persisted = find(eventId);
        if (persisted.isVerified()) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.lockedVerified",
                    "A verified event is locked; log a new event that corrects it");
        }
        if (persisted.isArchived()) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.archived",
                    "An archived event is unarchived before it is changed");
        }
        if (request != null && (request.getVersion() == null || !request.getVersion().equals(versionOf(persisted)))) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.changedBeforeSave",
                    "The event changed after it was opened; open it again before saving");
        }
        AnalyzerMaintenanceEvent update = copyOf(persisted);
        describe(update, require(request), persisted);
        update.setSysUserId(userId);
        update(update);
        refreshDueAlerts(LocalDate.now(), userId);
        return view(find(eventId));
    }

    @Override
    @Transactional
    public MaintenanceEventView verify(String eventId, String version, String userId) {
        AnalyzerMaintenanceEvent persisted = find(eventId);
        if (persisted.isArchived()) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.archived",
                    "An archived event is unarchived before it is changed");
        }
        if (persisted.isVerified()) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.alreadyVerified",
                    "The event is already verified");
        }
        if (persisted.getOutcome() != MaintenanceOutcome.COMPLETED) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.verifyNotCompleted",
                    "Only a completed event is verified");
        }
        if (sameUser(userId, persisted.getPerformedByUserId()) || sameUser(userId, persisted.getLoggedByUserId())) {
            throw new AnalyzerRequestException("validation.analyzer.maintenance.selfVerify",
                    "You cannot verify an event you performed or logged");
        }
        if (version == null || !version.equals(versionOf(persisted))) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.changedSinceOpened",
                    "The event changed after it was opened; open it again and check it before verifying");
        }
        if (editedBy(eventId, userId)) {
            throw new AnalyzerRequestException("validation.analyzer.maintenance.editorVerify",
                    "You cannot verify an event you edited");
        }
        AnalyzerMaintenanceEvent update = copyOf(persisted);
        update.setVerifiedByUserId(userId);
        update.setVerifiedAt(OffsetDateTime.now());
        update.setSysUserId(userId);
        update(update);
        return view(find(eventId));
    }

    @Override
    @Transactional
    public MaintenanceEventView archive(String eventId, String userId) {
        AnalyzerMaintenanceEvent persisted = find(eventId);
        if (persisted.isArchived()) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.alreadyArchived",
                    "The event is already archived");
        }
        AnalyzerMaintenanceEvent update = copyOf(persisted);
        update.setArchived(true);
        update.setArchivedByUserId(userId);
        update.setArchivedAt(OffsetDateTime.now());
        update.setSysUserId(userId);
        update(update);
        refreshDueAlerts(LocalDate.now(), userId);
        return view(find(eventId));
    }

    @Override
    @Transactional
    public MaintenanceEventView unarchive(String eventId, String userId) {
        AnalyzerMaintenanceEvent persisted = find(eventId);
        if (!persisted.isArchived()) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.notArchived", "The event is not archived");
        }
        AnalyzerMaintenanceEvent update = copyOf(persisted);
        update.setArchived(false);
        update.setArchivedByUserId(null);
        update.setArchivedAt(null);
        update.setSysUserId(userId);
        update(update);
        refreshDueAlerts(LocalDate.now(), userId);
        return view(find(eventId));
    }

    @Override
    @Transactional
    public MaintenanceEventView attachCertificate(String eventId, String fileName, String contentType, byte[] content,
            String userId) {
        AnalyzerMaintenanceEvent persisted = find(eventId);
        if (persisted.isVerified()) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.certificateLocked",
                    "The certificate of a verified event cannot be replaced; log a new event that corrects it");
        }
        if (persisted.isArchived()) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.archived",
                    "An archived event is unarchived before it is changed");
        }
        if (content == null || content.length == 0) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.certificateEmpty",
                    "The certificate file is empty");
        }
        if (content.length > MAX_CERTIFICATE_BYTES) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.certificateTooLarge",
                    "The certificate file is larger than 10 MB");
        }
        if (contentType == null || !PDF.equalsIgnoreCase(contentType.trim()) || !startsWithPdfSignature(content)) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.certificateNotPdf",
                    "The certificate file must be a PDF");
        }
        AnalyzerMaintenanceCertificate certificate = certificateDAO.get(eventId).orElse(null);
        boolean replacing = certificate != null;
        if (!replacing) {
            certificate = new AnalyzerMaintenanceCertificate();
            certificate.setId(eventId);
        }
        certificate.setContentType(PDF);
        certificate.setFileSizeBytes(content.length);
        certificate.setFileContent(content);
        certificate.setUploadedByUserId(userId);
        OffsetDateTime uploadedAt = OffsetDateTime.now();
        certificate.setUploadedAt(uploadedAt);
        certificate.setSysUserId(userId);
        if (replacing) {
            certificateDAO.update(certificate);
        } else {
            certificateDAO.insert(certificate);
        }
        AnalyzerMaintenanceEvent update = copyOf(persisted);
        update.setCertificateFileName(safeFileName(fileName));
        update.setCertificateUploadedAt(uploadedAt);
        update.setSysUserId(userId);
        update(update);
        return view(find(eventId));
    }

    @Override
    @Transactional(readOnly = true)
    public MaintenanceCertificateFile certificate(String eventId) {
        AnalyzerMaintenanceEvent event = find(eventId);
        AnalyzerMaintenanceCertificate certificate = certificateDAO.get(eventId).orElse(null);
        if (certificate == null || certificate.getFileContent() == null) {
            return null;
        }
        String fileName = event.getCertificateFileName() == null ? "certificate-" + eventId + ".pdf"
                : event.getCertificateFileName();
        return new MaintenanceCertificateFile(fileName, certificate.getContentType(), certificate.getFileContent());
    }

    @Override
    @Transactional
    public void refreshDueAlerts(LocalDate today, String userId) {
        eventDAO.lockAlerts();
        Map<String, InstrumentDetails> instruments = instrumentRegisterService.detailsByAnalyzerId();
        Map<String, InstrumentKindOption> types = typesById();
        Map<String, AnalyzerMaintenanceEvent> due = new LinkedHashMap<>();
        Map<String, AlertSeverity> severities = new HashMap<>();
        Map<String, String> endings = new HashMap<>();
        for (AnalyzerMaintenanceEvent current : MaintenanceDue.current(eventDAO.findEvents(Set.of(), true))) {
            InstrumentDetails instrument = instruments.get(current.getAnalyzerId());
            String ref = AnalyzerMaintenanceService.alertRef(current.getAnalyzerId(), current.getEventTypeId());
            if (instrument == null || isRetired(instrument.status())) {
                endings.put(ref, instrument == null ? DUE_ENDED_GONE : DUE_ENDED_RETIRED);
                continue;
            }
            LocalDate dueDate = current.getNextDueDate();
            if (dueDate.isAfter(today.plusDays(MaintenanceDue.DUE_SOON_DAYS))) {
                endings.put(ref, DUE_ENDED_LATER);
                continue;
            }
            due.put(ref, current);
            severities.put(ref, dueDate.isAfter(today) ? AlertSeverity.WARNING : AlertSeverity.CRITICAL);
        }
        Map<String, Alert> outstanding = new HashMap<>();
        Integer actor = Integer.valueOf(userId);
        for (Alert alert : alertService.getOutstandingAlerts(ALERT_ENTITY_TYPE, AlertType.EQUIPMENT_MAINTENANCE_DUE)) {
            if (alert.getAlertEntityRef() != null && due.containsKey(alert.getAlertEntityRef())) {
                outstanding.put(alert.getAlertEntityRef(), alert);
            } else {
                alertService.resolveAlert(alert.getId(), actor,
                        endings.getOrDefault(alert.getAlertEntityRef(), DUE_ENDED_UNSCHEDULED));
            }
        }
        for (Map.Entry<String, AnalyzerMaintenanceEvent> entry : due.entrySet()) {
            AlertSeverity severity = severities.get(entry.getKey());
            AnalyzerMaintenanceEvent event = entry.getValue();
            InstrumentDetails instrument = instruments.get(event.getAnalyzerId());
            InstrumentKindOption type = types.get(event.getEventTypeId());
            String typeLabel = type == null ? "Maintenance" : type.label();
            String message = severity == AlertSeverity.CRITICAL
                    ? typeLabel + " of " + instrument.name() + " was due on " + event.getNextDueDate()
                    : typeLabel + " of " + instrument.name() + " is due on " + event.getNextDueDate();
            Map<String, Object> context = context(event, instrument, typeLabel);
            Alert existing = outstanding.get(entry.getKey());
            if (existing != null && existing.getSeverity() == AlertSeverity.CRITICAL
                    && severity == AlertSeverity.WARNING) {
                alertService.resolveAlert(existing.getId(), actor, "Resolved automatically: the due date moved later");
                existing = null;
            }
            if (existing != null && existing.getSeverity() == severity) {
                if (!message.equals(existing.getMessage()) || !sameContext(existing.getContextData(), context)) {
                    existing.setMessage(message);
                    existing.setContextData(json(context));
                    alertService.update(existing);
                }
                continue;
            }
            alertService.createAlert(AlertType.EQUIPMENT_MAINTENANCE_DUE, ALERT_ENTITY_TYPE, entry.getKey(), severity,
                    message, json(context));
        }
    }

    private Map<String, Object> context(AnalyzerMaintenanceEvent event, InstrumentDetails instrument,
            String typeLabel) {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("eventId", event.getId());
        context.put("analyzerId", event.getAnalyzerId());
        context.put("analyzerName", instrument.name());
        context.put("eventTypeId", event.getEventTypeId());
        context.put("eventType", typeLabel);
        context.put("dueDate", event.getNextDueDate().toString());
        return context;
    }

    private String json(Map<String, Object> context) {
        try {
            return objectMapper.writeValueAsString(context);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }

    /**
     * Whether a stored alert context (jsonb, so its spacing and key order are the
     * database's) holds the same values as the one computed now.
     */
    private boolean sameContext(String stored, Map<String, Object> context) {
        if (stored == null) {
            return false;
        }
        try {
            return objectMapper.readTree(stored).equals(objectMapper.valueToTree(context));
        } catch (JsonProcessingException e) {
            return false;
        }
    }

    private void describe(AnalyzerMaintenanceEvent event, MaintenanceEventRequest request,
            AnalyzerMaintenanceEvent persisted) {
        String analyzerId = trimToNull(request.getAnalyzerId());
        if (analyzerId == null) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.instrumentRequired",
                    "The instrument is required");
        }
        Analyzer analyzer = analyzerService.getAll().stream().filter(candidate -> analyzerId.equals(candidate.getId()))
                .findFirst()
                .orElseThrow(() -> new AnalyzerRequestException("analyzer.maintenance.error.instrumentUnknown",
                        "The instrument is not in the register"));
        boolean sameInstrument = persisted != null && analyzerId.equals(persisted.getAnalyzerId());
        if (analyzer.getStatus() == Analyzer.AnalyzerStatus.RETIRED && !sameInstrument) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.instrumentRetired",
                    "A retired instrument takes no new maintenance event");
        }
        String typeId = trimToNull(request.getEventTypeId());
        if (typeId == null) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.typeRequired", "The event type is required");
        }
        if (!typesById().containsKey(typeId)) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.typeUnknown",
                    "The event type is not an EQUIPMENT_MAINTENANCE_TYPE entry");
        }
        LocalDate performed = parseDate(request.getPerformedDate(), "analyzer.maintenance.error.dateRequired");
        if (performed.isAfter(LocalDate.now())) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.dateFuture",
                    "The date performed cannot be in the future");
        }
        String outcome = trimToNull(request.getOutcome());
        if (outcome == null) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.outcomeRequired", "The outcome is required");
        }
        MaintenanceOutcome parsedOutcome;
        try {
            parsedOutcome = MaintenanceOutcome.valueOf(outcome.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.outcomeRequired",
                    "The outcome is not one of Completed, In progress, Failed, Needs follow-up");
        }
        if (negative(request.getDowntimeHours()) || negative(request.getCost())) {
            throw new AnalyzerRequestException("validation.analyzer.maintenance.negativeAmount",
                    "Downtime and cost cannot be negative");
        }
        BigDecimal downtime = cents(request.getDowntimeHours());
        BigDecimal cost = cents(request.getCost());
        if ((downtime != null && downtime.compareTo(MAX_DOWNTIME_HOURS) > 0)
                || (cost != null && cost.compareTo(MAX_COST) > 0)) {
            throw new AnalyzerRequestException("validation.analyzer.maintenance.amountTooLarge",
                    "Downtime is at most 999999.99 hours and cost at most 9999999999.99");
        }
        String performerId = trimToNull(request.getPerformedByUserId());
        if (performerId != null && !isActiveUser(performerId)) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.userUnknown",
                    "The person who performed the event is not an active user");
        }
        String correctsId = trimToNull(request.getCorrectsEventId());
        if (correctsId != null) {
            AnalyzerMaintenanceEvent corrected = eventDAO.get(correctsId).orElse(null);
            boolean self = persisted != null && correctsId.equals(persisted.getId());
            if (corrected == null || self || !analyzerId.equals(corrected.getAnalyzerId())) {
                throw new AnalyzerRequestException("analyzer.maintenance.error.correctsUnknown",
                        "A correction names an earlier event of the same instrument");
            }
        }
        event.setAnalyzerId(analyzerId);
        event.setEventTypeId(typeId);
        event.setPerformedDate(performed);
        event.setPerformedByUserId(performerId);
        event.setVendor(trimToNull(request.getVendor()));
        event.setOutcome(parsedOutcome);
        event.setDowntimeHours(downtime);
        event.setCost(cost);
        event.setPartsReplaced(trimToNull(request.getPartsReplaced()));
        event.setNotes(trimToNull(request.getNotes()));
        event.setNextDueDate(request.getNextDueDate() == null || request.getNextDueDate().isBlank() ? null
                : parseDate(request.getNextDueDate(), "analyzer.maintenance.error.dateInvalid"));
        event.setCertificateNumber(trimToNull(request.getCertificateNumber()));
        event.setCertificateIssuer(trimToNull(request.getCertificateIssuer()));
        event.setCorrectsEventId(correctsId);
    }

    private static MaintenanceEventRequest require(MaintenanceEventRequest request) {
        if (request == null) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.instrumentRequired",
                    "The instrument is required");
        }
        return request;
    }

    private static LocalDate parseDate(String value, String missingKey) {
        if (value == null || value.isBlank()) {
            throw new AnalyzerRequestException(missingKey, "The date is required");
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException e) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.dateInvalid",
                    "Dates are written yyyy-MM-dd");
        }
    }

    private AnalyzerMaintenanceEvent find(String eventId) {
        String id = trimToNull(eventId);
        if (id == null) {
            throw new AnalyzerRequestException("analyzer.maintenance.error.eventUnknown", "The event does not exist");
        }
        return eventDAO.get(id)
                .orElseThrow(() -> new AnalyzerRequestException("analyzer.maintenance.error.eventUnknown",
                        "The event does not exist"));
    }

    private static AnalyzerMaintenanceEvent copyOf(AnalyzerMaintenanceEvent persisted) {
        AnalyzerMaintenanceEvent copy = new AnalyzerMaintenanceEvent();
        BeanUtils.copyProperties(persisted, copy);
        return copy;
    }

    private MaintenanceEventView view(AnalyzerMaintenanceEvent event) {
        LocalDate today = LocalDate.now();
        MaintenanceDue.State state = null;
        if (!event.isArchived()) {
            List<AnalyzerMaintenanceEvent> current = MaintenanceDue
                    .current(eventDAO.findEvents(Set.of(event.getAnalyzerId()), true));
            if (current.stream().anyMatch(candidate -> candidate.getId().equals(event.getId()))) {
                state = MaintenanceDue.state(event.getNextDueDate(), today);
            }
        }
        return view(event, instrumentRegisterService.detailsByAnalyzerId(), typesById(), new HashMap<>(), state);
    }

    private MaintenanceEventView view(AnalyzerMaintenanceEvent event, Map<String, InstrumentDetails> instruments,
            Map<String, InstrumentKindOption> types, Map<String, String> names, MaintenanceDue.State dueState) {
        InstrumentDetails instrument = instruments.get(event.getAnalyzerId());
        InstrumentKindOption type = types.get(event.getEventTypeId());
        return new MaintenanceEventView(event.getId(), event.getAnalyzerId(),
                instrument == null ? null : instrument.name(), instrument == null ? null : instrument.kindLabel(),
                event.getEventTypeId(), type == null ? null : type.code(), type == null ? null : type.label(),
                toText(event.getPerformedDate()), event.getPerformedByUserId(),
                nameOf(event.getPerformedByUserId(), names), event.getVendor(), event.getOutcome().name(),
                event.getDowntimeHours(), event.getCost(), event.getPartsReplaced(), event.getNotes(),
                toText(event.getNextDueDate()), dueState == null ? null : dueState.name(), event.getCertificateNumber(),
                event.getCertificateIssuer(), event.getCertificateFileName(), event.getCorrectsEventId(),
                event.getLoggedByUserId(), nameOf(event.getLoggedByUserId(), names), toText(event.getLoggedAt()),
                event.getVerifiedByUserId(), nameOf(event.getVerifiedByUserId(), names), toText(event.getVerifiedAt()),
                event.isArchived(), nameOf(event.getArchivedByUserId(), names), toText(event.getArchivedAt()),
                versionOf(event));
    }

    private static BigDecimal cents(BigDecimal amount) {
        return amount == null ? null : amount.setScale(2, RoundingMode.HALF_UP);
    }

    private static String versionOf(AnalyzerMaintenanceEvent event) {
        return event.getLastupdated() == null ? null : String.valueOf(event.getLastupdated().getTime());
    }

    /**
     * Whether the user changed what the event says (any field but its archive and
     * verification marks), as the audit trail records each update.
     */
    private boolean editedBy(String eventId, String userId) {
        for (String changes : eventDAO.changesBy(eventId, userId)) {
            Matcher field = AUDITED_FIELD.matcher(changes == null ? "" : changes);
            while (field.find()) {
                if (!STATUS_FIELDS.contains(field.group(1))) {
                    return true;
                }
            }
        }
        return false;
    }

    private Map<String, InstrumentKindOption> typesById() {
        return eventTypes().stream()
                .collect(Collectors.toMap(InstrumentKindOption::id, Function.identity(), (left, right) -> left));
    }

    private String nameOf(String userId, Map<String, String> names) {
        if (userId == null) {
            return null;
        }
        return names.computeIfAbsent(userId, id -> {
            SystemUser user = systemUserService.getMatch("id", id).orElse(null);
            if (user == null) {
                return null;
            }
            String display = (nullToEmpty(user.getFirstName()) + " " + nullToEmpty(user.getLastName())).trim();
            return display.isEmpty() ? user.getLoginName() : display;
        });
    }

    private boolean isActiveUser(String userId) {
        SystemUser user = systemUserService.getMatch("id", userId).orElse(null);
        return user != null && IActionConstants.YES.equals(user.getIsActive());
    }

    private static boolean sameUser(String left, String right) {
        return left != null && right != null && left.trim().equals(right.trim());
    }

    private static boolean negative(BigDecimal value) {
        return value != null && value.signum() < 0;
    }

    private static boolean startsWithPdfSignature(byte[] content) {
        if (content.length < PDF_SIGNATURE.length) {
            return false;
        }
        for (int i = 0; i < PDF_SIGNATURE.length; i++) {
            if (content[i] != PDF_SIGNATURE[i]) {
                return false;
            }
        }
        return true;
    }

    private static String safeFileName(String fileName) {
        String name = fileName == null ? "" : fileName.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[\\r\\n\"]", "").trim();
        if (name.isEmpty()) {
            name = "certificate.pdf";
        }
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }

    private static boolean isRetired(String status) {
        return Analyzer.AnalyzerStatus.RETIRED.name().equals(status);
    }

    private static String toText(Object value) {
        return value == null ? null : value.toString();
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
