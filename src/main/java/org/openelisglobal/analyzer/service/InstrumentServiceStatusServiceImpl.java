package org.openelisglobal.analyzer.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.openelisglobal.alert.service.AlertService;
import org.openelisglobal.alert.valueholder.Alert;
import org.openelisglobal.alert.valueholder.AlertSeverity;
import org.openelisglobal.alert.valueholder.AlertType;
import org.openelisglobal.analyzer.dao.AnalyzerMaintenanceEventDAO;
import org.openelisglobal.analyzer.dao.AnalyzerRequiredCheckDAO;
import org.openelisglobal.analyzer.dao.AnalyzerServiceRemovalDAO;
import org.openelisglobal.analyzer.dao.AnalyzerServiceStatusChangeDAO;
import org.openelisglobal.analyzer.form.RequiredCheckRequest;
import org.openelisglobal.analyzer.service.RequiredCheckRules.Due;
import org.openelisglobal.analyzer.service.RequiredCheckRules.Evaluation;
import org.openelisglobal.analyzer.service.RequiredCheckRules.Reason;
import org.openelisglobal.analyzer.valueholder.Analyzer;
import org.openelisglobal.analyzer.valueholder.AnalyzerMaintenanceEvent;
import org.openelisglobal.analyzer.valueholder.AnalyzerRequiredCheck;
import org.openelisglobal.analyzer.valueholder.AnalyzerServiceRemoval;
import org.openelisglobal.analyzer.valueholder.AnalyzerServiceStatusChange;
import org.openelisglobal.analyzer.valueholder.MaintenanceOutcome;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.note.service.NoteObject;
import org.openelisglobal.note.service.NoteService;
import org.openelisglobal.note.service.NoteServiceImpl.BoundTo;
import org.openelisglobal.note.service.NoteServiceImpl.NoteType;
import org.openelisglobal.note.valueholder.Note;
import org.openelisglobal.referencetables.service.ReferenceTablesService;
import org.openelisglobal.referencetables.valueholder.ReferenceTables;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InstrumentServiceStatusServiceImpl extends AuditableBaseObjectServiceImpl<AnalyzerRequiredCheck, String>
        implements InstrumentServiceStatusService {

    private static final String ANALYZER_TABLE = "analyzer";

    private final AnalyzerRequiredCheckDAO checkDAO;
    private final AnalyzerServiceRemovalDAO removalDAO;
    private final AnalyzerServiceStatusChangeDAO changeDAO;
    private final AnalyzerMaintenanceEventDAO eventDAO;
    private final InstrumentRegisterService instrumentRegisterService;
    private final MaintenanceEventTypes eventTypes;
    private final NoteService noteService;
    private final ReferenceTablesService referenceTablesService;
    private final SystemUserService systemUserService;
    private final AlertService alertService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public InstrumentServiceStatusServiceImpl(AnalyzerRequiredCheckDAO checkDAO, AnalyzerServiceRemovalDAO removalDAO,
            AnalyzerServiceStatusChangeDAO changeDAO, AnalyzerMaintenanceEventDAO eventDAO,
            InstrumentRegisterService instrumentRegisterService, MaintenanceEventTypes eventTypes,
            NoteService noteService, ReferenceTablesService referenceTablesService, SystemUserService systemUserService,
            AlertService alertService) {
        super(AnalyzerRequiredCheck.class);
        this.auditTrailLog = true;
        this.checkDAO = checkDAO;
        this.removalDAO = removalDAO;
        this.changeDAO = changeDAO;
        this.eventDAO = eventDAO;
        this.instrumentRegisterService = instrumentRegisterService;
        this.eventTypes = eventTypes;
        this.noteService = noteService;
        this.referenceTablesService = referenceTablesService;
        this.systemUserService = systemUserService;
        this.alertService = alertService;
    }

    @Override
    protected AnalyzerRequiredCheckDAO getBaseObjectDAO() {
        return checkDAO;
    }

    /** One instrument worked out for one day. */
    private record Computed(InstrumentDetails instrument, List<AnalyzerMaintenanceEvent> events,
            List<Evaluation> evaluations, List<Reason> reasons, InstrumentServiceStatus status,
            AnalyzerServiceRemoval removal) {
    }

    @Override
    @Transactional(readOnly = true)
    public ServiceStatusView status(String analyzerId, LocalDate today) {
        InstrumentDetails instrument = instrument(analyzerId);
        Computed computed = compute(Set.of(instrument.analyzerId()), today).get(instrument.analyzerId());
        return view(computed, today, eventTypes.byId(), new HashMap<>());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, InstrumentStatusSummary> summaries(LocalDate today) {
        Map<String, Computed> computed = compute(Set.of(), today);
        Map<String, InstrumentKindOption> types = eventTypes.byId();
        Map<String, String> names = new HashMap<>();
        Map<String, InstrumentStatusSummary> summaries = new LinkedHashMap<>();
        for (Computed instrument : computed.values()) {
            summaries.put(instrument.instrument().analyzerId(), summary(instrument, today, types, names));
        }
        return summaries;
    }

    @Override
    @Transactional
    public ServiceStatusView addCheck(String analyzerId, RequiredCheckRequest request, String userId) {
        serialize();
        InstrumentDetails instrument = inUse(analyzerId);
        AnalyzerRequiredCheck check = new AnalyzerRequiredCheck();
        check.setAnalyzerId(instrument.analyzerId());
        describe(check, request, null);
        check.setActive(true);
        check.setAddedByUserId(userId);
        check.setAddedAt(OffsetDateTime.now());
        check.setSysUserId(userId);
        insert(check);
        LocalDate today = LocalDate.now();
        refresh(Set.of(instrument.analyzerId()), today, userId, "Required check added: " + typeLabel(check));
        return status(instrument.analyzerId(), today);
    }

    @Override
    @Transactional
    public ServiceStatusView updateCheck(String analyzerId, String checkId, RequiredCheckRequest request,
            String userId) {
        serialize();
        InstrumentDetails instrument = inUse(analyzerId);
        AnalyzerRequiredCheck persisted = activeCheck(instrument.analyzerId(), checkId);
        AnalyzerRequiredCheck update = new AnalyzerRequiredCheck();
        BeanUtils.copyProperties(persisted, update);
        describe(update, request, persisted);
        update.setSysUserId(userId);
        update(update);
        LocalDate today = LocalDate.now();
        refresh(Set.of(instrument.analyzerId()), today, userId, "Required check changed: " + typeLabel(update));
        return status(instrument.analyzerId(), today);
    }

    @Override
    @Transactional
    public ServiceStatusView deactivateCheck(String analyzerId, String checkId, String userId) {
        serialize();
        InstrumentDetails instrument = instrument(analyzerId);
        AnalyzerRequiredCheck persisted = activeCheck(instrument.analyzerId(), checkId);
        AnalyzerRequiredCheck update = new AnalyzerRequiredCheck();
        BeanUtils.copyProperties(persisted, update);
        update.setActive(false);
        update.setDeactivatedByUserId(userId);
        update.setDeactivatedAt(OffsetDateTime.now());
        update.setSysUserId(userId);
        update(update);
        LocalDate today = LocalDate.now();
        refresh(Set.of(instrument.analyzerId()), today, userId, "Required check deactivated: " + typeLabel(update));
        return status(instrument.analyzerId(), today);
    }

    @Override
    @Transactional
    public ServiceStatusView takeOutOfService(String analyzerId, String note, String userId) {
        serialize();
        InstrumentDetails instrument = inUse(analyzerId);
        String text = trimToNull(note);
        if (text == null) {
            throw new AnalyzerRequestException("analyzer.service.error.noteRequired",
                    "Say why the instrument is out of service");
        }
        if (openRemoval(instrument.analyzerId()) != null) {
            throw new AnalyzerRequestException("analyzer.service.error.alreadyOut",
                    "The instrument is already taken out of service");
        }
        AnalyzerServiceRemoval removal = new AnalyzerServiceRemoval();
        removal.setAnalyzerId(instrument.analyzerId());
        removal.setTakenOutByUserId(userId);
        removal.setTakenOutAt(OffsetDateTime.now());
        removal.setNoteId(saveNote(instrument.analyzerId(), TAKE_OUT_NOTE_SUBJECT, text, userId));
        removal.setSysUserId(userId);
        removalDAO.insert(removal);
        auditTrailService.saveNewHistory(removal, userId, removalDAO.getTableName());
        LocalDate today = LocalDate.now();
        refresh(Set.of(instrument.analyzerId()), today, userId, "Taken out of service by " + userName(userId));
        return status(instrument.analyzerId(), today);
    }

    @Override
    @Transactional
    public ServiceStatusView returnToService(String analyzerId, String note, String userId) {
        serialize();
        InstrumentDetails instrument = instrument(analyzerId);
        AnalyzerServiceRemoval persisted = openRemoval(instrument.analyzerId());
        if (persisted == null) {
            throw new AnalyzerRequestException("analyzer.service.error.notOut",
                    "The instrument was not taken out of service by hand");
        }
        AnalyzerServiceRemoval update = new AnalyzerServiceRemoval();
        BeanUtils.copyProperties(persisted, update);
        update.setReturnedByUserId(userId);
        update.setReturnedAt(OffsetDateTime.now());
        String text = trimToNull(note);
        if (text != null) {
            update.setReturnNoteId(saveNote(instrument.analyzerId(), RETURN_NOTE_SUBJECT, text, userId));
        }
        update.setSysUserId(userId);
        removalDAO.evict(persisted);
        auditTrailService.saveHistory(update, persisted, userId, IActionConstants.AUDIT_TRAIL_UPDATE,
                removalDAO.getTableName());
        removalDAO.update(update);
        LocalDate today = LocalDate.now();
        refresh(Set.of(instrument.analyzerId()), today, userId, "Returned to service by " + userName(userId));
        return status(instrument.analyzerId(), today);
    }

    /**
     * Makes this change wait for any other status or maintenance change in
     * progress, under slice 2's lock (pg_advisory_xact_lock(1015, 1), held until
     * the transaction ends), before its checks read anything. Two people taking an
     * instrument out at once both passed the "already out" check, and the unique
     * index then failed the second with a 500; now the second sees the first's row
     * and is told the instrument is already out. Adding the same check, returning
     * to service and changing or deactivating a check race the same way.
     */
    private void serialize() {
        eventDAO.lockAlerts();
    }

    @Override
    @Transactional
    public void refresh(Collection<String> analyzerIds, LocalDate today, String userId, String cause) {
        eventDAO.lockAlerts();
        Set<String> scope = scope(analyzerIds);
        Map<String, Computed> computed = compute(scope, today);
        Map<String, AnalyzerServiceStatusChange> latest = changeDAO.findLatestPerAnalyzer().stream().collect(
                Collectors.toMap(AnalyzerServiceStatusChange::getAnalyzerId, change -> change, (left, right) -> left));
        Map<String, Alert> outstanding = new HashMap<>();
        Integer actor = Integer.valueOf(userId);
        for (Alert alert : alertService.getOutstandingAlerts(OUT_OF_SERVICE_ALERT_ENTITY_TYPE,
                AlertType.INSTRUMENT_OUT_OF_SERVICE)) {
            String ref = alert.getAlertEntityRef();
            if (ref == null || (!computed.containsKey(ref) && scope.isEmpty())) {
                alertService.resolveAlert(alert.getId(), actor, "Resolved automatically: the instrument is gone");
            } else if (computed.containsKey(ref)) {
                outstanding.put(ref, alert);
            }
        }
        Map<String, InstrumentKindOption> types = eventTypes.byId();
        Map<String, String> names = new HashMap<>();
        for (Computed instrument : computed.values()) {
            String analyzerId = instrument.instrument().analyzerId();
            Alert alert = outstanding.get(analyzerId);
            if (instrument.status() == null) {
                if (alert != null) {
                    alertService.resolveAlert(alert.getId(), actor,
                            "Resolved automatically: the instrument is retired");
                }
                continue;
            }
            List<ServiceReasonView> reasons = instrument.reasons().stream()
                    .map(reason -> reasonView(reason, types, names)).toList();
            String reasonText = reasons.stream().map(ServiceReasonView::text).collect(Collectors.joining("; "));
            AnalyzerServiceStatusChange last = latest.get(analyzerId);
            String before = last == null ? InstrumentServiceStatus.IN_SERVICE.name() : last.getStatus();
            if (!instrument.status().name().equals(before)) {
                recordChange(analyzerId, before, instrument.status().name(), reasonText, cause, userId);
            }
            if (instrument.status() == InstrumentServiceStatus.IN_SERVICE) {
                if (alert != null) {
                    alertService.resolveAlert(alert.getId(), actor, "Resolved automatically: back in service");
                }
                continue;
            }
            String message = instrument.instrument().name() + " is out of service: " + reasonText;
            Map<String, Object> context = new LinkedHashMap<>();
            context.put("analyzerId", analyzerId);
            context.put("analyzerName", instrument.instrument().name());
            context.put("reasons", reasons.stream().map(ServiceReasonView::code).toList());
            if (alert == null) {
                alertService.createAlert(AlertType.INSTRUMENT_OUT_OF_SERVICE, OUT_OF_SERVICE_ALERT_ENTITY_TYPE,
                        analyzerId, AlertSeverity.CRITICAL, message, json(context));
            } else if (!message.equals(alert.getMessage()) || !sameContext(alert.getContextData(), context)) {
                alert.setMessage(message);
                alert.setContextData(json(context));
                alertService.update(alert);
            }
        }
        refreshDueAlerts(today, userId);
    }

    @Override
    @Transactional
    public void refreshDueAlerts(LocalDate today, String userId) {
        eventDAO.lockAlerts();
        Map<String, InstrumentDetails> instruments = instrumentRegisterService.detailsByAnalyzerId();
        Map<String, InstrumentKindOption> types = eventTypes.byId();
        Map<String, Due> due = new LinkedHashMap<>();
        Map<String, String> endings = new HashMap<>();
        for (Due entry : RequiredCheckRules.dues(eventDAO.findEvents(Set.of(), true),
                checkDAO.findChecks(Set.of(), false), today)) {
            InstrumentDetails instrument = instruments.get(entry.analyzerId());
            String ref = AnalyzerMaintenanceService.alertRef(entry.analyzerId(), entry.eventTypeId());
            if (instrument == null || isRetired(instrument)) {
                endings.put(ref, instrument == null ? AnalyzerMaintenanceService.DUE_ENDED_GONE
                        : AnalyzerMaintenanceService.DUE_ENDED_RETIRED);
                continue;
            }
            if (!entry.neverDone() && entry.dueDate().isAfter(today.plusDays(MaintenanceDue.DUE_SOON_DAYS))) {
                endings.put(ref, AnalyzerMaintenanceService.DUE_ENDED_LATER);
                continue;
            }
            due.put(ref, entry);
        }
        Map<String, Alert> outstanding = new HashMap<>();
        Integer actor = Integer.valueOf(userId);
        for (Alert alert : alertService.getOutstandingAlerts(AnalyzerMaintenanceService.ALERT_ENTITY_TYPE,
                AlertType.EQUIPMENT_MAINTENANCE_DUE)) {
            if (alert.getAlertEntityRef() != null && due.containsKey(alert.getAlertEntityRef())) {
                outstanding.put(alert.getAlertEntityRef(), alert);
            } else {
                alertService.resolveAlert(alert.getId(), actor, endings.getOrDefault(alert.getAlertEntityRef(),
                        AnalyzerMaintenanceService.DUE_ENDED_UNSCHEDULED));
            }
        }
        for (Map.Entry<String, Due> entry : due.entrySet()) {
            Due item = entry.getValue();
            AlertSeverity severity = item.neverDone() || !item.dueDate().isAfter(today) ? AlertSeverity.CRITICAL
                    : AlertSeverity.WARNING;
            InstrumentDetails instrument = instruments.get(item.analyzerId());
            InstrumentKindOption type = types.get(item.eventTypeId());
            String typeLabel = type == null ? "Maintenance" : type.label();
            String message;
            if (item.neverDone()) {
                message = typeLabel + " of " + instrument.name() + " has never been done";
            } else if (severity == AlertSeverity.CRITICAL) {
                message = typeLabel + " of " + instrument.name() + " was due on " + item.dueDate();
            } else {
                message = typeLabel + " of " + instrument.name() + " is due on " + item.dueDate();
            }
            Map<String, Object> context = new LinkedHashMap<>();
            context.put("eventId", item.event() == null ? null : item.event().getId());
            context.put("checkId", item.check() == null ? null : item.check().getId());
            context.put("analyzerId", item.analyzerId());
            context.put("analyzerName", instrument.name());
            context.put("eventTypeId", item.eventTypeId());
            context.put("eventType", typeLabel);
            context.put("dueDate", item.neverDone() ? null : item.dueDate().toString());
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
            alertService.createAlert(AlertType.EQUIPMENT_MAINTENANCE_DUE, AnalyzerMaintenanceService.ALERT_ENTITY_TYPE,
                    entry.getKey(), severity, message, json(context));
        }
    }

    private Map<String, Computed> compute(Set<String> scope, LocalDate today) {
        Map<String, InstrumentDetails> instruments = instrumentRegisterService.detailsByAnalyzerId();
        Map<String, List<AnalyzerMaintenanceEvent>> events = new HashMap<>();
        for (AnalyzerMaintenanceEvent event : eventDAO.findEvents(scope, true)) {
            events.computeIfAbsent(event.getAnalyzerId(), id -> new ArrayList<>()).add(event);
        }
        Map<String, List<AnalyzerRequiredCheck>> checks = new HashMap<>();
        for (AnalyzerRequiredCheck check : checkDAO.findChecks(scope, false)) {
            checks.computeIfAbsent(check.getAnalyzerId(), id -> new ArrayList<>()).add(check);
        }
        Map<String, AnalyzerServiceRemoval> removals = new HashMap<>();
        for (AnalyzerServiceRemoval removal : removalDAO.findOpen()) {
            removals.putIfAbsent(removal.getAnalyzerId(), removal);
        }
        Map<String, Computed> computed = new LinkedHashMap<>();
        for (InstrumentDetails instrument : instruments.values()) {
            if (!scope.isEmpty() && !scope.contains(instrument.analyzerId())) {
                continue;
            }
            List<AnalyzerMaintenanceEvent> own = events.getOrDefault(instrument.analyzerId(), List.of());
            if (isRetired(instrument)) {
                computed.put(instrument.analyzerId(), new Computed(instrument, own, List.of(), List.of(), null, null));
                continue;
            }
            List<Evaluation> evaluations = checks.getOrDefault(instrument.analyzerId(), List.of()).stream()
                    .map(check -> RequiredCheckRules.evaluate(check, own, today)).toList();
            AnalyzerServiceRemoval removal = removals.get(instrument.analyzerId());
            List<Reason> reasons = RequiredCheckRules.reasons(evaluations, removal);
            computed.put(instrument.analyzerId(),
                    new Computed(instrument, own, evaluations, reasons, RequiredCheckRules.status(reasons), removal));
        }
        return computed;
    }

    private ServiceStatusView view(Computed computed, LocalDate today, Map<String, InstrumentKindOption> types,
            Map<String, String> names) {
        List<ServiceReasonView> reasons = computed.reasons().stream().map(reason -> reasonView(reason, types, names))
                .toList();
        List<RequiredCheckView> checks = computed.evaluations().stream().map(evaluation -> checkView(evaluation, types))
                .toList();
        AnalyzerServiceRemoval removal = computed.removal();
        ManualRemovalView manual = removal == null ? null
                : new ManualRemovalView(removal.getId(), removal.getTakenOutByUserId(),
                        nameOf(removal.getTakenOutByUserId(), names), toText(removal.getTakenOutAt()),
                        noteText(removal.getNoteId()));
        return new ServiceStatusView(computed.instrument().analyzerId(), computed.instrument().name(),
                isRetired(computed.instrument()), computed.status() == null ? null : computed.status().name(), reasons,
                checks, manual);
    }

    private InstrumentStatusSummary summary(Computed computed, LocalDate today, Map<String, InstrumentKindOption> types,
            Map<String, String> names) {
        String analyzerId = computed.instrument().analyzerId();
        if (computed.status() == null) {
            return new InstrumentStatusSummary(analyzerId, null, 0, null, null, null, null, null, null);
        }
        List<AnalyzerRequiredCheck> checks = computed.evaluations().stream().map(Evaluation::check).toList();
        Due next = null;
        for (Due entry : RequiredCheckRules.dues(computed.events(), checks, today)) {
            if (next == null || earlier(entry, next)) {
                next = entry;
            }
        }
        String nextDueState = null;
        if (next != null) {
            MaintenanceDue.State state = next.neverDone() ? null : MaintenanceDue.state(next.dueDate(), today);
            nextDueState = next.neverDone() ? RequiredCheckRules.CheckState.NEVER_DONE.name()
                    : state == null ? null : state.name();
        }
        Set<String> corrected = MaintenanceDue.corrected(computed.events());
        AnalyzerMaintenanceEvent last = computed.events().stream().filter(event -> !event.isArchived()
                && !corrected.contains(event.getId()) && event.getOutcome() == MaintenanceOutcome.COMPLETED).findFirst()
                .orElse(null);
        ServiceReasonView first = computed.reasons().isEmpty() ? null
                : reasonView(computed.reasons().get(0), types, names);
        return new InstrumentStatusSummary(analyzerId, computed.status().name(), computed.reasons().size(), first,
                next == null ? null : toText(next.dueDate()), nextDueState,
                next == null ? null : label(types, next.eventTypeId()),
                last == null ? null : toText(last.getPerformedDate()),
                last == null ? null : label(types, last.getEventTypeId()));
    }

    private static boolean earlier(Due candidate, Due current) {
        if (candidate.neverDone() != current.neverDone()) {
            return candidate.neverDone();
        }
        return !candidate.neverDone() && candidate.dueDate().isBefore(current.dueDate());
    }

    private RequiredCheckView checkView(Evaluation evaluation, Map<String, InstrumentKindOption> types) {
        AnalyzerRequiredCheck check = evaluation.check();
        InstrumentKindOption type = types.get(check.getEventTypeId());
        return new RequiredCheckView(check.getId(), check.getAnalyzerId(), check.getEventTypeId(),
                type == null ? null : type.code(), type == null ? null : type.label(), check.getDueBy().name(),
                check.getIntervalValue(), check.getIntervalUnit() == null ? null : check.getIntervalUnit().name(),
                check.isOutOfServiceWhenOverdue(), check.isVerificationRequired(), toText(check.getFirstDueDate()),
                check.isActive(), evaluation.state().name(), toText(evaluation.dueDate()),
                evaluation.counting() == null ? null : evaluation.counting().getId(),
                evaluation.underWork() == null ? null : evaluation.underWork().getId(),
                evaluation.awaiting() == null ? null : evaluation.awaiting().getId());
    }

    private ServiceReasonView reasonView(Reason reason, Map<String, InstrumentKindOption> types,
            Map<String, String> names) {
        String typeLabel = reason.check() == null ? null : label(types, reason.check().getEventTypeId());
        String date = toText(reason.date());
        String checkId = reason.check() == null ? null : reason.check().getId();
        String eventId = reason.event() == null ? null : reason.event().getId();
        String certificate = reason.event() == null ? null : reason.event().getCertificateNumber();
        String userName = null;
        String note = null;
        String text;
        switch (reason.code()) {
        case CERT_EXPIRED:
            text = typeLabel + " certificate " + certificate + " expired " + date;
            break;
        case CHECK_OVERDUE:
            text = typeLabel + " overdue since " + date;
            break;
        case NEVER_DONE:
            text = typeLabel + " has never been done (required since " + date + ")";
            break;
        case CHECK_IN_PROGRESS:
            text = typeLabel + " in progress since " + date;
            break;
        case CHECK_FAILED:
            text = typeLabel + " failed on " + date;
            break;
        default:
            userName = nameOf(reason.removal().getTakenOutByUserId(), names);
            note = noteText(reason.removal().getNoteId());
            text = "Taken out of service by " + userName + " on " + date + (note == null ? "" : ": " + note);
            break;
        }
        return new ServiceReasonView(reason.code().key(), text, date, checkId, eventId, typeLabel, certificate,
                userName, note);
    }

    private void describe(AnalyzerRequiredCheck check, RequiredCheckRequest request, AnalyzerRequiredCheck persisted) {
        if (request == null) {
            throw new AnalyzerRequestException("analyzer.check.error.typeRequired", "The event type is required");
        }
        String typeId = trimToNull(request.getEventTypeId());
        if (typeId == null) {
            throw new AnalyzerRequestException("analyzer.check.error.typeRequired", "The event type is required");
        }
        if (!eventTypes.byId().containsKey(typeId)) {
            throw new AnalyzerRequestException("analyzer.check.error.typeUnknown",
                    "The event type is not an EQUIPMENT_MAINTENANCE_TYPE entry");
        }
        boolean duplicate = checkDAO.findChecks(Set.of(check.getAnalyzerId()), false).stream()
                .anyMatch(other -> typeId.equals(other.getEventTypeId())
                        && (persisted == null || !other.getId().equals(persisted.getId())));
        if (duplicate) {
            throw new AnalyzerRequestException("analyzer.check.error.duplicate",
                    "The instrument already has an active check of this event type");
        }
        String dueBy = trimToNull(request.getDueBy());
        AnalyzerRequiredCheck.DueBy parsedDueBy;
        try {
            parsedDueBy = dueBy == null ? null : AnalyzerRequiredCheck.DueBy.valueOf(dueBy.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            parsedDueBy = null;
        }
        if (parsedDueBy == null) {
            throw new AnalyzerRequestException("analyzer.check.error.dueByRequired",
                    "Say whether the check is due by certificate validity or by an interval");
        }
        Integer intervalValue = null;
        AnalyzerRequiredCheck.IntervalUnit intervalUnit = null;
        if (parsedDueBy == AnalyzerRequiredCheck.DueBy.INTERVAL) {
            String unit = trimToNull(request.getIntervalUnit());
            try {
                intervalUnit = unit == null ? null
                        : AnalyzerRequiredCheck.IntervalUnit.valueOf(unit.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                intervalUnit = null;
            }
            intervalValue = request.getIntervalValue();
            if (intervalValue == null || intervalValue < 1 || intervalValue > 3650 || intervalUnit == null) {
                throw new AnalyzerRequestException("analyzer.check.error.intervalRequired",
                        "An interval check needs a whole number of days or months, at least 1");
            }
        }
        LocalDate firstDue = null;
        String firstDueText = trimToNull(request.getFirstDueDate());
        if (firstDueText != null) {
            try {
                firstDue = LocalDate.parse(firstDueText);
            } catch (DateTimeParseException e) {
                throw new AnalyzerRequestException("analyzer.check.error.dateInvalid", "Dates are written yyyy-MM-dd");
            }
        }
        check.setEventTypeId(typeId);
        check.setDueBy(parsedDueBy);
        check.setIntervalValue(intervalValue);
        check.setIntervalUnit(intervalUnit);
        check.setOutOfServiceWhenOverdue(Boolean.TRUE.equals(request.getOutOfServiceWhenOverdue()));
        check.setVerificationRequired(Boolean.TRUE.equals(request.getVerificationRequired()));
        check.setFirstDueDate(firstDue);
    }

    private void recordChange(String analyzerId, String before, String after, String reasons, String cause,
            String userId) {
        AnalyzerServiceStatusChange change = new AnalyzerServiceStatusChange();
        change.setAnalyzerId(analyzerId);
        change.setPreviousStatus(before);
        change.setStatus(after);
        change.setReasons(truncate(reasons, 4000));
        change.setCause(truncate(cause == null || cause.isBlank() ? "Recalculation" : cause, 500));
        change.setChangedByUserId(userId);
        change.setChangedAt(OffsetDateTime.now());
        change.setSysUserId(userId);
        changeDAO.insert(change);
        auditTrailService.saveNewHistory(change, userId, changeDAO.getTableName());
    }

    private String saveNote(String analyzerId, String subject, String text, String userId) {
        ReferenceTables table = referenceTablesService.getReferenceTableByName(ANALYZER_TABLE);
        if (table == null || table.getId() == null) {
            throw new AnalyzerRequestException("analyzer.service.error.noteTable",
                    "The note table has no reference entry for instruments");
        }
        String tableId = table.getId();
        Note note = noteService.createSavableNote(new NoteObject() {
            @Override
            public String getTableId() {
                return tableId;
            }

            @Override
            public String getObjectId() {
                return analyzerId;
            }

            @Override
            public BoundTo getBoundTo() {
                return null;
            }
        }, NoteType.INTERNAL, truncate(text, 1000), subject, userId);
        return noteService.insert(note);
    }

    private String noteText(String noteId) {
        if (noteId == null) {
            return null;
        }
        try {
            Note note = noteService.get(noteId);
            return note == null ? null : note.getText();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private InstrumentDetails instrument(String analyzerId) {
        String id = trimToNull(analyzerId);
        InstrumentDetails instrument = id == null ? null : instrumentRegisterService.detailsByAnalyzerId().get(id);
        if (instrument == null) {
            throw new AnalyzerRequestException("analyzer.service.error.instrumentUnknown",
                    "The instrument is not in the register");
        }
        return instrument;
    }

    private InstrumentDetails inUse(String analyzerId) {
        InstrumentDetails instrument = instrument(analyzerId);
        if (isRetired(instrument)) {
            throw new AnalyzerRequestException("analyzer.service.error.retired",
                    "A retired instrument has no service status");
        }
        return instrument;
    }

    private AnalyzerRequiredCheck activeCheck(String analyzerId, String checkId) {
        String id = trimToNull(checkId);
        AnalyzerRequiredCheck check = id == null ? null : checkDAO.get(id).orElse(null);
        if (check == null || !analyzerId.equals(check.getAnalyzerId())) {
            throw new AnalyzerRequestException("analyzer.check.error.unknown", "The check does not exist");
        }
        if (!check.isActive()) {
            throw new AnalyzerRequestException("analyzer.check.error.inactive", "The check is deactivated");
        }
        return check;
    }

    private AnalyzerServiceRemoval openRemoval(String analyzerId) {
        return removalDAO.findOpen().stream().filter(removal -> analyzerId.equals(removal.getAnalyzerId())).findFirst()
                .orElse(null);
    }

    private String typeLabel(AnalyzerRequiredCheck check) {
        return label(eventTypes.byId(), check.getEventTypeId());
    }

    private static String label(Map<String, InstrumentKindOption> types, String typeId) {
        InstrumentKindOption type = types.get(typeId);
        return type == null ? "Maintenance" : type.label();
    }

    private String userName(String userId) {
        return nameOf(userId, new HashMap<>());
    }

    private String nameOf(String userId, Map<String, String> names) {
        if (userId == null) {
            return null;
        }
        return names.computeIfAbsent(userId, id -> {
            SystemUser user = systemUserService.getMatch("id", id).orElse(null);
            if (user == null) {
                return id;
            }
            String display = (nullToEmpty(user.getFirstName()) + " " + nullToEmpty(user.getLastName())).trim();
            return display.isEmpty() ? user.getLoginName() : display;
        });
    }

    private String json(Map<String, Object> context) {
        try {
            return objectMapper.writeValueAsString(context);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }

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

    private static Set<String> scope(Collection<String> analyzerIds) {
        return analyzerIds == null ? Set.of()
                : analyzerIds.stream().filter(id -> id != null && !id.isBlank()).map(String::trim)
                        .collect(Collectors.toSet());
    }

    private static boolean isRetired(InstrumentDetails instrument) {
        return Analyzer.AnalyzerStatus.RETIRED.name().equals(instrument.status());
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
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
