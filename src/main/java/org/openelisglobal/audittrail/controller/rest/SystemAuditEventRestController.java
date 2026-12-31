package org.openelisglobal.audittrail.controller.rest;

import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletResponse;
import java.awt.Color;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.text.StringEscapeUtils;
import org.apache.commons.validator.GenericValidator;
import org.hibernate.ObjectNotFoundException;
import org.openelisglobal.audittrail.service.AuditEntitySnapshotService;
import org.openelisglobal.audittrail.util.AuditFieldStringifier;
import org.openelisglobal.audittrail.valueholder.History;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.util.PdfExportSupport;
import org.openelisglobal.common.util.StringUtil;
import org.openelisglobal.history.service.HistoryService;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.person.valueholder.Person;
import org.openelisglobal.siteinformation.service.SiteInformationService;
import org.openelisglobal.siteinformation.valueholder.SiteInformation;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.openpdf.text.Document;
import org.openpdf.text.DocumentException;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.Phrase;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@PreAuthorize("hasRole('ADMIN')")
public class SystemAuditEventRestController {

    private static final int MAX_EXPORT_ROWS = PdfExportSupport.MAX_EXPORT_ROWS;

    private static final String PATIENT_ENTITY_NAME = "PATIENT";
    private static final String PERSON_ENTITY_NAME = "PERSON";
    private static final String SETTING_ENTITY_NAME = "site_information";

    @Autowired
    private HistoryService historyService;

    @Autowired
    private SystemUserService systemUserService;

    @Autowired
    private PatientService patientService;

    @Autowired
    private AuditEntitySnapshotService snapshotService;

    @Autowired
    private SiteInformationService siteInformationService;

    // Cached at startup — reference table mappings rarely change
    private Map<String, String> refTableNameToId = Collections.emptyMap();
    private Map<String, String> refTableIdToName = Collections.emptyMap();

    @PostConstruct
    private void initRefTableCache() {
        this.refTableNameToId = historyService.getSystemAuditReferenceTableIds();
        Map<String, String> idToName = new HashMap<>();
        this.refTableNameToId.forEach((name, id) -> idToName.put(id, name));
        this.refTableIdToName = Collections.unmodifiableMap(idToName);
    }

