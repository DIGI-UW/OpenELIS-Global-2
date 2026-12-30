package org.openelisglobal.organization.locations;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.util.CsvParsingUtil;
import org.openelisglobal.configuration.service.ConfigurationImportRunService;
import org.openelisglobal.configuration.service.ConfigurationInitializationService;
import org.openelisglobal.configuration.service.ConfigurationReloadFileResult;
import org.openelisglobal.configuration.service.ConfigurationReloadOptions;
import org.openelisglobal.configuration.service.ConfigurationReloadResult;
import org.openelisglobal.configuration.service.CsvLoadSummary;
import org.openelisglobal.configuration.service.CsvRow;
import org.openelisglobal.configuration.service.ImportRunContext;
import org.openelisglobal.configuration.service.LoadedRow;
import org.openelisglobal.configuration.service.ReferenceAliasService;
import org.openelisglobal.configuration.service.RowTransactionRunner;
import org.openelisglobal.configuration.valueholder.ConfigurationImportRun;
import org.openelisglobal.organization.locations.LocationsApi.ActiveRequest;
import org.openelisglobal.organization.locations.LocationsApi.Detail;
import org.openelisglobal.organization.locations.LocationsApi.Identifier;
import org.openelisglobal.organization.locations.LocationsApi.Query;
import org.openelisglobal.organization.locations.LocationsApi.Referral;
import org.openelisglobal.organization.locations.LocationsApi.Row;
import org.openelisglobal.organization.locations.LocationsApi.SaveRequest;
import org.openelisglobal.organization.locations.LocationsApi.Site;
import org.openelisglobal.organization.locations.LocationsApi.Usage;
import org.openelisglobal.organization.locations.LocationsApi.Ward;
import org.openelisglobal.organization.locations.LocationsApi.WardRequest;
import org.openelisglobal.organization.locations.LocationsImportApi.Candidate;
import org.openelisglobal.organization.locations.LocationsImportApi.Deactivation;
import org.openelisglobal.organization.locations.LocationsImportApi.Decision;
import org.openelisglobal.organization.locations.LocationsImportApi.Options;
import org.openelisglobal.organization.locations.LocationsImportApi.Plan;
import org.openelisglobal.organization.locations.LocationsImportApi.PlanRow;
import org.openelisglobal.organization.locations.LocationsImportApi.RecentRun;
import org.openelisglobal.organization.locations.LocationsImportApi.Scope;
import org.openelisglobal.organization.locations.LocationsImportContext.PendingAreas;
import org.openelisglobal.organization.service.OrganizationChangeService;
import org.openelisglobal.organization.service.OrganizationChangeService.FieldChange;
import org.openelisglobal.organization.service.OrganizationIdentifierService;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.service.OrganizationTypeService;
import org.openelisglobal.organization.service.ThisLaboratoryService;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.organization.valueholder.OrganizationIdentifier;
import org.openelisglobal.organization.valueholder.OrganizationType;
import org.openelisglobal.organization.valueholder.WardServiceType;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.openelisglobal.vector.service.VectorSamplingSiteService;
import org.openelisglobal.vector.valueholder.VectorSamplingSite;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class LocationsImportServiceImpl implements LocationsImportService {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ADDRESS_DOMAIN = "address-hierarchy";
    private static final String SUPERVISING = LocationsImportApi.COLUMN_SUPERVISING_FACILITY;
    private static final String[] BASE_COLUMNS = { "type", "code", "name", "shortName", "parentCode", "parentName",
            "parentType", SUPERVISING, "active", "streetAddress", "city", "state", "zipCode", "gpsLatitude",
            "gpsLongitude", "contactName", "phone", "email", "internetAddress", "category", "ownership", "serviceType",
            "siteType", "subtype", "environmentalZone", "description", "approvalStatus", "accreditationBody",
            "accreditationNumber", "accreditationExpiry", "lastReviewDate", "nextReviewDue", "fhirId" };
    private static final String IDENTIFIER_PREFIX = "identifier:";

    @Value("${org.openelisglobal.configuration.dir:/var/lib/openelis-global/configuration/backend}")
    private String configurationBaseDir;

    @Value("${org.openelisglobal.configuration.instance-id:#{null}}")
    private String instanceId;

    @Autowired
    @Lazy
    private LocationsService locationsService;
    @Autowired
    private OrganizationService organizationService;
    @Autowired
    private ThisLaboratoryService thisLaboratoryService;
    @Autowired
    private OrganizationTypeService organizationTypeService;
    @Autowired
    private OrganizationIdentifierService identifierService;
    @Autowired
    private OrganizationChangeService changeService;
    @Autowired
    private ReferenceAliasService aliasService;
    @Autowired
    private ConfigurationImportRunService importRunService;
    @Autowired
    @Lazy
    private ConfigurationInitializationService initializationService;
    @Autowired
    @Lazy
    private OrganizationsConfigurationHandler organizationsHandler;
    @Autowired
    private VectorSamplingSiteService samplingSiteService;
    @Autowired
    private SystemUserService systemUserService;

    // ---------------------------------------------------------------- preview and
    // apply

    @Override
    public Plan preview(List<MultipartFile> files, List<String> areas, Options options, String sysUserId) {
        List<Upload> uploads = uploads(files, areas);
        ConfigurationImportRun run = importRunService.start(ConfigurationImportRun.SOURCE_PREVIEW, sysUserId);
        List<Plan> plans = new ArrayList<>();
        boolean failed = false;
        try {
            LocationsImportContext.set(options);
            PendingAreas pendingAreas = new PendingAreas();
            LocationsImportContext.setPendingAreas(pendingAreas);
            for (Upload upload : uploads) {
                plans.add(previewUpload(upload, options, pendingAreas));
            }
            failed = plans.stream().anyMatch(plan -> !plan.errors().isEmpty());
        } finally {
            LocationsImportContext.clear();
            Plan merged = merge(run.getId(), options, plans);
            importRunService.finish(run, summarize(merged, uploads, false), failed);
        }
        return merge(run.getId(), options, plans);
    }

    @Override
    public Plan apply(List<MultipartFile> files, List<String> areas, Options options, String sysUserId) {
        List<Upload> uploads = uploads(files, areas);
        ConfigurationImportRun run = importRunService.start(ConfigurationImportRun.SOURCE_APPLY, sysUserId);
        List<Plan> plans = new ArrayList<>();
        boolean failed = false;
        try {
            LocationsImportContext.set(options);
            List<Upload> areaUploads = uploads.stream().filter(u -> !u.organizations()).collect(Collectors.toList());
            for (Upload upload : areaUploads) {
                plans.add(previewUpload(upload, options, new PendingAreas()));
            }
            if (!areaUploads.isEmpty()) {
                Set<String> names = areaUploads.stream().map(Upload::storedName).collect(Collectors.toSet());
                storeAll(areaUploads);
                ConfigurationReloadResult result = initializationService
                        .reload(ConfigurationReloadOptions.forFiles(Set.of(ADDRESS_DOMAIN), names));
                for (ConfigurationReloadFileResult outcome : result.files()) {
                    if (outcome.status() == ConfigurationReloadFileResult.Status.ERROR) {
                        plans.add(errorPlan(outcome.fileName(), outcome.errorMessage()));
                    }
                }
                plans.addAll(notProcessed(areaUploads, result));
            }
            List<Upload> organizationUploads = uploads.stream().filter(Upload::organizations)
                    .collect(Collectors.toList());
            if (!organizationUploads.isEmpty()) {
                storeAll(organizationUploads);
                organizationsHandler.clearLastPlan();
                Set<String> names = organizationUploads.stream().map(Upload::storedName).collect(Collectors.toSet());
                ConfigurationReloadResult result = initializationService.reload(
                        ConfigurationReloadOptions.forFiles(Set.of(OrganizationsConfigurationHandler.DOMAIN), names));
                for (ConfigurationReloadFileResult outcome : result.files()) {
                    if (outcome.status() == ConfigurationReloadFileResult.Status.ERROR) {
                        plans.add(errorPlan(outcome.fileName(), outcome.errorMessage()));
                    } else if (outcome.status() == ConfigurationReloadFileResult.Status.SKIPPED) {
                        plans.add(errorPlan(outcome.fileName(), "not loaded: " + outcome.skippedReason()));
                    }
                }
                plans.addAll(notProcessed(organizationUploads, result));
                Plan loaded = organizationsHandler.getLastPlan();
                if (loaded != null) {
                    plans.add(loaded);
                }
            }
            failed = plans.stream().anyMatch(plan -> !plan.errors().isEmpty());
        } catch (RuntimeException e) {
            failed = true;
            LogEvent.logError(this.getClass().getSimpleName(), "apply", e.getMessage());
            plans.add(errorPlan("", e.getMessage()));
        } finally {
            LocationsImportContext.clear();
            Plan merged = merge(run.getId(), options, plans);
            importRunService.finish(run, summarize(merged, uploads, true), failed);
        }
        return merge(run.getId(), options, plans);
    }

    /**
     * {@code fileName} is the name the user gave the file; {@code storedName} is
     * the name it is stored and reloaded under, one its loader picks up.
     */
    private record Upload(MultipartFile file, String fileName, String area, String storedName) {
        boolean organizations() {
            return LocationsImportApi.AREA_ORGANIZATIONS.equals(area);
        }
    }

    private static List<Upload> uploads(List<MultipartFile> files, List<String> areas) {
        List<Upload> uploads = new ArrayList<>();
        for (int i = 0; i < files.size(); i++) {
            MultipartFile file = files.get(i);
            String name = fileNameOf(file);
            String declared = areas != null && i < areas.size() ? areas.get(i) : null;
            String area = GenericValidator.isBlankOrNull(declared) ? inferArea(name) : declared.trim();
            if (!List.of(LocationsImportApi.AREA_ORGANIZATIONS, LocationsImportApi.AREA_LEVELS,
                    LocationsImportApi.AREA_VALUES).contains(area)) {
                throw new IllegalArgumentException("'" + area + "' is not an import area");
            }
            uploads.add(new Upload(file, name, area, storedName(name, area)));
        }
        List<String> order = List.of(LocationsImportApi.AREA_LEVELS, LocationsImportApi.AREA_VALUES,
                LocationsImportApi.AREA_ORGANIZATIONS);
        uploads.sort((a, b) -> Integer.compare(order.indexOf(a.area()), order.indexOf(b.area())));
        return uploads;
    }

    /**
     * A name the area's loader picks up: organizations files must match
     * {@code organizations*.csv} and level files {@code *-levels.csv}, and value
     * files must not look like level files. The user's own name is kept when it
     * already fits.
     */
    static String storedName(String fileName, String area) {
        String csv = fileName.toLowerCase(Locale.ROOT).endsWith(".csv") ? fileName : fileName + ".csv";
        String lower = csv.toLowerCase(Locale.ROOT);
        String stem = csv.substring(0, csv.length() - ".csv".length());
        if (LocationsImportApi.AREA_ORGANIZATIONS.equals(area)) {
            return lower.startsWith("organizations") ? csv : "organizations-" + csv;
        }
        if (LocationsImportApi.AREA_LEVELS.equals(area)) {
            return lower.endsWith("-levels.csv") ? csv : stem + "-levels.csv";
        }
        return lower.endsWith("-levels.csv") ? stem + "-values.csv" : csv;
    }

    private static String inferArea(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.contains("-levels")) {
            return LocationsImportApi.AREA_LEVELS;
        }
        if (lower.contains("-values")) {
            return LocationsImportApi.AREA_VALUES;
        }
        return LocationsImportApi.AREA_ORGANIZATIONS;
    }

    private static String fileNameOf(MultipartFile file) {
        String original = file.getOriginalFilename();
        if (original == null || original.isBlank()) {
            throw new IllegalArgumentException("Every uploaded file needs a name");
        }
        String name = Paths.get(original.replace('\\', '/')).getFileName().toString();
        if (!name.toLowerCase(Locale.ROOT).endsWith(".csv")) {
            throw new IllegalArgumentException("Import files are CSV; '" + name + "' is not");
        }
        return name;
    }

    private Path directoryFor(String domain) {
        Path directory = Paths.get(configurationBaseDir, domain);
        if (instanceId != null && !instanceId.isBlank()) {
            directory = directory.resolve(instanceId);
        }
        return directory;
    }

    private void storeAll(List<Upload> uploads) {
        for (Upload upload : uploads) {
            String domain = upload.organizations() ? OrganizationsConfigurationHandler.DOMAIN : ADDRESS_DOMAIN;
            Path target = directoryFor(domain).resolve(upload.storedName());
            try {
                Files.createDirectories(target.getParent());
                Files.copy(upload.file().getInputStream(), target, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                throw new IllegalStateException(
                        "Could not save " + upload.fileName() + " to " + target.getParent() + ": " + e.getMessage(), e);
            }
        }
    }

    private Plan previewUpload(Upload upload, Options options, PendingAreas pendingAreas) {
        try (InputStream in = upload.file().getInputStream()) {
            if (upload.organizations()) {
                organizationsHandler.processConfiguration(in, upload.fileName(), true);
                Plan plan = organizationsHandler.getLastPlan();
                return plan == null ? errorPlan(upload.fileName(), "the organizations loader produced no plan") : plan;
            }
            if (LocationsImportApi.AREA_LEVELS.equals(upload.area())) {
                return previewLevels(in, upload.fileName());
            }
            return previewValues(in, upload.fileName(), pendingAreas);
        } catch (Exception e) {
            return errorPlan(upload.fileName(), CsvLoadSummary.reason(e));
        }
    }

    /**
     * A file the reload did not process is reported, so Apply never says "Import
     * complete" for a file that wrote nothing.
     */
    private static List<Plan> notProcessed(List<Upload> uploads, ConfigurationReloadResult result) {
        Set<String> processed = result.files().stream().map(ConfigurationReloadFileResult::fileName)
                .collect(Collectors.toSet());
        List<Plan> missing = new ArrayList<>();
        for (Upload upload : uploads) {
            if (!processed.contains(upload.storedName())) {
                missing.add(errorPlan(upload.fileName(), "was not loaded; nothing was written from this file"));
            }
        }
        return missing;
    }

    private static Plan errorPlan(String fileName, String error) {
        return new Plan(null, null, null, new LinkedHashMap<>(), List.of(), List.of(), 0,
                List.of((fileName == null || fileName.isEmpty() ? "" : fileName + ": ") + error), List.of());
    }

    private static Plan merge(String runId, Options options, List<Plan> plans) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String key : List.of(LocationsImportApi.OUTCOME_NEW, LocationsImportApi.OUTCOME_UPDATED,
                LocationsImportApi.OUTCOME_UNCHANGED, LocationsImportApi.OUTCOME_REACTIVATED, "deactivated",
                LocationsImportApi.OUTCOME_DECISION, LocationsImportApi.OUTCOME_REJECTED)) {
            counts.put(key, 0);
        }
        List<PlanRow> rows = new ArrayList<>();
        List<Deactivation> deactivations = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        Set<String> ignoredColumns = new LinkedHashSet<>();
        Scope scope = null;
        int unresolved = 0;
        for (Plan plan : plans) {
            plan.counts().forEach((key, value) -> counts.merge(key, value, Integer::sum));
            rows.addAll(plan.rows());
            deactivations.addAll(plan.deactivations());
            errors.addAll(plan.errors());
            ignoredColumns.addAll(plan.ignoredColumns());
            unresolved += plan.unresolvedCount();
            if (plan.scope() != null) {
                scope = plan.scope();
            }
        }
        return new Plan(runId, options == null ? LocationsImportApi.MODE_MERGE : options.mode(), scope, counts, rows,
                deactivations, unresolved, errors, new ArrayList<>(ignoredColumns));
    }

    private static String summarize(Plan plan, List<Upload> uploads, boolean applied) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("mode", plan.mode());
        summary.put("applied", applied);
        summary.put("files", uploads.stream().map(Upload::fileName).collect(Collectors.toList()));
        summary.put("counts", plan.counts());
        summary.put("errors", plan.errors());
        List<Map<String, Object>> rows = new ArrayList<>();
        for (PlanRow row : plan.rows()) {
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("file", row.file());
            line.put("line", row.line());
            line.put("outcome", row.outcome());
            line.put("type", row.type());
            line.put("code", row.code());
            line.put("name", row.name());
            line.put("reason", row.reason() != null || row.warnings() == null || row.warnings().isEmpty() ? row.reason()
                    : String.join("; ", row.warnings()));
            rows.add(line);
        }
        for (Deactivation deactivation : plan.deactivations()) {
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("outcome", "deactivated");
            line.put("code", deactivation.code());
            line.put("name", deactivation.name());
            rows.add(line);
        }
        summary.put("rows", rows);
        try {
            return JSON.writeValueAsString(summary);
        } catch (Exception e) {
            return "{}";
        }
    }

    // ---------------------------------------------------------------- geographic
    // area files

    private Plan previewLevels(InputStream in, String fileName) throws IOException {
        BufferedReader reader = CsvParsingUtil.openCsvReader(in);
        String headerLine = reader.readLine();
        if (headerLine == null) {
            return errorPlan(fileName, "the file is empty");
        }
        String[] headers = CsvParsingUtil.parseCsvLine(headerLine);
        int levelIndex = CsvParsingUtil.findColumn(headers, "level");
        int nameIndex = CsvParsingUtil.findColumn(headers, "typeName");
        if (levelIndex < 0 || nameIndex < 0) {
            return errorPlan(fileName, "a levels file needs 'level' and 'typeName' columns");
        }
        Map<Integer, String> existing = new HashMap<>();
        for (OrganizationType type : organizationTypeService.getAllOrganizationTypes()) {
            if (type.getHierarchyLevel() != null && type.getHierarchyLevel() > 0) {
                existing.put(type.getHierarchyLevel(), type.getName());
            }
        }
        List<PlanRow> rows = new ArrayList<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        String line;
        int lineNumber = 1;
        while ((line = reader.readLine()) != null) {
            lineNumber++;
            if (CsvParsingUtil.isSkippableLine(line)) {
                continue;
            }
            String[] values = CsvParsingUtil.parseCsvLine(line);
            String levelText = CsvParsingUtil.getValueOrEmpty(values, levelIndex).trim();
            String name = CsvParsingUtil.getValueOrEmpty(values, nameIndex).trim();
            String outcome;
            String reason = null;
            if (!levelText.matches("\\d+") || name.isEmpty()) {
                outcome = LocationsImportApi.OUTCOME_REJECTED;
                reason = "level must be a number and typeName is required";
            } else if (name.equalsIgnoreCase(existing.get(Integer.valueOf(levelText)))) {
                outcome = LocationsImportApi.OUTCOME_UNCHANGED;
            } else if (existing.containsKey(Integer.valueOf(levelText))) {
                outcome = LocationsImportApi.OUTCOME_UPDATED;
            } else {
                outcome = LocationsImportApi.OUTCOME_NEW;
            }
            counts.merge(outcome, 1, Integer::sum);
            rows.add(new PlanRow(fileName, lineNumber, outcome, "level " + levelText, null, name, null, reason,
                    List.of(), List.of(), null, false, null, List.of()));
        }
        List<String> ignoredColumns = new ArrayList<>();
        for (int i = 0; i < headers.length; i++) {
            String header = headers[i] == null ? "" : headers[i].trim();
            if (i != levelIndex && i != nameIndex && !header.isEmpty()) {
                ignoredColumns.add(header);
            }
        }
        return new Plan(null, null, null, counts, rows, List.of(), 0, List.of(), ignoredColumns);
    }

    /**
     * Each line's outcome, and every area it adds recorded in {@code pendingAreas},
     * so the organizations file of the same preview finds them (OGC-1753).
     */
    private Plan previewValues(InputStream in, String fileName, PendingAreas pendingAreas) throws IOException {
        BufferedReader reader = CsvParsingUtil.openCsvReader(in);
        String headerLine = reader.readLine();
        if (headerLine == null) {
            return errorPlan(fileName, "the file is empty");
        }
        String[] levelNames = CsvParsingUtil.parseCsvLine(headerLine);
        Map<String, Organization> areasByPath = new HashMap<>();
        for (Organization organization : organizationService.getAllWithTypes()) {
            if (LocationsApi.KIND_AREA.equals(LocationsServiceImpl.kindOf(organization))) {
                areasByPath.put(pathKey(organization), organization);
            }
        }
        Set<String> seen = new HashSet<>();
        List<PlanRow> rows = new ArrayList<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        String line;
        int lineNumber = 1;
        while ((line = reader.readLine()) != null) {
            lineNumber++;
            if (CsvParsingUtil.isSkippableLine(line)) {
                continue;
            }
            String[] values = CsvParsingUtil.parseCsvLine(line);
            StringBuilder key = new StringBuilder();
            int created = 0;
            String deepest = null;
            String deepestCode = null;
            for (int i = 0; i < levelNames.length && i < values.length; i++) {
                String cell = values[i] == null ? "" : values[i].trim();
                if (cell.isEmpty()) {
                    break;
                }
                String[] parts = cell.split("%", 2);
                String name = parts[0].trim();
                deepest = name;
                deepestCode = parts.length > 1 ? parts[1].trim() : null;
                key.append('/').append(name.toLowerCase(Locale.ROOT));
                String nodeKey = key.toString();
                if (!areasByPath.containsKey(nodeKey)) {
                    pendingAreas.add(deepestCode, name);
                    if (seen.add(nodeKey)) {
                        created++;
                    }
                }
            }
            String outcome = deepest == null ? LocationsImportApi.OUTCOME_REJECTED
                    : created > 0 ? LocationsImportApi.OUTCOME_NEW : LocationsImportApi.OUTCOME_UNCHANGED;
            counts.merge(outcome, 1, Integer::sum);
            rows.add(new PlanRow(fileName, lineNumber, outcome, "area", deepestCode, deepest, null,
                    deepest == null ? "the row has no area" : null, List.of(), List.of(), null, false, null,
                    List.of()));
        }
        return new Plan(null, null, null, counts, rows, List.of(), 0, List.of(), List.of());
    }

    private static String pathKey(Organization area) {
        List<String> names = new ArrayList<>();
        Organization current = area;
        Set<String> guard = new HashSet<>();
        while (current != null && current.getId() != null && guard.add(current.getId())) {
            names.add(0, current.getOrganizationName().toLowerCase(Locale.ROOT));
            Organization parent = current.getOrganization();
            current = parent == null || parent.getId() == null || parent.getId().equals(current.getId()) ? null
                    : parent;
        }
        return "/" + String.join("/", names);
    }

    // ----------------------------------------------------------------
    // organizations file

    /**
     * A reference lab's fhirId must be a FHIR id no other organization uses, not
     * repeated by another row of the file, and never a change of this laboratory's
     * own id; the preview says so instead of offering the row as new or updated.
     */
    private String fhirIdProblem(ParsedRow row, Map<String, ParsedRow> fhirIdsSeen) {
        String value = row.csv.has("fhirId") && row.csv.get("fhirId") != null ? row.csv.get("fhirId").trim() : "";
        if (value.isEmpty()) {
            return null;
        }
        UUID uuid = LocationsApi.parseFhirId(value);
        if (uuid == null) {
            return "fhirId '" + value + "' is not a FHIR id (a UUID such as 1e7a6c75-a668-4a91-84d7-dcc639bdda1f)";
        }
        if (row.matched != null && thisLaboratoryService.isThisLaboratory(row.matched)
                && !uuid.equals(row.matched.getFhirUuid())) {
            return "this laboratory's own FHIR id cannot be changed: other labs address referrals to it";
        }
        Organization other = organizationService.getOrganizationByFhirId(uuid.toString());
        if (other != null && (row.matched == null || !other.getId().equals(row.matched.getId()))) {
            return "fhirId '" + value + "' is already used by " + other.getOrganizationName();
        }
        ParsedRow earlier = fhirIdsSeen.putIfAbsent(uuid.toString(), row);
        if (earlier != null) {
            return "fhirId '" + value + "' is also on line " + earlier.csv.lineNumber();
        }
        return null;
    }

    /**
     * The reason a row was not written: the record's own field messages when the
     * save refused it, otherwise the deepest message in the failure.
     */
    static String rejectReason(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof LocationsValidationException validation && !validation.getFieldErrors().isEmpty()) {
                return String.join("; ", validation.getFieldErrors().values());
            }
        }
        return CsvLoadSummary.reason(failure);
    }

    /** One parsed and resolved organizations row, before the match. */
    private static final class ParsedRow {
        CsvRow csv;
        List<OrganizationType> types = new ArrayList<>();
        String kind;
        String name;
        String code;
        Map<String, String> identifiers = new LinkedHashMap<>();
        Organization parent;
        ParsedRow pendingParent;
        String pendingArea;
        String parentText;
        String reject;
        Organization matched;
        String outcome;
        List<FieldChange> diffs = List.of();
        List<Candidate> candidates = List.of();
        Candidate pair;
        Organization pairOrganization;
        String createdId;
        String supervisorText;
        Organization supervisor;
        ParsedRow pendingSupervisor;
        List<String> warnings = new ArrayList<>();
    }

    private final class Catalogue {
        final Map<String, OrganizationType> typesByName = new HashMap<>();
        final List<Organization> all;
        final Map<String, Organization> byId = new HashMap<>();
        final Map<String, List<Organization>> byLabelValue = new HashMap<>();
        final Map<String, List<Organization>> byKindName = new HashMap<>();
        final Map<String, NameWords> nameWords = new HashMap<>();
        final Map<Integer, List<String>> formerNames;
        final Map<String, List<Organization>> byFormerName = new HashMap<>();
        final Set<String> closed;
        private Map<String, List<RenameCandidate>> renameCandidates;

        Catalogue() {
            for (OrganizationType type : organizationTypeService.getAllOrganizationTypes()) {
                typesByName.put(norm(type.getName()), type);
            }
            all = organizationService.getAllWithTypes();
            for (Organization organization : all) {
                byId.put(organization.getId(), organization);
                byKindName.computeIfAbsent(
                        LocationsServiceImpl.kindOf(organization) + "|" + norm(organization.getOrganizationName()),
                        k -> new ArrayList<>()).add(organization);
            }
            List<Integer> ids = all.stream().map(Organization::getId).filter(id -> id.matches("\\d+"))
                    .map(Integer::valueOf).collect(Collectors.toList());
            for (OrganizationIdentifier identifier : identifierService.getForOrganizations(ids)) {
                Organization owner = byId.get(String.valueOf(identifier.getOrganizationId()));
                if (owner != null) {
                    byLabelValue.computeIfAbsent(norm(identifier.getLabel()) + "|" + norm(identifier.getValue()),
                            k -> new ArrayList<>()).add(owner);
                }
            }
            for (Organization organization : all) {
                if (!GenericValidator.isBlankOrNull(organization.getCode())) {
                    List<Organization> owners = byLabelValue.computeIfAbsent(
                            norm(OrganizationIdentifier.CODE_LABEL) + "|" + norm(organization.getCode()),
                            k -> new ArrayList<>());
                    if (!owners.contains(organization)) {
                        owners.add(organization);
                    }
                }
            }
            formerNames = changeService.formerNames();
            for (Organization organization : all) {
                Integer numericId = organization.getId().matches("\\d+") ? Integer.valueOf(organization.getId()) : null;
                for (String former : formerNames.getOrDefault(numericId, List.of())) {
                    List<Organization> owners = byFormerName.computeIfAbsent(norm(former), k -> new ArrayList<>());
                    if (!owners.contains(organization)) {
                        owners.add(organization);
                    }
                }
            }
            closed = new HashSet<>();
        }

        OrganizationType type(String name) {
            return typesByName.get(norm(name));
        }

        /**
         * OGC-1805: the active records of a kind under a place, in catalogue order,
         * each with its name worked out once for the file rather than once for every
         * new row compared with it.
         */
        List<RenameCandidate> renameCandidates(String kind, String parentId) {
            if (renameCandidates == null) {
                renameCandidates = new HashMap<>();
                for (Organization organization : all) {
                    if (!"Y".equals(organization.getIsActive())) {
                        continue;
                    }
                    Organization parent = realParent(organization);
                    String name = norm(organization.getOrganizationName());
                    renameCandidates
                            .computeIfAbsent(LocationsServiceImpl.kindOf(organization) + "|"
                                    + (parent == null ? "" : parent.getId()), k -> new ArrayList<>())
                            .add(new RenameCandidate(organization, name, nameWords.computeIfAbsent(name, NameWords::of),
                                    organization.getOrganizationTypes().stream().map(OrganizationType::getId)
                                            .collect(Collectors.toSet())));
                }
            }
            return renameCandidates.getOrDefault(kind + "|" + parentId, List.of());
        }

        List<Organization> byIdentifier(String label, String value) {
            return byLabelValue.getOrDefault(norm(label) + "|" + norm(value), List.of());
        }

        List<Organization> byName(String kind, String name) {
            List<Organization> found = new ArrayList<>(byKindName.getOrDefault(kind + "|" + norm(name), List.of()));
            for (Organization organization : byFormerName.getOrDefault(norm(name), List.of())) {
                if (kind.equals(LocationsServiceImpl.kindOf(organization)) && !found.contains(organization)) {
                    found.add(organization);
                }
            }
            String alias = aliasService.resolve(LocationsImportApi.ALIAS_TYPE, name);
            if (alias != null && byId.containsKey(alias) && !found.contains(byId.get(alias))) {
                found.add(byId.get(alias));
            }
            return found;
        }
    }

    static String norm(String text) {
        return text == null ? "" : text.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static Organization realParent(Organization organization) {
        Organization parent = organization.getOrganization();
        if (parent == null || parent.getId() == null || parent.getId().equals(organization.getId())) {
            return null;
        }
        return parent;
    }

    @Override
    public Plan loadOrganizations(List<CsvRow> rows, RowTransactionRunner transaction, CsvLoadSummary summary,
            String fileName, Options options) {
        Catalogue catalogue = new Catalogue();
        String actor = ImportRunContext.getRunId() == null ? "Import" : "Import run #" + ImportRunContext.getRunId();
        List<ParsedRow> parsed = new ArrayList<>();
        for (CsvRow row : rows) {
            parsed.add(parse(row, catalogue));
        }
        parsed.sort((a, b) -> Boolean.compare(LocationsApi.KIND_WARD.equals(a.kind),
                LocationsApi.KIND_WARD.equals(b.kind)));
        Map<String, ParsedRow> pendingByCode = new HashMap<>();
        Map<String, ParsedRow> pendingByName = new HashMap<>();
        Set<String> matchedIds = new HashSet<>();
        Set<String> wardParents = new LinkedHashSet<>();
        Set<String> typeNames = new LinkedHashSet<>();
        Map<String, ParsedRow> identifiersSeen = new HashMap<>();
        Map<String, ParsedRow> fhirIdsSeen = new HashMap<>();

        for (ParsedRow row : parsed) {
            if (row.reject != null) {
                continue;
            }
            resolveParent(row, catalogue, pendingByCode, pendingByName);
            if (row.reject != null) {
                continue;
            }
            match(row, catalogue, options, matchedIds);
            if (row.types.isEmpty() && LocationsImportApi.OUTCOME_NEW.equals(row.outcome)) {
                row.reject = "missing type, which a new record needs";
                continue;
            }
            String repeated = repeatedIdentifier(row, identifiersSeen);
            if (repeated == null) {
                repeated = fhirIdProblem(row, fhirIdsSeen);
            }
            if (repeated != null) {
                row.reject = repeated;
                row.matched = null;
                continue;
            }
            if (row.matched != null) {
                matchedIds.add(row.matched.getId());
            } else if (LocationsImportApi.OUTCOME_NEW.equals(row.outcome)) {
                if (!GenericValidator.isBlankOrNull(row.code)) {
                    pendingByCode.put(norm(row.code), row);
                }
                pendingByName.put(row.kind + "|" + norm(row.name), row);
            }
            if (LocationsApi.KIND_WARD.equals(row.kind) && row.parent != null) {
                wardParents.add(row.parent.getId());
            }
        }
        typeNames.addAll(scopeTypes(parsed));
        for (ParsedRow row : parsed) {
            if (row.reject == null && LocationsImportApi.OUTCOME_NEW.equals(row.outcome)) {
                checkRename(row, catalogue, options, matchedIds);
                requireServiceTypeOfNewWard(row);
            }
        }
        for (ParsedRow row : parsed) {
            checkAsSaved(row);
        }
        List<ParsedRow> inFileOrder = new ArrayList<>(parsed);
        inFileOrder.sort((a, b) -> Integer.compare(a.csv.lineNumber(), b.csv.lineNumber()));
        resolveSupervisors(inFileOrder, catalogue, pendingByCode, pendingByName);
        List<Deactivation> deactivations = options.replace()
                ? replaceDeactivations(parsed, catalogue, matchedIds, wardParents, typeNames)
                : List.of();

        boolean apply = !transaction.isDryRun();
        if (apply) {
            LocationsImportContext.writingRows(() -> {
                writeRows(parsed, transaction, options, actor);
                linkSupervisors(inFileOrder, transaction, actor);
                rememberDecisions(parsed, options, transaction);
                return null;
            });
            LocationsServiceImpl.refreshDisplayLists();
        }
        List<PlanRow> planRows = new ArrayList<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (ParsedRow row : inFileOrder) {
            String outcome = row.reject != null ? LocationsImportApi.OUTCOME_REJECTED : row.outcome;
            counts.merge(outcome, 1, Integer::sum);
            List<String> warnings = row.reject != null ? List.of() : row.warnings;
            if (!warnings.isEmpty()) {
                counts.merge(LocationsImportApi.COUNT_SUPERVISING_FACILITY_SKIPPED, 1, Integer::sum);
            }
            recordSummary(summary, row, outcome, fileName);
            for (String warning : warnings) {
                summary.valueSkipped(SUPERVISING, LocationsImportServiceImpl.class.getSimpleName(),
                        row.csv.lineNumber(), warning);
            }
            planRows.add(new PlanRow(fileName, row.csv.lineNumber(), outcome,
                    row.types.stream().map(OrganizationType::getName).collect(Collectors.joining(";")), row.code,
                    row.name, row.parentText, row.reject, row.diffs, row.candidates, row.pair,
                    row.matched != null && LocationsApi.SOURCE_REGISTRY.equals(row.matched.getSource()),
                    row.matched == null ? row.createdId : row.matched.getId(), List.copyOf(warnings)));
        }
        if (apply && !deactivations.isEmpty()) {
            List<String> ids = deactivations.stream().map(Deactivation::id).collect(Collectors.toList());
            transaction.run(() -> {
                locationsService.setActive(new ActiveRequest(ids, false, false), actorUser(), actor);
                return null;
            });
        }
        counts.put("deactivated", deactivations.size());
        return new Plan(ImportRunContext.getRunId(), options.mode(), scope(options, typeNames, wardParents, catalogue),
                counts, planRows, deactivations, 0, List.of(), ignoredColumns(rows));
    }

    private void writeRows(List<ParsedRow> parsed, RowTransactionRunner transaction, Options options, String actor) {
        for (ParsedRow row : parsed) {
            if (!written(row)) {
                continue;
            }
            try {
                transaction.run(() -> {
                    write(row, options, actor);
                    return null;
                });
            } catch (RuntimeException e) {
                row.reject = rejectReason(e);
                row.outcome = LocationsImportApi.OUTCOME_REJECTED;
            }
        }
    }

    private static String actorUser() {
        return "1";
    }

    private static void recordSummary(CsvLoadSummary summary, ParsedRow row, String outcome, String fileName) {
        int line = row.csv.lineNumber();
        switch (outcome) {
        case LocationsImportApi.OUTCOME_NEW:
            summary.record(LoadedRow.created(row.name), LocationsImportServiceImpl.class.getSimpleName(), line);
            break;
        case LocationsImportApi.OUTCOME_UPDATED:
        case LocationsImportApi.OUTCOME_REACTIVATED:
            summary.record(LoadedRow.updated(row.name), LocationsImportServiceImpl.class.getSimpleName(), line);
            break;
        case LocationsImportApi.OUTCOME_UNCHANGED:
            break;
        default:
            summary.skipped(LocationsImportServiceImpl.class.getSimpleName(), line,
                    row.reject != null ? row.reject : outcome);
        }
    }

    private ParsedRow parse(CsvRow csv, Catalogue catalogue) {
        ParsedRow row = new ParsedRow();
        row.csv = csv;
        row.name = csv.get("name") == null ? "" : csv.get("name").trim();
        row.code = csv.has("code") ? csv.get("code").trim() : "";
        String typeText = csv.get("type") == null ? "" : csv.get("type").trim();
        if (row.name.isEmpty()) {
            row.reject = "missing name";
            return row;
        }
        boolean level = false;
        boolean dept = false;
        boolean site = false;
        for (String typeName : typeText.split(";")) {
            if (typeName.trim().isEmpty()) {
                continue;
            }
            OrganizationType type = catalogue.type(typeName);
            if (type == null) {
                row.reject = "unknown organization type '" + typeName.trim() + "'";
                return row;
            }
            if (type.getHierarchyLevel() != null && type.getHierarchyLevel() > 0) {
                level = true;
            }
            dept |= LocationsServiceImpl.DEPT_TYPE.equalsIgnoreCase(type.getName().trim());
            site |= LocationsServiceImpl.SITE_TYPE.equalsIgnoreCase(type.getName().trim());
            row.types.add(type);
        }
        if (level) {
            row.reject = "Geographic areas are imported with the geographic levels and areas files";
            return row;
        }
        if ((site && (dept || row.types.size() > 1)) || (dept && row.types.size() > 1)) {
            row.reject = "a sampling site or ward / dept cannot carry another type";
            return row;
        }
        row.kind = dept ? LocationsApi.KIND_WARD : site ? LocationsApi.KIND_SITE : LocationsApi.KIND_FACILITY;
        if (!row.code.isEmpty()) {
            row.identifiers.put(OrganizationIdentifier.CODE_LABEL, row.code);
        }
        for (String column : csv.columns().keySet()) {
            if (column.startsWith(IDENTIFIER_PREFIX)) {
                String label = csv.header(column).substring(IDENTIFIER_PREFIX.length()).trim();
                String value = csv.get(column);
                if (!label.isEmpty() && value != null && !value.trim().isEmpty()) {
                    row.identifiers.putIfAbsent(label, value.trim());
                }
            }
        }
        Set<String> seenLabels = new HashSet<>();
        for (String label : row.identifiers.keySet()) {
            if (!seenLabels.add(norm(label))) {
                row.reject = "identifier label '" + label + "' appears twice";
                return row;
            }
        }
        for (String field : List.of("gpsLatitude", "gpsLongitude")) {
            String value = csv.has(field) ? csv.get(field).trim() : "";
            if (!value.isEmpty()) {
                try {
                    BigDecimal number = new BigDecimal(value);
                    boolean latitude = "gpsLatitude".equals(field);
                    if (number.abs().compareTo(BigDecimal.valueOf(latitude ? 90 : 180)) > 0) {
                        row.reject = field + " '" + value + "' is outside decimal degrees";
                        return row;
                    }
                } catch (NumberFormatException e) {
                    row.reject = field + " '" + value + "' is not decimal degrees";
                    return row;
                }
            }
        }
        if (LocationsApi.KIND_WARD.equals(row.kind)) {
            String service = csv.has("serviceType") ? csv.get("serviceType").trim() : "";
            if (!service.isEmpty() && WardServiceType.parse(service) == null) {
                row.reject = "unknown service type '" + service + "'";
                return row;
            }
        }
        return row;
    }

    /** A row the apply writes: not rejected, and neither waiting nor unchanged. */
    private static boolean written(ParsedRow row) {
        return row.reject == null && !LocationsImportApi.OUTCOME_DECISION.equals(row.outcome)
                && !LocationsImportApi.OUTCOME_RENAME.equals(row.outcome)
                && !LocationsImportApi.OUTCOME_SKIPPED.equals(row.outcome)
                && !LocationsImportApi.OUTCOME_UNCHANGED.equals(row.outcome);
    }

    /**
     * Runs the save's own checks on a row the apply writes, so the preview rejects
     * the row the apply would reject, with the same reason. A ward under a facility
     * of the same file is checked without that facility, which does not exist yet,
     * and is rejected with it when the facility is.
     */
    private void checkAsSaved(ParsedRow row) {
        if (!written(row)) {
            return;
        }
        if (row.pendingParent != null && row.pendingParent.reject != null) {
            row.reject = "parent '" + row.parentText + "' was not created";
            return;
        }
        Map<String, String> errors = LocationsApi.KIND_WARD.equals(row.kind)
                ? locationsService.checkWard(row.parent == null ? null : row.parent.getId(), wardRequest(row))
                : locationsService.check(saveRequest(row, row.parent));
        if (!errors.isEmpty()) {
            row.reject = String.join("; ", errors.values());
        }
    }

    /**
     * A new ward / dept is saved only with a service type, so a new one without it
     * is rejected here, in the preview, as the apply would reject it. A matched
     * ward keeps its stored service type when the cell is blank.
     */
    private static void requireServiceTypeOfNewWard(ParsedRow row) {
        if (row.reject == null && LocationsApi.KIND_WARD.equals(row.kind)
                && LocationsImportApi.OUTCOME_NEW.equals(row.outcome)
                && (!row.csv.has("serviceType") || row.csv.get("serviceType").trim().isEmpty())) {
            row.reject = "a new ward / dept needs its serviceType";
        }
    }

    private void resolveParent(ParsedRow row, Catalogue catalogue, Map<String, ParsedRow> pendingByCode,
            Map<String, ParsedRow> pendingByName) {
        CsvRow csv = row.csv;
        String parentCode = csv.has("parentCode") ? csv.get("parentCode").trim() : "";
        String parentName = csv.has("parentName") ? csv.get("parentName").trim() : "";
        String parentType = csv.has("parentType") ? csv.get("parentType").trim() : "";
        row.parentText = !parentCode.isEmpty() ? parentCode : parentName;
        boolean ward = LocationsApi.KIND_WARD.equals(row.kind);
        if (parentCode.isEmpty() && parentName.isEmpty()) {
            if (ward) {
                row.reject = "a ward / dept needs its organization (parentCode or parentName)";
            }
            return;
        }
        String wantedKind = ward ? LocationsApi.KIND_FACILITY : LocationsApi.KIND_AREA;
        Organization parent = null;
        if (!parentCode.isEmpty()) {
            for (Organization candidate : catalogue.byIdentifier(OrganizationIdentifier.CODE_LABEL, parentCode)) {
                if (wantedKind.equals(LocationsServiceImpl.kindOf(candidate))) {
                    parent = candidate;
                    break;
                }
            }
            if (parent == null && pendingByCode.containsKey(norm(parentCode))
                    && wantedKind.equals(pendingByCode.get(norm(parentCode)).kind)) {
                row.pendingParent = pendingByCode.get(norm(parentCode));
                return;
            }
            if (parent == null && !ward && LocationsImportContext.pendingAreas().byCode(parentCode) != null) {
                row.pendingArea = LocationsImportContext.pendingAreas().byCode(parentCode);
                return;
            }
        }
        if (parent == null && !parentName.isEmpty()) {
            for (Organization candidate : catalogue.byName(wantedKind, parentName)) {
                boolean typeOk = parentType.isEmpty() || candidate.getOrganizationTypes().stream()
                        .anyMatch(type -> norm(type.getName()).equals(norm(parentType)));
                if (typeOk) {
                    parent = candidate;
                    break;
                }
            }
            if (parent == null && pendingByName.containsKey(wantedKind + "|" + norm(parentName))) {
                row.pendingParent = pendingByName.get(wantedKind + "|" + norm(parentName));
                return;
            }
            if (parent == null && !ward && LocationsImportContext.pendingAreas().byName(parentName) != null) {
                row.pendingArea = LocationsImportContext.pendingAreas().byName(parentName);
                return;
            }
        }
        if (parent == null) {
            row.reject = "parent '" + row.parentText + "' not found";
            return;
        }
        row.parent = parent;
    }

    private static boolean loads(String outcome) {
        return LocationsImportApi.OUTCOME_NEW.equals(outcome) || LocationsImportApi.OUTCOME_UPDATED.equals(outcome)
                || LocationsImportApi.OUTCOME_UNCHANGED.equals(outcome)
                || LocationsImportApi.OUTCOME_REACTIVATED.equals(outcome);
    }

    /**
     * OGC-1753: whether a supervising facility value that names no facility names
     * an area, a ward or a sampling site instead, stored or added by this file, by
     * code or by name.
     */
    private static boolean namesAnotherKind(String text, Catalogue catalogue, Map<String, ParsedRow> pendingByCode,
            Map<String, ParsedRow> pendingByName) {
        ParsedRow pendingCode = pendingByCode.get(norm(text));
        if (!catalogue.byIdentifier(OrganizationIdentifier.CODE_LABEL, text).isEmpty()
                || (pendingCode != null && !LocationsApi.KIND_FACILITY.equals(pendingCode.kind))) {
            return true;
        }
        for (String kind : List.of(LocationsApi.KIND_AREA, LocationsApi.KIND_WARD, LocationsApi.KIND_SITE)) {
            if (!catalogue.byName(kind, text).isEmpty() || pendingByName.containsKey(kind + "|" + norm(text))) {
                return true;
            }
        }
        return false;
    }

    private static boolean rowSaysInactive(ParsedRow row) {
        return row.csv.has("active") && "N".equalsIgnoreCase(row.csv.get("active").trim());
    }

    /**
     * OGC-1753: whether a stored facility is active once this file is applied: the
     * row that matches it, if any, may deactivate or reactivate it.
     */
    private static boolean activeAfterFile(Organization stored, ParsedRow row) {
        if (row != null && rowSaysInactive(row)) {
            return false;
        }
        if (row != null && LocationsImportApi.OUTCOME_REACTIVATED.equals(row.outcome)) {
            return true;
        }
        return "Y".equals(stored.getIsActive());
    }

    private static List<Organization> facilities(List<Organization> candidates) {
        return candidates.stream()
                .filter(candidate -> LocationsApi.KIND_FACILITY.equals(LocationsServiceImpl.kindOf(candidate)))
                .distinct().collect(Collectors.toList());
    }

    private static ParsedRow pendingFacility(ParsedRow row) {
        return row != null && row.reject == null && LocationsApi.KIND_FACILITY.equals(row.kind) ? row : null;
    }

    private static String linkKey(ParsedRow row) {
        return row.matched != null ? "id:" + row.matched.getId() : "row:" + row.csv.lineNumber();
    }

    private static boolean closesCycle(Map<String, String> links, String from, String to) {
        Set<String> seen = new HashSet<>();
        String current = to;
        while (current != null && seen.add(current)) {
            if (current.equals(from)) {
                return true;
            }
            current = links.get(current);
        }
        return false;
    }

    /**
     * OGC-1753: finds each facility row's supervising facility, by code and then by
     * name, among the stored facilities and the rows of this file (which may come
     * later in it), and plans the links in file order over the stored ones. A value
     * that cannot be used (on a row that is not a facility, not found, naming an
     * area, ward or sampling site, naming more than one facility, stored or new, an
     * inactive facility, the facility itself, a link that would close a cycle) is
     * left out with a warning on its row, which still loads. A blank cell keeps the
     * stored link, and so does a value that resolves to it or, when it names more
     * than one facility, takes it in: the record form, too, refuses only a changed
     * link.
     */
    private void resolveSupervisors(List<ParsedRow> inFileOrder, Catalogue catalogue,
            Map<String, ParsedRow> pendingByCode, Map<String, ParsedRow> pendingByName) {
        Map<String, List<ParsedRow>> newByName = new HashMap<>();
        for (ParsedRow row : inFileOrder) {
            if (pendingFacility(row) != null && row.matched == null
                    && LocationsImportApi.OUTCOME_NEW.equals(row.outcome)) {
                newByName.computeIfAbsent(norm(row.name), name -> new ArrayList<>()).add(row);
            }
        }
        Map<String, ParsedRow> loadingByMatchedId = new HashMap<>();
        for (ParsedRow row : inFileOrder) {
            if (row.matched != null && row.reject == null && loads(row.outcome)) {
                loadingByMatchedId.put(row.matched.getId(), row);
            }
        }
        Map<String, String> links = new HashMap<>();
        for (Organization organization : catalogue.all) {
            if (!GenericValidator.isBlankOrNull(organization.getSupervisingOrganizationId())) {
                links.put("id:" + organization.getId(), "id:" + organization.getSupervisingOrganizationId().trim());
            }
        }
        for (ParsedRow row : inFileOrder) {
            String text = row.csv.has(SUPERVISING) && row.csv.get(SUPERVISING) != null ? row.csv.get(SUPERVISING).trim()
                    : "";
            if (text.isEmpty() || row.reject != null || !loads(row.outcome)) {
                continue;
            }
            row.supervisorText = text;
            if (!LocationsApi.KIND_FACILITY.equals(row.kind)) {
                row.warnings.add("only a facility has a supervising facility, so '" + text + "' is left out");
                continue;
            }
            String stored = row.matched == null
                    || GenericValidator.isBlankOrNull(row.matched.getSupervisingOrganizationId()) ? null
                            : row.matched.getSupervisingOrganizationId().trim();
            Organization supervisor = null;
            ParsedRow pending = null;
            List<Organization> byCode = facilities(catalogue.byIdentifier(OrganizationIdentifier.CODE_LABEL, text));
            List<Organization> byName = List.of();
            int named = 0;
            if (byCode.size() == 1) {
                supervisor = byCode.get(0);
            } else if (byCode.isEmpty()) {
                pending = pendingFacility(pendingByCode.get(norm(text)));
                if (pending == null) {
                    byName = facilities(catalogue.byName(LocationsApi.KIND_FACILITY, text));
                    List<ParsedRow> newNamed = newByName.getOrDefault(norm(text), List.of());
                    named = byName.size() + newNamed.size();
                    if (named == 1) {
                        supervisor = byName.isEmpty() ? null : byName.get(0);
                        pending = newNamed.isEmpty() ? null : newNamed.get(0);
                    }
                }
            }
            if (byCode.size() > 1 || named > 1) {
                if (stored != null && (byCode.stream().anyMatch(candidate -> stored.equals(candidate.getId()))
                        || byName.stream().anyMatch(candidate -> stored.equals(candidate.getId())))) {
                    continue;
                }
                row.warnings.add("supervising facility '" + text
                        + "' names more than one facility, so the facility loads without it");
                continue;
            }
            if (supervisor == null && pending == null) {
                row.warnings.add("supervising facility '" + text
                        + (namesAnotherKind(text, catalogue, pendingByCode, pendingByName)
                                ? "' must be a facility, not a geographic area, ward / dept or sampling site,"
                                        + " so the facility loads without it"
                                : "' not found, so the facility loads without it"));
                continue;
            }
            String self = linkKey(row);
            String target = supervisor != null ? "id:" + supervisor.getId() : linkKey(pending);
            if (self.equals(target)) {
                row.warnings.add("a facility cannot supervise itself, so '" + text + "' is left out");
                continue;
            }
            boolean keepsStored = supervisor != null && supervisor.getId().equals(stored);
            if (!keepsStored
                    && (supervisor != null ? !activeAfterFile(supervisor, loadingByMatchedId.get(supervisor.getId()))
                            : rowSaysInactive(pending))) {
                row.warnings.add("supervising facility '" + text + "' is inactive, so the facility loads without it");
                continue;
            }
            if (closesCycle(links, self, target)) {
                row.warnings.add("'" + text + "' is already supervised, directly or not, by " + row.name
                        + ", so the link would close a cycle and is left out");
                continue;
            }
            links.put(self, target);
            if (row.matched != null) {
                if (keepsStored) {
                    continue;
                }
                Organization storedSupervisor = stored == null ? null : catalogue.byId.get(stored);
                row.diffs = append(row.diffs,
                        new FieldChange(SUPERVISING,
                                storedSupervisor == null ? null : storedSupervisor.getOrganizationName(),
                                supervisor != null ? supervisor.getOrganizationName() : pending.name));
                if (LocationsImportApi.OUTCOME_UNCHANGED.equals(row.outcome)) {
                    row.outcome = LocationsImportApi.OUTCOME_UPDATED;
                }
            }
            row.supervisor = supervisor;
            row.pendingSupervisor = pending;
        }
    }

    /**
     * OGC-1753: once every row is written, links each loaded facility to its
     * supervising facility, a row of this file included. A link the save refuses is
     * left out with a warning; the facility stays loaded.
     */
    private void linkSupervisors(List<ParsedRow> inFileOrder, RowTransactionRunner transaction, String actor) {
        for (ParsedRow row : inFileOrder) {
            if (row.reject != null || (row.supervisor == null && row.pendingSupervisor == null)) {
                continue;
            }
            String targetId = row.matched != null ? row.matched.getId() : row.createdId;
            if (targetId == null) {
                continue;
            }
            ParsedRow pending = row.pendingSupervisor;
            String supervisorId = row.supervisor != null ? row.supervisor.getId()
                    : pending.reject == null ? pending.createdId : null;
            if (supervisorId == null) {
                row.warnings.add("supervising facility '" + row.supervisorText
                        + "' was not loaded, so the facility loads without it");
                continue;
            }
            try {
                transaction.run(() -> {
                    locationsService.setSupervisingFacility(targetId, supervisorId, actorUser(), actor);
                    return null;
                });
            } catch (RuntimeException e) {
                row.warnings.add("supervising facility '" + row.supervisorText + "' was left out: " + rejectReason(e));
            }
        }
    }

    private void match(ParsedRow row, Catalogue catalogue, Options options, Set<String> matchedIds) {
        Decision decision = options.decisionFor(row.csv.lineNumber());
        if (decision != null) {
            if (LocationsImportApi.CHOICE_SKIP.equals(decision.choice())) {
                row.outcome = LocationsImportApi.OUTCOME_SKIPPED;
                return;
            }
            if (LocationsImportApi.CHOICE_NEW.equals(decision.choice())) {
                row.outcome = LocationsImportApi.OUTCOME_NEW;
                return;
            }
            if (decision.choice() != null && decision.choice().startsWith(LocationsImportApi.CHOICE_USE)) {
                Organization chosen = catalogue.byId
                        .get(decision.choice().substring(LocationsImportApi.CHOICE_USE.length()));
                if (chosen != null) {
                    settleMatch(row, chosen, options);
                    return;
                }
            }
        }
        Set<Organization> byIdentifier = new LinkedHashSet<>();
        for (Map.Entry<String, String> identifier : row.identifiers.entrySet()) {
            for (Organization candidate : catalogue.byIdentifier(identifier.getKey(), identifier.getValue())) {
                if (row.kind.equals(LocationsServiceImpl.kindOf(candidate))) {
                    byIdentifier.add(candidate);
                }
            }
        }
        if (byIdentifier.size() == 1) {
            settleMatch(row, byIdentifier.iterator().next(), options);
            return;
        }
        if (byIdentifier.size() > 1) {
            decisionNeeded(row, new ArrayList<>(byIdentifier), catalogue);
            return;
        }
        String alias = aliasService.resolve(LocationsImportApi.ALIAS_TYPE, row.name);
        Organization remembered = alias == null ? null : catalogue.byId.get(alias);
        if (remembered != null && row.kind.equals(LocationsServiceImpl.kindOf(remembered))) {
            settleMatch(row, remembered, options);
            return;
        }
        List<Organization> byName = catalogue.byName(row.kind, row.name).stream().filter(candidate -> {
            if (LocationsApi.KIND_WARD.equals(row.kind)) {
                Organization parent = realParent(candidate);
                return row.parent != null && parent != null && parent.getId().equals(row.parent.getId());
            }
            return sharesAType(candidate, row);
        }).filter(candidate -> !matchedIds.contains(candidate.getId())).collect(Collectors.toList());
        if (byName.size() == 1) {
            settleMatch(row, byName.get(0), options);
        } else if (byName.size() > 1) {
            decisionNeeded(row, byName, catalogue);
        } else {
            row.outcome = LocationsImportApi.OUTCOME_NEW;
        }
    }

    /**
     * A row with a blank type keeps the stored record's types, so it shares a type
     * with any record of its kind.
     */
    private static boolean sharesAType(Organization candidate, ParsedRow row) {
        if (row.types.isEmpty()) {
            return true;
        }
        Set<String> wanted = row.types.stream().map(OrganizationType::getId).collect(Collectors.toSet());
        return candidate.getOrganizationTypes().stream().anyMatch(type -> wanted.contains(type.getId()));
    }

    private void decisionNeeded(ParsedRow row, List<Organization> candidates, Catalogue catalogue) {
        row.outcome = LocationsImportApi.OUTCOME_DECISION;
        row.candidates = candidates.stream().map(this::candidate).collect(Collectors.toList());
    }

    private Candidate candidate(Organization organization) {
        Organization parent = realParent(organization);
        Usage usage = locationsService.usageFor(List.of(organization)).getOrDefault(organization.getId(),
                new Usage(0, 0));
        return new Candidate(organization.getId(), organization.getOrganizationName(), organization.getCode(),
                parent == null ? null : parent.getOrganizationName(), "Y".equals(organization.getIsActive()),
                usage.total());
    }

    private void settleMatch(ParsedRow row, Organization matched, Options options) {
        row.matched = matched;
        row.diffs = diffs(row, matched);
        boolean inactive = !"Y".equals(matched.getIsActive());
        boolean rowSaysInactive = rowSaysInactive(row);
        if (rowSaysInactive && !inactive) {
            row.diffs = append(row.diffs, new FieldChange("active", "Y", "N"));
            row.outcome = LocationsImportApi.OUTCOME_UPDATED;
        } else if (inactive && !rowSaysInactive && options.replace()) {
            row.diffs = append(row.diffs, new FieldChange("active", "N", "Y"));
            row.outcome = LocationsImportApi.OUTCOME_REACTIVATED;
        } else {
            row.outcome = row.diffs.isEmpty() ? LocationsImportApi.OUTCOME_UNCHANGED
                    : LocationsImportApi.OUTCOME_UPDATED;
        }
    }

    private static List<FieldChange> append(List<FieldChange> changes, FieldChange change) {
        List<FieldChange> out = new ArrayList<>(changes);
        out.add(change);
        return out;
    }

    /**
     * Offers a new row whose name is close to a stored record's as a possible
     * rename. A row answered "Add as new" is left new: the preview asked about it
     * as an ambiguous match, never as a rename, so Apply follows that answer
     * (OGC-1805).
     */
    private void checkRename(ParsedRow row, Catalogue catalogue, Options options, Set<String> matchedIds) {
        String rename = options.renameFor(row.csv.lineNumber());
        Decision decision = options.decisionFor(row.csv.lineNumber());
        if (LocationsImportApi.RENAME_DIFFERENT.equals(rename)
                || decision != null && LocationsImportApi.CHOICE_NEW.equals(decision.choice())) {
            return;
        }
        String wanted = norm(row.name);
        NameWords wantedWords = catalogue.nameWords.computeIfAbsent(wanted, NameWords::of);
        String rowParentId = row.parent != null ? row.parent.getId() : row.pendingArea != null ? "pending" : "";
        boolean anyType = row.types.isEmpty() || LocationsApi.KIND_WARD.equals(row.kind)
                || LocationsApi.KIND_SITE.equals(row.kind);
        Set<String> wantedTypes = row.types.stream().map(OrganizationType::getId).collect(Collectors.toSet());
        Organization best = null;
        double bestScore = 0;
        for (RenameCandidate candidate : catalogue.renameCandidates(row.kind, rowParentId)) {
            if (matchedIds.contains(candidate.organization().getId())
                    || (!anyType && candidate.typeIds().stream().noneMatch(wantedTypes::contains))
                    || candidate.name().equals(wanted)) {
                continue;
            }
            double score = renameScore(wanted, wantedWords, candidate.name(), candidate.words());
            if (score > bestScore) {
                best = candidate.organization();
                bestScore = score;
            }
        }
        if (best == null) {
            return;
        }
        if (LocationsImportApi.RENAME_SAME.equals(rename)) {
            settleMatch(row, best, options);
            matchedIds.add(best.getId());
            return;
        }
        row.outcome = LocationsImportApi.OUTCOME_RENAME;
        row.pair = candidate(best);
        row.pairOrganization = best;
    }

    /** Words that name what a place is rather than which place it is. */
    private static final Set<String> GENERIC_NAME_WORDS = Set.of("health", "centre", "center", "clinic", "hospital",
            "laboratory", "lab", "hc", "aid", "post", "sub", "district", "provincial", "general", "medical", "the",
            "of", "and", "de", "du", "des", "la", "le", "sante", "santé", "poste", "dispensary", "dispensaire",
            "centro", "salud", "hôpital", "hopital", "clinique");

    /** A stored record a new row may rename, with its normalized name and words. */
    private record RenameCandidate(Organization organization, String name, NameWords words, Set<String> typeIds) {
    }

    /** A name's words, split into the distinctive ones and the generic ones. */
    record NameWords(Set<String> distinctive, Set<String> generic) {
        static NameWords of(String name) {
            Set<String> distinctive = new HashSet<>();
            Set<String> generic = new HashSet<>();
            for (String word : name.replaceAll("[^\\p{L}\\p{N} ]", " ").split("\\s+")) {
                if (!word.isEmpty()) {
                    (GENERIC_NAME_WORDS.contains(word) ? generic : distinctive).add(word);
                }
            }
            return new NameWords(distinctive, generic);
        }
    }

    /**
     * How likely {@code a} is a renamed {@code b}, from 0 (not at all) to 1: the
     * same distinctive words (what is left once words like "Health Centre" are set
     * aside), one name's distinctive words all in the other's with the same generic
     * words ("Tokarara Clinic", "Tokarara Urban Clinic"), or nearly the same
     * spelling of the whole name. Sharing only generic words, as "Gerehu Health
     * Centre" and "Kaugere Health Centre" do, or only a place name, as "Kila Aid
     * Post" and "Walk-in Clinic Kila" do, is not a rename (FR-F12).
     */
    static double renameScore(String a, NameWords wordsA, String b, NameWords wordsB) {
        int longer = Math.max(1, Math.max(a.length(), b.length()));
        double spelling = 0;
        if ((double) Math.abs(a.length() - b.length()) / longer <= 0.15) {
            int limit = (int) Math.ceil(0.15 * longer) + 1;
            int distance = levenshtein(a, b, limit);
            spelling = distance > limit ? 0 : 1 - (double) distance / longer;
        }
        Set<String> distinctiveA = wordsA.distinctive();
        Set<String> distinctiveB = wordsB.distinctive();
        if (!distinctiveA.isEmpty() && distinctiveA.equals(distinctiveB)) {
            return Math.max(spelling, 0.9);
        }
        if (!distinctiveA.isEmpty() && !distinctiveB.isEmpty() && wordsA.generic().equals(wordsB.generic())
                && (distinctiveA.containsAll(distinctiveB) || distinctiveB.containsAll(distinctiveA))) {
            return Math.max(spelling, 0.86);
        }
        return spelling >= 0.85 ? spelling : 0;
    }

    /**
     * The edit distance between two names when it is at most {@code limit}, else
     * {@code limit + 1}. Only the cells within {@code limit} of the diagonal can
     * stay at or under it, so only those are worked out, and the work stops once a
     * whole row is over it (OGC-1805: a preview compares each new row with every
     * stored record of its kind and place). A name further off than the limit
     * scores under the spelling threshold whatever its exact distance.
     */
    private static int levenshtein(String a, String b, int limit) {
        int over = limit + 1;
        if (Math.abs(a.length() - b.length()) > limit) {
            return over;
        }
        int[] previous = new int[b.length() + 1];
        int[] current = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            previous[j] = Math.min(j, over);
        }
        for (int i = 1; i <= a.length(); i++) {
            int from = Math.max(1, i - limit);
            int to = Math.min(b.length(), i + limit);
            current[0] = Math.min(i, over);
            if (from > 1) {
                current[from - 1] = over;
            }
            int rowLeast = from == 1 ? current[0] : over;
            for (int j = from; j <= to; j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                int cell = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost);
                current[j] = Math.min(cell, over);
                rowLeast = Math.min(rowLeast, current[j]);
            }
            if (to < b.length()) {
                current[to + 1] = over;
            }
            if (rowLeast > limit) {
                return over;
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[b.length()];
    }

    /**
     * FR-F7, FR-I3: an identifier names one record, so a label and value an earlier
     * row of the same kind gave rejects this row unless both rows name the same
     * existing record (two rows updating it). Returns the reason, or null.
     */
    private static String repeatedIdentifier(ParsedRow row, Map<String, ParsedRow> seen) {
        String reason = null;
        for (Map.Entry<String, String> identifier : row.identifiers.entrySet()) {
            String key = row.kind + "|" + norm(identifier.getKey()) + "|" + norm(identifier.getValue());
            ParsedRow earlier = seen.get(key);
            boolean sameRecord = earlier != null && earlier.matched != null && row.matched != null
                    && earlier.matched.getId().equals(row.matched.getId());
            if (earlier != null && !sameRecord) {
                reason = identifier.getKey() + " " + identifier.getValue() + " is also on line "
                        + earlier.csv.lineNumber();
                break;
            }
        }
        if (reason == null) {
            for (Map.Entry<String, String> identifier : row.identifiers.entrySet()) {
                seen.putIfAbsent(row.kind + "|" + norm(identifier.getKey()) + "|" + norm(identifier.getValue()), row);
            }
        }
        return reason;
    }

    /**
     * The types a Replace file is about: the fewest types that cover every
     * organization and sampling-site row, most common first. A referral-lab export
     * whose labs are also referring clinics is about referral labs, so the other
     * referring clinics stay out of its scope (AC12). A ward file is about its
     * wards' organizations, which {@code wardParents} carries.
     */
    private static Set<String> scopeTypes(List<ParsedRow> parsed) {
        Set<String> scope = new LinkedHashSet<>();
        List<Set<String>> uncovered = new ArrayList<>();
        for (ParsedRow row : parsed) {
            if (row.reject != null || row.kind == null) {
                continue;
            }
            Set<String> names = row.types.stream().map(OrganizationType::getName)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            if (LocationsApi.KIND_WARD.equals(row.kind)) {
                scope.addAll(names);
            } else if (!names.isEmpty()) {
                uncovered.add(names);
            }
        }
        while (!uncovered.isEmpty()) {
            Map<String, Integer> frequency = new TreeMap<>();
            uncovered.forEach(names -> names.forEach(name -> frequency.merge(name, 1, Integer::sum)));
            String chosen = frequency.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey)
                    .orElseThrow();
            scope.add(chosen);
            uncovered.removeIf(names -> names.contains(chosen));
        }
        return scope;
    }

    /** FR-M: the columns of the file the importer does not know, as typed. */
    private static List<String> ignoredColumns(List<CsvRow> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Set<String> known = Arrays.stream(BASE_COLUMNS).map(column -> column.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        CsvRow first = rows.get(0);
        return first.columns().entrySet().stream().sorted(Map.Entry.comparingByValue()).map(Map.Entry::getKey)
                .filter(column -> !known.contains(column) && !column.startsWith(IDENTIFIER_PREFIX)).map(first::header)
                .collect(Collectors.toList());
    }

    private List<Deactivation> replaceDeactivations(List<ParsedRow> parsed, Catalogue catalogue, Set<String> matchedIds,
            Set<String> wardParents, Set<String> typeNames) {
        Set<String> pendingPairs = parsed.stream().filter(row -> row.pairOrganization != null)
                .map(row -> row.pairOrganization.getId()).collect(Collectors.toSet());
        Set<String> kinds = parsed.stream().filter(row -> row.reject == null && row.kind != null).map(row -> row.kind)
                .collect(Collectors.toSet());
        Set<String> normalizedTypes = typeNames.stream().map(LocationsImportServiceImpl::norm)
                .collect(Collectors.toSet());
        List<Organization> targets = new ArrayList<>();
        for (Organization organization : catalogue.all) {
            String kind = LocationsServiceImpl.kindOf(organization);
            if (!"Y".equals(organization.getIsActive()) || matchedIds.contains(organization.getId())
                    || pendingPairs.contains(organization.getId())
                    || LocationsApi.SOURCE_REGISTRY.equals(organization.getSource())
                    || LocationsApi.KIND_AREA.equals(kind) || !kinds.contains(kind)) {
                continue;
            }
            if (LocationsApi.KIND_WARD.equals(kind)) {
                Organization parent = realParent(organization);
                if (parent == null || !wardParents.contains(parent.getId())) {
                    continue;
                }
            } else if (organization.getOrganizationTypes().stream()
                    .noneMatch(type -> normalizedTypes.contains(norm(type.getName())))) {
                continue;
            }
            targets.add(organization);
        }
        if (targets.isEmpty()) {
            return List.of();
        }
        Map<String, Usage> usage = locationsService.usageFor(targets);
        List<Deactivation> out = new ArrayList<>();
        for (Organization organization : targets) {
            Organization parent = realParent(organization);
            out.add(new Deactivation(organization.getId(), organization.getOrganizationName(), organization.getCode(),
                    parent == null ? null : parent.getOrganizationName(),
                    usage.getOrDefault(organization.getId(), new Usage(0, 0))));
        }
        return out;
    }

    private Scope scope(Options options, Set<String> typeNames, Set<String> wardParents, Catalogue catalogue) {
        if (!options.replace()) {
            return null;
        }
        List<String> parents = wardParents.stream().map(catalogue.byId::get).filter(Objects::nonNull)
                .map(Organization::getOrganizationName).collect(Collectors.toList());
        List<String> untouched = new ArrayList<>();
        for (OrganizationType type : organizationTypeService.getAllOrganizationTypes()) {
            boolean level = type.getHierarchyLevel() != null && type.getHierarchyLevel() > 0;
            if (!level && !typeNames.contains(type.getName())) {
                untouched.add(type.getName());
            }
        }
        String text = "This file has " + String.join(", ", typeNames) + " rows. "
                + (untouched.isEmpty() ? "" : String.join(", ", untouched) + " and geographic areas will not change. ")
                + (parents.isEmpty() ? "No wards / depts will be replaced. "
                        : "Wards / depts will only be replaced at " + String.join(", ", parents) + ". ")
                + "Registry records are never deactivated.";
        return new Scope(text, new ArrayList<>(typeNames), untouched, parents);
    }

    private List<FieldChange> diffs(ParsedRow row, Organization matched) {
        List<FieldChange> changes = new ArrayList<>();
        CsvRow csv = row.csv;
        Map<String, String> stored = storedValues(matched);
        for (String column : BASE_COLUMNS) {
            if ("type".equals(column) || "code".equals(column) || column.startsWith("parent") || "active".equals(column)
                    || SUPERVISING.equals(column) || !csv.has(column)) {
                continue;
            }
            String value = csv.get(column) == null ? "" : csv.get(column).trim();
            if (value.isEmpty()) {
                continue;
            }
            String current = stored.getOrDefault(column, "");
            if (!norm(current).equals(norm(value))) {
                changes.add(new FieldChange(column, current, value));
            }
        }
        if (row.parent != null) {
            Organization parent = realParent(matched);
            if (parent == null || !parent.getId().equals(row.parent.getId())) {
                changes.add(new FieldChange("location", parent == null ? null : parent.getOrganizationName(),
                        row.parent.getOrganizationName()));
            }
        } else if (row.pendingArea != null) {
            Organization parent = realParent(matched);
            changes.add(
                    new FieldChange("location", parent == null ? null : parent.getOrganizationName(), row.pendingArea));
        }
        for (Map.Entry<String, String> identifier : row.identifiers.entrySet()) {
            String current = identifierValue(matched, identifier.getKey());
            if (!norm(current).equals(norm(identifier.getValue()))) {
                changes.add(new FieldChange("identifier:" + identifier.getKey(), current, identifier.getValue()));
            }
        }
        Set<String> newTypes = row.types.stream().map(type -> norm(type.getName())).collect(Collectors.toSet());
        Set<String> oldTypes = matched.getOrganizationTypes().stream().map(type -> norm(type.getName()))
                .collect(Collectors.toSet());
        if (!row.types.isEmpty() && !newTypes.equals(oldTypes) && !LocationsApi.KIND_WARD.equals(row.kind)
                && !LocationsApi.KIND_SITE.equals(row.kind)) {
            changes.add(new FieldChange("types", String.join(", ", oldTypes), String.join(", ", newTypes)));
        }
        return changes;
    }

    private Map<String, String> storedValues(Organization organization) {
        Map<String, String> values = new HashMap<>();
        values.put("name", organization.getOrganizationName());
        values.put("shortName", organization.getShortName());
        values.put("streetAddress", organization.getStreetAddress());
        values.put("city", organization.getCity());
        values.put("state", organization.getState());
        values.put("zipCode", organization.getZipCode());
        values.put("gpsLatitude", organization.getGpsLatitude() == null ? ""
                : organization.getGpsLatitude().stripTrailingZeros().toPlainString());
        values.put("gpsLongitude", organization.getGpsLongitude() == null ? ""
                : organization.getGpsLongitude().stripTrailingZeros().toPlainString());
        values.put("contactName", organization.getContactName());
        values.put("phone", organization.getPhone());
        values.put("email", organization.getEmail());
        values.put("internetAddress", organization.getInternetAddress());
        values.put("category", listLabel(organization.getCategoryId()));
        values.put("ownership", listLabel(organization.getOwnershipId()));
        values.put("serviceType",
                organization.getServiceType() == null ? ""
                        : WardServiceType.parse(organization.getServiceType()) == null ? organization.getServiceType()
                                : WardServiceType.parse(organization.getServiceType()).getLabel());
        values.put("description", organization.getDescription());
        values.put("approvalStatus", organization.getApprovalStatus());
        values.put("accreditationBody", organization.getAccreditationBody());
        values.put("accreditationNumber", organization.getAccreditationNumber());
        values.put("accreditationExpiry", text(organization.getAccreditationExpiry()));
        values.put("lastReviewDate", text(organization.getLastReviewDate()));
        values.put("nextReviewDue", text(organization.getNextReviewDue()));
        values.put("fhirId", organization.getFhirUuidAsString());
        if (organization.getId().matches("\\d+")) {
            VectorSamplingSite site = samplingSiteService.getByOrganizationId(Integer.valueOf(organization.getId()));
            if (site != null) {
                values.put("siteType", site.getType());
                values.put("subtype", site.getSubtype());
                values.put("environmentalZone", site.getEnvironmentalZone());
            }
        }
        return values;
    }

    private static String text(java.time.LocalDate date) {
        return date == null ? "" : date.toString();
    }

    private String listLabel(String dictionaryId) {
        if (GenericValidator.isBlankOrNull(dictionaryId)) {
            return "";
        }
        try {
            return locationsService.lists().categories().stream().filter(entry -> entry.id().equals(dictionaryId))
                    .map(entry -> entry.label()).findFirst()
                    .orElseGet(() -> locationsService.lists().ownerships().stream()
                            .filter(entry -> entry.id().equals(dictionaryId)).map(entry -> entry.label()).findFirst()
                            .orElse(dictionaryId));
        } catch (RuntimeException e) {
            return dictionaryId;
        }
    }

    /**
     * The stored value of one identifier label. A record that predates the
     * identifier table, or was written by the registry sync, keeps its code and
     * CLIA number in the organization columns only, so those columns answer when no
     * identifier row exists.
     */
    private String identifierValue(Organization organization, String label) {
        String column = OrganizationIdentifier.CODE_LABEL.equalsIgnoreCase(label) ? organization.getCode()
                : OrganizationIdentifier.CLIA_LABEL.equalsIgnoreCase(label) ? organization.getCliaNum() : null;
        String fallback = column == null ? "" : column;
        if (!organization.getId().matches("\\d+")) {
            return fallback;
        }
        return identifierService.getForOrganization(Integer.valueOf(organization.getId())).stream()
                .filter(identifier -> norm(identifier.getLabel()).equals(norm(label)))
                .map(OrganizationIdentifier::getValue).findFirst().orElse(fallback);
    }

    // ---------------------------------------------------------------- writing a
    // row

    private void write(ParsedRow row, Options options, String actor) {
        String sysUserId = actorUser();
        Organization parent = row.parent;
        if (parent == null && row.pendingParent != null && row.pendingParent.createdId != null) {
            parent = organizationService.get(row.pendingParent.createdId);
        }
        if (parent == null && row.pendingParent != null) {
            throw new IllegalStateException("parent '" + row.parentText + "' was not created");
        }
        if (LocationsApi.KIND_WARD.equals(row.kind)) {
            Ward ward = locationsService.saveWard(parent.getId(), wardRequest(row), sysUserId, actor);
            row.createdId = ward.id();
            applyActive(row, ward.id(), actor, options);
            return;
        }
        Detail saved = locationsService.save(saveRequest(row, parent), sysUserId, actor).detail();
        row.createdId = saved.row().id();
        applyActive(row, saved.row().id(), actor, options);
    }

    private WardRequest wardRequest(ParsedRow row) {
        CsvRow csv = row.csv;
        return new WardRequest(row.matched == null ? null : row.matched.getId(), row.name,
                value(csv, "code", row.matched == null ? null : row.matched.getCode()),
                value(csv, "serviceType", row.matched == null ? null : row.matched.getServiceType()),
                value(csv, "contactName", row.matched == null ? null : row.matched.getContactName()),
                value(csv, "phone", row.matched == null ? null : row.matched.getPhone()),
                value(csv, "email", row.matched == null ? null : row.matched.getEmail()),
                decimal(csv, "gpsLatitude", row.matched == null ? null : row.matched.getGpsLatitude()),
                decimal(csv, "gpsLongitude", row.matched == null ? null : row.matched.getGpsLongitude()), null, null);
    }

    /**
     * The save request a row writes: the file's cells over the stored record's
     * values, so a blank cell keeps what is stored.
     */
    private SaveRequest saveRequest(ParsedRow row, Organization parent) {
        CsvRow csv = row.csv;
        Detail current = row.matched == null ? null : locationsService.get(row.matched.getId());
        List<Identifier> identifiers = new ArrayList<>();
        Map<String, Identifier> byLabel = new LinkedHashMap<>();
        if (current != null) {
            for (Identifier identifier : current.identifiers()) {
                byLabel.put(norm(identifier.label()), identifier);
            }
        }
        for (Map.Entry<String, String> identifier : row.identifiers.entrySet()) {
            boolean reporting = OrganizationIdentifier.CODE_LABEL.equalsIgnoreCase(identifier.getKey());
            Identifier existing = byLabel.get(norm(identifier.getKey()));
            byLabel.put(norm(identifier.getKey()), new Identifier(existing == null ? null : existing.id(),
                    identifier.getKey(), identifier.getValue(), existing == null ? reporting : existing.reporting()));
        }
        identifiers.addAll(byLabel.values());
        if (!identifiers.isEmpty() && identifiers.stream().noneMatch(Identifier::reporting)) {
            Identifier first = identifiers.get(0);
            identifiers.set(0, new Identifier(first.id(), first.label(), first.value(), true));
        }
        Referral referral = current != null && current.referral() != null ? current.referral()
                : new Referral(null, null, null, null, null, null, null, null);
        referral = new Referral(value(csv, "approvalStatus", referral.approvalStatus()),
                value(csv, "accreditationBody", referral.accreditationBody()),
                value(csv, "accreditationNumber", referral.accreditationNumber()),
                value(csv, "accreditationExpiry", referral.accreditationExpiry()),
                value(csv, "lastReviewDate", referral.lastReviewDate()),
                value(csv, "nextReviewDue", referral.nextReviewDue()), referral.reviewNotes(),
                value(csv, "fhirId", referral.fhirId()));
        Site site = current != null && current.site() != null ? current.site() : new Site(null, null, null, null);
        site = new Site(site.siteId(), value(csv, "siteType", site.siteType()), value(csv, "subtype", site.subtype()),
                value(csv, "environmentalZone", site.environmentalZone()));
        Row currentRow = current == null ? null : current.row();
        return new SaveRequest(row.matched == null ? null : row.matched.getId(), row.kind, row.name,
                value(csv, "shortName", currentRow == null ? null : currentRow.shortName()),
                row.types.stream().map(OrganizationType::getId).collect(Collectors.toList()),
                listId(csv, "category",
                        currentRow == null || currentRow.category() == null ? null : currentRow.category().id(), true),
                listId(csv, "ownership",
                        currentRow == null || currentRow.ownership() == null ? null : currentRow.ownership().id(),
                        false),
                value(csv, "description", current == null ? null : current.description()),
                parent != null ? parent.getId() : current == null ? null : current.parentId(),
                value(csv, "streetAddress", current == null ? null : current.streetAddress()),
                value(csv, "city", current == null ? null : current.city()),
                value(csv, "state", current == null ? null : current.state()),
                value(csv, "zipCode", current == null ? null : current.zipCode()),
                decimal(csv, "gpsLatitude", current == null ? null : current.gpsLatitude()),
                decimal(csv, "gpsLongitude", current == null ? null : current.gpsLongitude()),
                value(csv, "contactName", current == null ? null : current.contactName()),
                value(csv, "phone", current == null ? null : current.phone()), current == null ? null : current.fax(),
                value(csv, "email", current == null ? null : current.email()),
                value(csv, "internetAddress", current == null ? null : current.internetAddress()), identifiers,
                referral, site, null, null, null, null, null);
    }

    /**
     * A remembered decision is kept whether or not the chosen record needed any
     * change, so the same spelling resolves itself on the next import.
     */
    private void rememberDecisions(List<ParsedRow> parsed, Options options, RowTransactionRunner transaction) {
        for (ParsedRow row : parsed) {
            Decision decision = options.decisionFor(row.csv.lineNumber());
            if (row.reject == null && row.matched != null && decision != null && decision.remember()) {
                transaction.run(() -> {
                    aliasService.remember(LocationsImportApi.ALIAS_TYPE, row.name, row.matched.getId(), actorUser());
                    return null;
                });
            }
        }
    }

    private void applyActive(ParsedRow row, String id, String actor, Options options) {
        if (LocationsImportApi.OUTCOME_REACTIVATED.equals(row.outcome)) {
            locationsService.setActive(new ActiveRequest(List.of(id), true, false), actorUser(), actor);
        } else if (rowSaysInactive(row)) {
            locationsService.setActive(new ActiveRequest(List.of(id), false, false), actorUser(), actor);
        }
    }

    private static String value(CsvRow csv, String column, String current) {
        if (!csv.has(column)) {
            return current;
        }
        String value = csv.get(column);
        return value == null || value.trim().isEmpty() ? current : value.trim();
    }

    private static BigDecimal decimal(CsvRow csv, String column, BigDecimal current) {
        String value = value(csv, column, null);
        return value == null ? current : new BigDecimal(value);
    }

    private String listId(CsvRow csv, String column, String current, boolean category) {
        String value = value(csv, column, null);
        if (value == null) {
            return current;
        }
        var entries = category ? locationsService.lists().categories() : locationsService.lists().ownerships();
        return entries.stream().filter(entry -> norm(entry.label()).equals(norm(value))).map(entry -> entry.id())
                .findFirst().orElse(current);
    }

    // ---------------------------------------------------------------- runs,
    // reports, templates, export

    @Override
    public List<RecentRun> recentRuns() {
        List<RecentRun> runs = new ArrayList<>();
        for (ConfigurationImportRun run : importRunService.getAllOrdered("startedAt", true)) {
            if (runs.size() >= 20) {
                break;
            }
            String summary = run.getSummary();
            String mode = null;
            String counts = null;
            List<String> files = new ArrayList<>();
            boolean applied = false;
            if (summary != null && summary.startsWith("{")) {
                try {
                    JsonNode node = JSON.readTree(summary);
                    if (!node.has("counts")) {
                        continue;
                    }
                    mode = node.path("mode").asText(null);
                    counts = node.path("counts").toString();
                    applied = node.path("applied").asBoolean(false);
                    node.path("files").forEach(file -> files.add(file.asText()));
                } catch (Exception e) {
                    continue;
                }
            } else {
                continue;
            }
            runs.add(new RecentRun(run.getId(), String.valueOf(run.getStartedAt()),
                    run.getFinishedAt() == null ? null : String.valueOf(run.getFinishedAt()),
                    userName(run.getSystemUserId()), mode, counts, run.getStatus(), files,
                    applied ? "apply" : "preview"));
        }
        return runs;
    }

    private String userName(Integer systemUserId) {
        if (systemUserId == null) {
            return "";
        }
        try {
            SystemUser user = systemUserService.getUserById(String.valueOf(systemUserId));
            return user == null ? String.valueOf(systemUserId) : user.getLoginName();
        } catch (RuntimeException e) {
            return String.valueOf(systemUserId);
        }
    }

    @Override
    public String report(String runId) {
        ConfigurationImportRun run = importRunService.get(runId);
        if (run == null || run.getSummary() == null || !run.getSummary().startsWith("{")) {
            throw new LocationsNotFoundException("No import run " + runId);
        }
        StringBuilder csv = new StringBuilder("file,line,outcome,type,code,name,reason\n");
        try {
            JsonNode node = JSON.readTree(run.getSummary());
            for (JsonNode row : node.path("rows")) {
                csv.append(String.join(",", quote(row.path("file").asText("")), quote(row.path("line").asText("")),
                        quote(row.path("outcome").asText("")), quote(row.path("type").asText("")),
                        quote(row.path("code").asText("")), quote(row.path("name").asText("")),
                        quote(row.path("reason").asText("")))).append('\n');
            }
        } catch (Exception e) {
            throw new IllegalStateException("The report of run " + runId + " could not be read", e);
        }
        return csv.toString();
    }

    @Override
    public String template(String area) {
        if (LocationsImportApi.AREA_LEVELS.equals(area)) {
            return "level,typeName\n1,Region\n2,Province\n3,District\n4,LLG\n";
        }
        if (LocationsImportApi.AREA_VALUES.equals(area)) {
            return "Region,Province,District,LLG\nSouthern Region%R-SOU,National Capital District%P-NCD,Moresby"
                    + " South%NCD-MS,\n";
        }
        String header = String.join(",", BASE_COLUMNS) + ",identifier:DHIS2 ID\n";
        return header + "referring clinic;referralLab,PMGH,Port Moresby General Hospital,PMGH,,NCD-MS,,,Y,Taurama"
                + " Road,Port Moresby,,,-9.4705,147.1597,Dr. Anna Kila,+675 324 8200,lab@pmgh.gov.pg,,National"
                + " referral hospital,Government,,,,,,Approved,,,,,,,Rp1k2mPqH3x\n"
                + "referring clinic,KILA-AP,Kila Aid Post,,,NCD-MS,,PMGH,Y,,,,,,,,,,,,,,,,,,,,,,,,,\n"
                + "dept,PMGH-OPD,Outpatient Department,,PMGH,,,,Y,,,,,,,Sister Ruth Moi,+675 324 8210,,,,,"
                + "Outpatient,,,,,,,,,,,,\n"
                + "sampling site,VT-LAE-03,Bumbu Settlement light trap,,,Lae Urban,LLG,,Y,,,,,-6.7160,147.0010,John"
                + " Wari,+675 7123 4567,,,,,,Vector trap,CDC light trap,Peri-urban settlement,Weekly collection,,,,,,,,"
                + "\n";
    }

    @Override
    public String export(Query query, List<String> ids) {
        List<Row> rows = new ArrayList<>();
        if (ids != null && !ids.isEmpty()) {
            for (String id : ids) {
                rows.add(locationsService.get(id).row());
            }
        } else {
            Query all = new Query(query.view(), query.q(), query.typeIds(), query.locationId(), query.categoryIds(),
                    query.ownershipIds(), query.status(), query.reviewOverdue(), query.sort(), 1, 100000);
            rows.addAll(locationsService.list(all).items());
        }
        List<Detail> details = new ArrayList<>();
        for (Row row : rows) {
            Detail detail = locationsService.get(row.id());
            details.add(detail);
        }
        Set<String> labels = new LinkedHashSet<>();
        for (Detail detail : details) {
            for (Identifier identifier : detail.identifiers()) {
                if (!OrganizationIdentifier.CODE_LABEL.equalsIgnoreCase(identifier.label())) {
                    labels.add(identifier.label());
                }
            }
        }
        StringBuilder csv = new StringBuilder();
        List<String> header = new ArrayList<>(Arrays.asList(BASE_COLUMNS));
        labels.forEach(label -> header.add(IDENTIFIER_PREFIX + label));
        csv.append(header.stream().map(LocationsImportServiceImpl::quote).collect(Collectors.joining(",")))
                .append('\n');
        for (Detail detail : details) {
            csv.append(exportLine(detail, labels, null)).append('\n');
            if (LocationsApi.KIND_FACILITY.equals(detail.row().kind())) {
                for (Ward ward : detail.wards()) {
                    if (ward.active() || !LocationsApi.STATUS_ACTIVE.equals(query.status())) {
                        csv.append(exportWardLine(ward, detail, labels)).append('\n');
                    }
                }
            }
        }
        return csv.toString();
    }

    private String exportLine(Detail detail, Set<String> labels, String unused) {
        Row row = detail.row();
        Map<String, String> values = new HashMap<>();
        values.put("type", row.types().stream().map(t -> t.name()).collect(Collectors.joining(";")));
        values.put("code", row.code());
        values.put("name", row.name());
        values.put("shortName", row.shortName());
        if (row.location() != null) {
            Organization area = organizationService.get(row.location().id());
            values.put("parentCode", area == null ? "" : area.getCode());
            values.put("parentName", row.location().name());
            values.put("parentType", row.location().levelName());
        }
        if (detail.supervisingFacility() != null) {
            values.put(SUPERVISING,
                    GenericValidator.isBlankOrNull(detail.supervisingFacility().code())
                            ? detail.supervisingFacility().name()
                            : detail.supervisingFacility().code());
        }
        values.put("active", row.active() ? "Y" : "N");
        values.put("streetAddress", detail.streetAddress());
        values.put("city", detail.city());
        values.put("state", detail.state());
        values.put("zipCode", detail.zipCode());
        values.put("gpsLatitude",
                detail.gpsLatitude() == null ? "" : detail.gpsLatitude().stripTrailingZeros().toPlainString());
        values.put("gpsLongitude",
                detail.gpsLongitude() == null ? "" : detail.gpsLongitude().stripTrailingZeros().toPlainString());
        values.put("contactName", detail.contactName());
        values.put("phone", detail.phone());
        values.put("email", detail.email());
        values.put("internetAddress", detail.internetAddress());
        values.put("category", row.category() == null ? "" : row.category().label());
        values.put("ownership", row.ownership() == null ? "" : row.ownership().label());
        values.put("serviceType", "");
        if (detail.site() != null) {
            values.put("siteType", detail.site().siteType());
            values.put("subtype", detail.site().subtype());
            values.put("environmentalZone", detail.site().environmentalZone());
        }
        values.put("description", detail.description());
        if (detail.referral() != null) {
            values.put("approvalStatus", detail.referral().approvalStatus());
            values.put("accreditationBody", detail.referral().accreditationBody());
            values.put("accreditationNumber", detail.referral().accreditationNumber());
            values.put("accreditationExpiry", detail.referral().accreditationExpiry());
            values.put("lastReviewDate", detail.referral().lastReviewDate());
            values.put("nextReviewDue", detail.referral().nextReviewDue());
            values.put("fhirId", detail.referral().fhirId());
        }
        for (Identifier identifier : detail.identifiers()) {
            values.put(IDENTIFIER_PREFIX + identifier.label(), identifier.value());
        }
        return line(values, labels);
    }

    private String exportWardLine(Ward ward, Detail parent, Set<String> labels) {
        Map<String, String> values = new HashMap<>();
        values.put("type", LocationsServiceImpl.DEPT_TYPE);
        values.put("code", ward.code());
        values.put("name", ward.name());
        values.put("parentCode", parent.row().code());
        values.put("parentName", parent.row().name());
        values.put("active", ward.active() ? "Y" : "N");
        if (!ward.gpsInherited()) {
            values.put("gpsLatitude",
                    ward.gpsLatitude() == null ? "" : ward.gpsLatitude().stripTrailingZeros().toPlainString());
            values.put("gpsLongitude",
                    ward.gpsLongitude() == null ? "" : ward.gpsLongitude().stripTrailingZeros().toPlainString());
        }
        values.put("contactName", ward.contactName());
        values.put("phone", ward.phone());
        values.put("email", ward.email());
        WardServiceType service = WardServiceType.parse(ward.serviceType());
        values.put("serviceType", service == null ? ward.serviceType() : service.getLabel());
        return line(values, labels);
    }

    private static String line(Map<String, String> values, Set<String> labels) {
        List<String> cells = new ArrayList<>();
        for (String column : BASE_COLUMNS) {
            cells.add(quote(values.getOrDefault(column, "")));
        }
        for (String label : labels) {
            cells.add(quote(values.getOrDefault(IDENTIFIER_PREFIX + label, "")));
        }
        return String.join(",", cells);
    }

    @Override
    public String exportAreas() {
        List<OrganizationType> levels = organizationTypeService.getAllOrganizationTypes().stream()
                .filter(type -> type.getHierarchyLevel() != null && type.getHierarchyLevel() > 0)
                .sorted((a, b) -> Integer.compare(a.getHierarchyLevel(), b.getHierarchyLevel()))
                .collect(Collectors.toList());
        StringBuilder csv = new StringBuilder();
        csv.append(levels.stream().map(OrganizationType::getName).map(LocationsImportServiceImpl::quote)
                .collect(Collectors.joining(","))).append('\n');
        List<Organization> areas = organizationService.getAllWithTypes().stream()
                .filter(organization -> LocationsApi.KIND_AREA.equals(LocationsServiceImpl.kindOf(organization)))
                .sorted((a, b) -> pathKey(a).compareTo(pathKey(b))).collect(Collectors.toList());
        for (Organization area : areas) {
            List<Organization> chain = new ArrayList<>();
            Organization current = area;
            Set<String> guard = new HashSet<>();
            while (current != null && current.getId() != null && guard.add(current.getId())) {
                chain.add(0, current);
                current = realParent(current);
            }
            List<String> cells = new ArrayList<>();
            for (int i = 0; i < levels.size(); i++) {
                if (i < chain.size()) {
                    Organization node = chain.get(i);
                    String code = GenericValidator.isBlankOrNull(node.getCode()) ? "" : "%" + node.getCode();
                    cells.add(quote(node.getOrganizationName() + code));
                } else {
                    cells.add("");
                }
            }
            csv.append(String.join(",", cells)).append('\n');
        }
        return csv.toString();
    }

    private static String quote(String value) {
        String text = value == null ? "" : value;
        if (text.contains(",") || text.contains("\"") || text.contains("\n")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }
}