    @GetMapping("/rest/systemAuditEvents")
    public ResponseEntity<Map<String, Object>> getSystemAuditEvents(@RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate, @RequestParam(required = false) String userId,
            @RequestParam(required = false) String entityType, @RequestParam(required = false) String action,
            @RequestParam(required = false) String search, @RequestParam(required = false) String patientId,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "30") int pageSize) {

        Timestamp start = parseStartDate(startDate);
        Timestamp end = parseEndDate(endDate);
        int safePage = Math.max(1, page);
        int safePageSize = Math.max(1, Math.min(pageSize, 100));

        List<History> events;
        long totalItems;
        Patient scopedPatient = null;

        if (patientId != null && !patientId.isEmpty()) {
            scopedPatient = resolvePatient(patientId);
            Map<String, String> targets = buildPatientScopedTargets(patientId, scopedPatient);
            if (targets.isEmpty()) {
                events = Collections.emptyList();
                totalItems = 0L;
            } else {
                events = historyService.getSystemEventHistory(start, end, userId, targets, action, search, safePage,
                        safePageSize);
                totalItems = historyService.getSystemEventHistoryCount(start, end, userId, targets, action, search);
            }
        } else {
            List<String> refTableIds = resolveReferenceTableIds(entityType);
            events = historyService.getSystemEventHistory(start, end, userId, refTableIds, action, search, null,
                    safePage, safePageSize);
            totalItems = historyService.getSystemEventHistoryCount(start, end, userId, refTableIds, action, search,
                    null);
        }

        Map<String, String> userCache = new HashMap<>();
        List<Map<String, Object>> items = buildItemsWithOldNew(events, scopedPatient, userCache);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("events", items);
        response.put("page", safePage);
        response.put("pageSize", safePageSize);
        response.put("totalItems", totalItems);
        response.put("totalPages", (int) Math.ceil((double) totalItems / safePageSize));

        return ResponseEntity.ok(response);
    }

    private Patient resolvePatient(String patientId) {
        if (patientId == null || patientId.isEmpty() || !GenericValidator.isInt(patientId)) {
            return null;
        }
        try {
            return patientService.get(patientId);
        } catch (ObjectNotFoundException e) {
            return null;
        }
    }

    /**
     * Maps the patient's {@code PATIENT} and linked {@code PERSON} reference-table
     * IDs to their record IDs so DAO queries match both in one DB-sorted pass.
     */
    private Map<String, String> buildPatientScopedTargets(String patientId, Patient patient) {
        if (patientId == null || patientId.isEmpty() || !GenericValidator.isInt(patientId)) {
            return Collections.emptyMap();
        }
        Map<String, String> targets = new LinkedHashMap<>();
        String patientRefTableId = refTableNameToId.get(PATIENT_ENTITY_NAME);
        if (patientRefTableId != null) {
            targets.put(patientRefTableId, patientId);
        }
        String personRefTableId = refTableNameToId.get(PERSON_ENTITY_NAME);
        String personId = patient != null && patient.getPerson() != null ? patient.getPerson().getId() : null;
        if (personRefTableId != null && personId != null && !personId.isEmpty()) {
            targets.put(personRefTableId, personId);
        }
        return targets;
    }

    /**
     * Walks {@code events} (already sorted newest-first) and produces UI-ready rows
     * whose {@code changes} entries each carry both an {@code old} and a
     * {@code new} value per field. The newest occurrence of each (entity, field) is
     * paired with the entity's current persisted value when available
     * (patient-scoped queries pre-load the patient + linked person); older
     * occurrences chain to the next-newer row's old value for the same field.
     */
    private List<Map<String, Object>> buildItemsWithOldNew(List<History> events, Patient scopedPatient,
            Map<String, String> userCache) {
        Map<String, Map<String, String>> lastKnownNewByEntity = new HashMap<>();
        if (scopedPatient != null) {
            String patientRefTableId = refTableNameToId.get(PATIENT_ENTITY_NAME);
            if (patientRefTableId != null) {
                lastKnownNewByEntity.put(entityKey(patientRefTableId, scopedPatient.getId()),
                        currentValuesForPatient(scopedPatient));
            }
            Person person = scopedPatient.getPerson();
            String personRefTableId = refTableNameToId.get(PERSON_ENTITY_NAME);
            if (person != null && personRefTableId != null) {
                lastKnownNewByEntity.put(entityKey(personRefTableId, person.getId()), currentValuesForPerson(person));
            }
        }

        // Pre-parse changes once so we know which fields to fetch from each entity.
        Map<History, Map<String, String>> parsedByHistory = new LinkedHashMap<>();
        Map<String, java.util.Set<String>> fieldsByEntityKey = new HashMap<>();
        for (History h : events) {
            Map<String, String> parsed = parseChanges(h);
            parsedByHistory.put(h, parsed);
            if (!parsed.isEmpty()) {
                fieldsByEntityKey.computeIfAbsent(entityKey(h.getReferenceTable(), h.getReferenceId()),
                        k -> new java.util.HashSet<>()).addAll(parsed.keySet());
            }
        }
        for (Map.Entry<String, java.util.Set<String>> entry : fieldsByEntityKey.entrySet()) {
            if (lastKnownNewByEntity.containsKey(entry.getKey())) {
                continue;
            }
            String[] parts = entry.getKey().split(":", 2);
            if (parts.length != 2) {
                continue;
            }
            Map<String, String> current = snapshotService.loadFieldValues(refTableIdToName.get(parts[0]), parts[1],
                    entry.getValue());
            if (!current.isEmpty()) {
                lastKnownNewByEntity.put(entry.getKey(), current);
            }
        }

        List<Map<String, Object>> items = new ArrayList<>();
        Map<String, String> settingNames = new HashMap<>();
        for (History h : events) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", h.getId());
            item.put("timestamp", h.getTimestamp());
            item.put("user", resolveUserName(h.getSysUserId(), userCache));
            String entityType = refTableIdToName.getOrDefault(h.getReferenceTable(), h.getReferenceTable());
            item.put("entityType", entityType);
            item.put("entityId", h.getReferenceId());
            if (SETTING_ENTITY_NAME.equals(entityType)) {
                String settingName = settingName(h.getReferenceId(), settingNames);
                if (!settingName.isEmpty()) {
                    item.put("entityLabel", settingName);
                }
            }
            item.put("action", mapActivity(h.getActivity()));

            Map<String, String> oldByField = parsedByHistory.getOrDefault(h, Collections.emptyMap());
            String key = entityKey(h.getReferenceTable(), h.getReferenceId());
            Map<String, String> entityCurrent = lastKnownNewByEntity.computeIfAbsent(key, k -> new HashMap<>());
            Map<String, Map<String, String>> changesWithBoth = new LinkedHashMap<>();
            if (oldByField.isEmpty() && "U".equals(h.getActivity())) {
                // Empty-changes Update: the audit XML didn't record any per-field
                // diff (typically a Hibernate ghost-flush or fields whose pre-update
                // values were already blank). Fall back to showing the entity's
                // current state so the row carries some signal beyond "Updated".
                Map<String, String> snapshot = snapshotService.loadSnapshot(refTableIdToName.get(h.getReferenceTable()),
                        h.getReferenceId());
                for (Map.Entry<String, String> entry : snapshot.entrySet()) {
                    Map<String, String> pair = new LinkedHashMap<>();
                    pair.put("old", "");
                    pair.put("new", entry.getValue());
                    changesWithBoth.put(entry.getKey(), pair);
                }
            } else {
                for (Map.Entry<String, String> entry : oldByField.entrySet()) {
                    String field = entry.getKey();
                    String oldVal = AuditFieldStringifier.sanitize(entry.getValue());
                    String newVal = entityCurrent.getOrDefault(field, "");
                    Map<String, String> pair = new LinkedHashMap<>();
                    pair.put("old", oldVal);
                    pair.put("new", newVal);
                    changesWithBoth.put(field, pair);
                    entityCurrent.put(field, oldVal);
                }
            }
            item.put("changes", changesWithBoth);
            items.add(item);
        }
        return items;
    }

    private String entityKey(String refTableId, String refId) {
        return (refTableId == null ? "" : refTableId) + ":" + (refId == null ? "" : refId);
    }

    private Map<String, String> currentValuesForPatient(Patient p) {
        Map<String, String> values = new HashMap<>();
        putIfPresent(values, "gender", p.getGender());
        putIfPresent(values, "nationalId", p.getNationalId());
        putIfPresent(values, "externalId", p.getExternalId());
        putIfPresent(values, "birthDateForDisplay", p.getBirthDateForDisplay());
        return values;
    }

    private Map<String, String> currentValuesForPerson(Person p) {
        Map<String, String> values = new HashMap<>();
        putIfPresent(values, "firstName", p.getFirstName());
        putIfPresent(values, "lastName", p.getLastName());
        putIfPresent(values, "email", p.getEmail());
        putIfPresent(values, "primaryPhone", p.getPrimaryPhone());
        return values;
    }

    private void putIfPresent(Map<String, String> map, String key, String value) {
        if (value != null && !value.isEmpty()) {
            map.put(key, value);
        }
    }

    @GetMapping("/rest/systemAuditEvents/entityTypes")
    public ResponseEntity<List<Map<String, String>>> getEntityTypes() {
        List<Map<String, String>> types = new ArrayList<>();
        for (Map.Entry<String, String> entry : refTableNameToId.entrySet()) {
            Map<String, String> type = new LinkedHashMap<>();
            type.put("id", entry.getValue());
            type.put("name", entry.getKey());
            types.add(type);
        }
        return ResponseEntity.ok(types);
    }

    @GetMapping("/rest/systemAuditEvents/export")
    public void exportCsv(@RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate, @RequestParam(required = false) String userId,
            @RequestParam(required = false) String entityType, @RequestParam(required = false) String action,
            @RequestParam(required = false) String search, @RequestParam(required = false) String patientId,
            HttpServletResponse response) throws IOException {

        response.setContentType("text/csv");
        response.setHeader("Content-Disposition", "attachment; filename=\"system-audit-events.csv\"");

        Timestamp start = parseStartDate(startDate);
        Timestamp end = parseEndDate(endDate);
        Patient scopedPatient = resolvePatient(patientId);
        List<History> events = loadExportEvents(start, end, userId, entityType, action, search, patientId,
                scopedPatient);
        Map<String, String> userCache = new HashMap<>();
        List<Map<String, Object>> items = buildItemsWithOldNew(events, scopedPatient, userCache);

        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        PrintWriter writer = response.getWriter();
        writer.printf("%s,%s,%s,%s,%s,%s,%s%n", MessageUtil.getMessage("auditTrail.export.header.timestamp"),
                MessageUtil.getMessage("auditTrail.export.header.user"),
                MessageUtil.getMessage("auditTrail.export.header.entityType"),
                MessageUtil.getMessage("auditTrail.export.header.entityId"),
                MessageUtil.getMessage("auditTrail.export.header.action"),
                MessageUtil.getMessage("auditTrail.export.header.oldValue"),
                MessageUtil.getMessage("auditTrail.export.header.newValue"));
        for (Map<String, Object> item : items) {
            @SuppressWarnings("unchecked")
            Map<String, Map<String, String>> changes = (Map<String, Map<String, String>>) item.get("changes");
            Timestamp ts = (Timestamp) item.get("timestamp");
            writer.printf("%s,%s,%s,%s,%s,%s,%s%n", StringUtil.csvEscape(ts != null ? sdf.format(ts) : ""),
                    StringUtil.csvEscape((String) item.get("user")),
                    StringUtil.csvEscape((String) item.get("entityType")), StringUtil.csvEscape(entityCell(item)),
                    StringUtil.csvEscape((String) item.get("action")),
                    StringUtil.csvEscape(formatChangesColumn(changes, "old")),
                    StringUtil.csvEscape(formatChangesColumn(changes, "new")));
        }
        writer.flush();
    }

    /**
     * Renders the per-field changes map into a single comma-separated string
     * suitable for one cell of a CSV or PDF export. {@code which} selects which
     * side of each pair to read — {@code "old"} or {@code "new"}; fields whose
     * value on that side is blank are skipped, so the cell only carries the column
     * it actually has data for.
     */
    private String formatChangesColumn(Map<String, Map<String, String>> changes, String which) {
        if (changes == null || changes.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Map<String, String>> entry : changes.entrySet()) {
            String value = entry.getValue() == null ? null : entry.getValue().get(which);
            if (value == null || value.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(entry.getKey()).append(": ").append(value);
        }
        return sb.toString();
    }

    @GetMapping("/rest/systemAuditEvents/exportPdf")
    public void exportPdf(@RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate, @RequestParam(required = false) String userId,
            @RequestParam(required = false) String entityType, @RequestParam(required = false) String action,
            @RequestParam(required = false) String search, @RequestParam(required = false) String patientId,
            HttpServletResponse response) throws IOException {

        response.setContentType("application/pdf");
        response.setHeader("Content-Disposition", "attachment; filename=\"system-audit-events.pdf\"");

        Timestamp start = parseStartDate(startDate);
        Timestamp end = parseEndDate(endDate);
        Patient scopedPatient = resolvePatient(patientId);
        List<History> events = loadExportEvents(start, end, userId, entityType, action, search, patientId,
                scopedPatient);
        Map<String, String> userCache = new HashMap<>();
        List<Map<String, Object>> items = buildItemsWithOldNew(events, scopedPatient, userCache);
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

        try {
            Document document = new Document(PdfExportSupport.pageSize().rotate());
            PdfWriter.getInstance(document, response.getOutputStream());
            document.open();

            Font headerFont = new Font(Font.HELVETICA, 10, Font.BOLD, Color.WHITE);
            Font cellFont = new Font(Font.HELVETICA, 9);
            Font titleFont = new Font(Font.HELVETICA, 14, Font.BOLD);

            document.add(new Phrase(MessageUtil.getMessage("auditTrail.export.title.systemAuditEvents") + "\n\n",
                    titleFont));

            PdfPTable table = new PdfPTable(7);
            table.setWidthPercentage(100);
            table.setWidths(new float[] { 2.6f, 2f, 2f, 1.4f, 1.2f, 3.4f, 3.4f });

            String[] headers = { MessageUtil.getMessage("auditTrail.export.header.timestamp"),
                    MessageUtil.getMessage("auditTrail.export.header.user"),
                    MessageUtil.getMessage("auditTrail.export.header.entityType"),
                    MessageUtil.getMessage("auditTrail.export.header.entityId"),
                    MessageUtil.getMessage("auditTrail.export.header.action"),
                    MessageUtil.getMessage("auditTrail.export.header.oldValue"),
                    MessageUtil.getMessage("auditTrail.export.header.newValue") };
            for (String header : headers) {
                PdfPCell cell = new PdfPCell(new Phrase(header, headerFont));
                cell.setBackgroundColor(new Color(51, 102, 179));
                cell.setHorizontalAlignment(Element.ALIGN_CENTER);
                cell.setPadding(5);
                table.addCell(cell);
            }

            for (Map<String, Object> item : items) {
                @SuppressWarnings("unchecked")
                Map<String, Map<String, String>> changes = (Map<String, Map<String, String>>) item.get("changes");
                Timestamp ts = (Timestamp) item.get("timestamp");
                table.addCell(new Phrase(ts != null ? sdf.format(ts) : "", cellFont));
                table.addCell(new Phrase((String) item.get("user"), cellFont));
                table.addCell(new Phrase((String) item.get("entityType"), cellFont));
                table.addCell(new Phrase(entityCell(item), cellFont));
                table.addCell(new Phrase((String) item.get("action"), cellFont));
                table.addCell(new Phrase(formatChangesColumn(changes, "old"), cellFont));
                table.addCell(new Phrase(formatChangesColumn(changes, "new"), cellFont));
            }

            document.add(table);
            document.close();
        } catch (DocumentException e) {
            LogEvent.logError(e);
            throw new IOException("Error generating PDF", e);
        }
    }

    private List<History> loadExportEvents(Timestamp start, Timestamp end, String userId, String entityType,
            String action, String search, String patientId, Patient scopedPatient) {
        if (patientId != null && !patientId.isEmpty()) {
            Map<String, String> targets = buildPatientScopedTargets(patientId, scopedPatient);
            if (targets.isEmpty()) {
                return Collections.emptyList();
            }
            return historyService.getSystemEventHistory(start, end, userId, targets, action, search, 1,
                    MAX_EXPORT_ROWS);
        }
        return historyService.getSystemEventHistory(start, end, userId, resolveReferenceTableIds(entityType), action,
                search, null, 1, MAX_EXPORT_ROWS);
    }

    private List<String> resolveReferenceTableIds(String entityType) {
        if (entityType == null || entityType.isEmpty()) {
            return new ArrayList<>(refTableNameToId.values());
        }
        List<String> ids = new ArrayList<>();
        for (String name : entityType.split(",")) {
            String id = refTableNameToId.get(name.trim());
            if (id != null) {
                ids.add(id);
            }
        }
        return ids;
    }

    /**
     * Parse the XML-encoded changes blob into a map of field name → pre-update
     * value, decoded. The format is: {@code <fieldName>value</fieldName>\n} per
     * changed field.
     */
    private Map<String, String> parseChanges(History history) {
        if (history.getChanges() == null || "I".equals(history.getActivity())) {
            return Collections.emptyMap();
        }
        try {
            String xml = new String(history.getChanges(), StandardCharsets.UTF_8);
            Map<String, String> changes = new LinkedHashMap<>();
            int pos = 0;
            while (pos < xml.length()) {
                int openStart = xml.indexOf('<', pos);
                if (openStart < 0)
                    break;
                int openEnd = xml.indexOf('>', openStart);
                if (openEnd < 0)
                    break;
                String tag = xml.substring(openStart + 1, openEnd);
                if (tag.startsWith("/")) {
                    pos = openEnd + 1;
                    continue;
                }
                String closeTag = "</" + tag + ">";
                int closeStart = xml.indexOf(closeTag, openEnd);
                if (closeStart < 0) {
                    pos = openEnd + 1;
                    continue;
                }
                String value = xml.substring(openEnd + 1, closeStart);
                changes.put(tag, StringEscapeUtils.unescapeXml(value));
                pos = closeStart + closeTag.length();
            }
            return changes;
        } catch (Exception e) {
            LogEvent.logWarn("SystemAuditEventRestController", "parseChanges",
                    "Failed to parse changes for history " + history.getId());
            return Collections.emptyMap();
        }
    }

    /**
     * The name of the setting a site_information row holds, so a settings change
     * says which setting it was; empty when the row no longer exists.
     */
    private String settingName(String settingId, Map<String, String> cache) {
        if (GenericValidator.isBlankOrNull(settingId)) {
            return "";
        }
        return cache.computeIfAbsent(settingId, id -> {
            try {
                SiteInformation setting = siteInformationService.getSiteInformationById(id);
                return setting == null || setting.getName() == null ? "" : setting.getName();
            } catch (ObjectNotFoundException e) {
                return "";
            }
        });
    }

    /**
     * The record cell of an export: its id, and the setting name when there is one.
     */
    private String entityCell(Map<String, Object> item) {
        String entityId = (String) item.get("entityId");
        String label = (String) item.get("entityLabel");
        String id = entityId == null ? "" : entityId;
        return label == null ? id : id + " (" + label + ")";
    }

    private String resolveUserName(String sysUserId, Map<String, String> cache) {
        if (sysUserId == null || sysUserId.isEmpty()) {
            return "";
        }
        return cache.computeIfAbsent(sysUserId, id -> {
            SystemUser user = systemUserService.getUserById(id);
            if (user != null) {
                String first = user.getFirstName() != null ? user.getFirstName() : "";
                String last = user.getLastName() != null ? user.getLastName() : "";
                return (first + " " + last).trim();
            }
            return id;
        });
    }

    private String mapActivity(String activity) {
        if ("I".equals(activity))
            return MessageUtil.getMessage("auditTrail.activity.insert");
        if ("U".equals(activity))
            return MessageUtil.getMessage("auditTrail.activity.update");
        if ("D".equals(activity))
            return MessageUtil.getMessage("auditTrail.activity.delete");
        return activity;
    }

    private Timestamp parseStartDate(String dateStr) {
        if (dateStr == null || dateStr.isEmpty())
            return null;
        try {
            LocalDate date = LocalDate.parse(dateStr);
            return Timestamp.from(date.atStartOfDay(ZoneId.of("UTC")).toInstant());
        } catch (java.time.format.DateTimeParseException e) {
            LogEvent.logWarn("SystemAuditEventRestController", "parseStartDate",
                    "Invalid startDate format: " + dateStr);
            return null;
        }
    }

    private Timestamp parseEndDate(String dateStr) {
        if (dateStr == null || dateStr.isEmpty())
            return null;
        try {
            LocalDate date = LocalDate.parse(dateStr);
            return Timestamp.from(date.atTime(LocalTime.MAX).atZone(ZoneId.of("UTC")).toInstant());
        } catch (java.time.format.DateTimeParseException e) {
            LogEvent.logWarn("SystemAuditEventRestController", "parseEndDate", "Invalid endDate format: " + dateStr);
            return null;
        }
    }
}
