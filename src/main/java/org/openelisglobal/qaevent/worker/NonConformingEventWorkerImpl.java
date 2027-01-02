package org.openelisglobal.qaevent.worker;

import java.lang.reflect.InvocationTargetException;
import java.sql.Date;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.dom4j.Document;
import org.dom4j.DocumentException;
import org.dom4j.DocumentHelper;
import org.dom4j.Element;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.qaevent.form.NonConformingEventForm;
import org.openelisglobal.qaevent.service.NCEventService;
import org.openelisglobal.qaevent.service.NceActionLogService;
import org.openelisglobal.qaevent.service.NceCategoryService;
import org.openelisglobal.qaevent.service.NceHistoryService;
import org.openelisglobal.qaevent.service.NceSpecimenService;
import org.openelisglobal.qaevent.service.NceTypeService;
import org.openelisglobal.qaevent.valueholder.NcEvent;
import org.openelisglobal.qaevent.valueholder.NceActionLog;
import org.openelisglobal.qaevent.valueholder.NceSpecimen;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class NonConformingEventWorkerImpl implements NonConformingEventWorker {

    @Autowired
    private NCEventService ncEventService;
    @Autowired
    private NceSpecimenService nceSpecimenService;
    @Autowired
    private SystemUserService systemUserService;
    @Autowired
    private SampleItemService sampleItemService;
    @Autowired
    private NceActionLogService nceActionLogService;
    @Autowired
    private NceCategoryService nceCategoryService;
    @Autowired
    private NceTypeService nceTypeService;
    @Autowired
    private NceHistoryService nceHistoryService;

    @Override
    public NcEvent create(String labOrderId, List<String> specimens, String sysUserId, String nceNumber) {
        return create(labOrderId, specimens, sysUserId, nceNumber, null);
    }

    public NcEvent create(String labOrderId, List<String> specimens, String sysUserId, String nceNumber,
            String analysisId) {
        NcEvent event = new NcEvent();
        event.setSysUserId(sysUserId);
        event.setNceNumber(nceNumber);
        event.setLabOrderNumber(labOrderId);
        event.setReportDate(new java.sql.Date(System.currentTimeMillis()));
        event = ncEventService.save(event);
        // Parse analysisId safely once
        Integer parsedAnalysisId = null;
        if (analysisId != null && !analysisId.trim().isEmpty()) {
            try {
                parsedAnalysisId = Integer.valueOf(analysisId.trim());
            } catch (NumberFormatException e) {
                // Invalid analysisId - log and skip linking analysis
                LogEvent.logWarn(this.getClass().getSimpleName(), "create", "Invalid analysisId: " + analysisId);
            }
        }

        for (String specimenId : specimens) {
            Integer nceId = event.getId();
            Integer sampleItemId;
            try {
                sampleItemId = Integer.valueOf(specimenId.trim());
            } catch (NumberFormatException e) {
                LogEvent.logWarn(this.getClass().getSimpleName(), "create", "Invalid specimenId: " + specimenId);
                continue;
            }

            // Check if this specimen is already linked to this NCE
            if (!nceSpecimenService.existsByNceIdAndSampleItemId(nceId, sampleItemId)) {
                NceSpecimen specimen = new NceSpecimen();
                specimen.setNceId(nceId);
                specimen.setSampleItemId(sampleItemId);
                if (parsedAnalysisId != null) {
                    specimen.setAnalysisId(parsedAnalysisId);
                }
                specimen.setSysUserId(sysUserId);
                nceSpecimenService.save(specimen);
            }
        }

        // Log history for creation
        Integer userId = null;
        if (sysUserId != null) {
            try {
                userId = Integer.valueOf(sysUserId.trim());
            } catch (NumberFormatException e) {
                // Invalid sysUserId - leave userId as null
            }
        }
        nceHistoryService.logActivity(event.getId(), "CREATED", "NCE created with number: " + nceNumber, null, null,
                userId);

        return event;
    }

    @Override
    public boolean update(NonConformingEventForm form) {
        NcEvent ncEvent = ncEventService.get(Integer.valueOf(form.getId()));
        if (ncEvent != null) {
            ncEvent.setSysUserId(form.getCurrentUserId());
            // date from input field - try multiple formats
            Date dateOfEvent = parseDate(form.getDateOfEvent());
            Date reportDate = parseDate(form.getReportDate());
            // Frontend doesn't always send a reportDate; default to today so
            // we never persist null and break the read paths that format it.
            if (reportDate == null) {
                reportDate = new java.sql.Date(System.currentTimeMillis());
            }

            // Seed "Pending" only on the initial report; preserve an existing workflow
            // status (Under Investigation / CAPA / Completed) across later detail edits
            // so editing an NCE never silently reopens it.
            if (ncEvent.getStatus() == null || ncEvent.getStatus().isEmpty()) {
                ncEvent.setStatus("Pending");
            }
            ncEvent.setReportDate(reportDate);
            ncEvent.setDateOfEvent(dateOfEvent);
            ncEvent.setName(form.getName());
            ncEvent.setNameOfReporter(form.getReporterName());
            ncEvent.setPrescriberName(form.getPrescriberName());
            ncEvent.setSite(form.getSite());
            ncEvent.setTitle(form.getTitle());
            ncEvent.setDescription(form.getDescription());
            ncEvent.setImmediateAction(form.getImmediateAction());
            ncEvent.setSuspectedCauses(form.getSuspectedCauses());
            ncEvent.setProposedAction(form.getProposedAction());
            ncEvent.setReportingUnitId(form.getReportingUnit());

            // Save NCE enhancement fields
            if (form.getSeverity() != null && !form.getSeverity().isEmpty()) {
                ncEvent.setSeverity(form.getSeverity());
            }
            if (form.getNceCategoryId() != null && !form.getNceCategoryId().isEmpty()) {
                ncEvent.setNceCategoryId(Integer.valueOf(form.getNceCategoryId()));
            }
            if (form.getNceTypeId() != null && !form.getNceTypeId().isEmpty()) {
                ncEvent.setNceTypeId(Integer.valueOf(form.getNceTypeId()));
            }

            if (ncEvent.getNameOfReporter() == null || "".equalsIgnoreCase(ncEvent.getNameOfReporter())) {
                ncEvent.setNameOfReporter(form.getName());
            }
            ncEventService.update(ncEvent);

            // Log history for update
            Integer userId = parseIntegerSafely(form.getCurrentUserId());
            nceHistoryService.logActivity(ncEvent.getId(), "UPDATED", "NCE details updated", null, null, userId);

            return true;
        }
        return false;
    }

    @Override
    public boolean updateFollowUp(NonConformingEventForm form) {
        NcEvent ncEvent = ncEventService.get(Integer.valueOf(form.getId()));
        if (ncEvent != null) {
            ncEvent.setStatus("CAPA");
            ncEvent.setLaboratoryComponent(form.getLaboratoryComponent());
            ncEvent.setNceCategoryId(Integer.valueOf(form.getNceCategory()));
            ncEvent.setNceTypeId(Integer.valueOf(form.getNceType()));
            ncEvent.setConsequenceId(form.getConsequences());
            ncEvent.setRecurrenceId(form.getRecurrence());
            ncEvent.setSeverityScore(form.getSeverityScore());
            ncEvent.setColorCode(form.getColorCode());
            ncEvent.setCorrectiveAction(form.getCorrectiveAction());
            ncEvent.setControlAction(form.getControlAction());
            ncEvent.setComments(form.getComments());
            ncEvent.setSysUserId(form.getCurrentUserId());
            ncEventService.update(ncEvent);

            // Log history for follow-up (status changed to CAPA)
            Integer userId = parseIntegerSafely(form.getCurrentUserId());
            nceHistoryService.logActivity(ncEvent.getId(), "STATUS_CHANGED", "Status changed to CAPA for follow-up",
                    null, "CAPA", userId);

            return true;
        }
        return false;
    }

    /**
     * Given a String value, returns the equivalent {@link Date} object.
     *
     * @param value
     * @return {@link Date} object or null if there is a parse error.
     */
    private Date getDate(String value, String pattern) {
        if (value == null) {
            return null;
        }
        try {
            SimpleDateFormat format = new SimpleDateFormat(pattern);
            return new Date(format.parse(value).getTime());
        } catch (ParseException e) {
            LogEvent.logError(e);
        }
        return null;
    }

    private static final Pattern ISO_DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern DISPLAY_DATE = Pattern.compile("\\d{2}/\\d{2}/\\d{4}");

    /**
     * Stores the NCE's completion date. The page doesn't load the saved date, so a
     * submit that only answers the effectiveness review sends it blank; a blank
     * value keeps the date already saved instead of erasing it.
     */
    private static void setDateCompletedUnlessBlank(NcEvent ncEvent, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        ncEvent.setDateCompleted(parseCompletionDate(value));
    }

    /**
     * Reads the date a corrective action was completed. The React page sends it as
     * ISO {@code yyyy-MM-dd}. A date written {@code nn/nn/nnnn} is still read, in
     * the site's display order and as a real calendar date, so a month-first date
     * is never taken day-first (12/25/2026 used to be saved as 12 January 2028).
     * Any other shape, such as a two-digit year or trailing text, is refused.
     *
     * @return the date, or null when the value is blank or not a real date
     */
    static Date parseCompletionDate(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        try {
            if (ISO_DATE.matcher(trimmed).matches()) {
                return Date.valueOf(LocalDate.parse(trimmed));
            }
            if (!DISPLAY_DATE.matcher(trimmed).matches()) {
                return null;
            }
            return DateUtil.convertStringDateToSqlDate(trimmed);
        } catch (DateTimeParseException | LIMSRuntimeException e) {
            LogEvent.logError(e);
            return null;
        }
    }

    /**
     * Parse date string trying multiple formats (MM/dd/yyyy and dd/MM/yyyy).
     */
    private Date parseDate(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        // Try US format first (MM/dd/yyyy) - used by frontend
        Date result = getDate(value, "MM/dd/yyyy");
        if (result != null) {
            return result;
        }
        // Try European format (dd/MM/yyyy)
        result = getDate(value, "dd/MM/yyyy");
        if (result != null) {
            return result;
        }
        // Try ISO format (yyyy-MM-dd)
        return getDate(value, "yyyy-MM-dd");
    }

    @Override
    public void initFormForFollowUp(String nceNumber, NonConformingEventForm form)
            throws NoSuchMethodException, InvocationTargetException, IllegalAccessException {
        form.setNceCategories(nceCategoryService.getActiveCategoriesAsIdValuePairs());
        form.setNceTypes(nceTypeService.getActiveTypesAsIdValuePairs());
        form.setLabComponentList(
                DisplayListService.getInstance().getList(DisplayListService.ListType.LABORATORY_COMPONENT));
        form.setSeverityConsequencesList(
                DisplayListService.getInstance().getList(DisplayListService.ListType.SEVERITY_CONSEQUENCES_LIST));
        form.setSeverityRecurrenceList(
                DisplayListService.getInstance().getList(DisplayListService.ListType.SEVERITY_RECURRENCE_LIST));
        form.setReportingUnits(
                DisplayListService.getInstance().getList(DisplayListService.ListType.TEST_SECTION_ACTIVE));

        SystemUser systemUser = systemUserService.getUserById(form.getCurrentUserId());
        form.setName(systemUser.getFirstName() + " " + systemUser.getLastName());
        form.setNceNumber(System.currentTimeMillis() + "");
        NcEvent event = ncEventService.getMatch("nceNumber", nceNumber).get();
        if (event != null) {
            form.setReportDate(event.getReportDate() != null ? DateUtil.formatDateAsText(event.getReportDate()) : "");
            form.setDateOfEvent(
                    event.getDateOfEvent() != null ? DateUtil.formatDateAsText(event.getDateOfEvent()) : "");
            form.setName(event.getName());
            form.setReporterName(event.getNameOfReporter());
            form.setPrescriberName(event.getPrescriberName());
            form.setSite(event.getSite());
            form.setTitle(event.getTitle());
            form.setDescription(event.getDescription());
            form.setImmediateAction(event.getImmediateAction());
            form.setSuspectedCauses(event.getSuspectedCauses());
            form.setProposedAction(event.getProposedAction());
            form.setNceNumber(event.getNceNumber());
            form.setId(String.valueOf(event.getId()));
            form.setLabOrderNumber(event.getLabOrderNumber());
            form.setReportingUnit(event.getReportingUnitId());

            List<NceSpecimen> specimenList = nceSpecimenService.getAllMatching("nceId", event.getId());

            List<SampleItem> sampleItems = new ArrayList<>();
            for (NceSpecimen specimen : specimenList) {
                SampleItem si = sampleItemService.getData(specimen.getSampleItemId() + "");
                sampleItems.add(si);
            }
            form.setSpecimens(sampleItems);
        }
    }

    @Override
    public void initFormForCorrectiveAction(String nceNumber, NonConformingEventForm form)
            throws NoSuchMethodException, InvocationTargetException, IllegalAccessException {
        this.initFormForFollowUp(nceNumber, form);
        NcEvent event = ncEventService.getMatch("nceNumber", nceNumber).get();
        if (event != null) {
            form.setActionTypeList(
                    DisplayListService.getInstance().getList(DisplayListService.ListType.ACTION_TYPE_LIST));
            form.setLaboratoryComponent(event.getLaboratoryComponent());
            form.setNceCategory(event.getNceCategoryId() + "");
            form.setNceType(event.getNceTypeId() + "");
            form.setConsequences(event.getConsequenceId());
            form.setRecurrence(event.getRecurrenceId());
            form.setSeverityScore(event.getSeverityScore());
            form.setColorCode(event.getColorCode());
            form.setCorrectiveAction(event.getCorrectiveAction());
            form.setDiscussionDate(event.getDiscussionDate());
            form.setControlAction(event.getControlAction());
            form.setComments(event.getComments());
            form.setActionLog(nceActionLogService.getAllMatching("ncEventId", event.getId()));
        }
    }

    public List<NceActionLog> initNceActionLog(String nceActionLogStr) {
        try {
            Document actionLogDom = DocumentHelper.parseText(nceActionLogStr);

            List<Element> actionLogs = actionLogDom.getRootElement().elements("actionLog");
            List<NceActionLog> nceActionLogList = new ArrayList<>();
            for (Element actionLog : actionLogs) {
                NceActionLog al = new NceActionLog();
                al.setCorrectiveAction(actionLog.element("correctiveAction").getText());
                al.setTurnAroundTime(Integer.parseInt(actionLog.element("turnAroundTime").getText()));
                al.setDateCompleted(getDate(actionLog.element("dateCompleted").getText(), "dd/MM/yyyy"));
                al.setPersonResponsible(actionLog.element("personResponsible").getText());
                if (actionLog.element("id") != null) {
                    al.setId(Integer.valueOf(actionLog.element("id").getText()));
                }
                nceActionLogList.add(al);
            }

            /*
             * int length = nceActionLogStr.length(); // JSONArray arr = new
             * JSONArray(nceActionLogStr); ObjectMapper objectMapper = new ObjectMapper();
             * final JsonNode arrNode = objectMapper.readTree(nceActionLogStr);
             *
             * // form.setActionLog(nceActionLogList); for (final JsonNode objNode :
             * arrNode) {
             *
             * JsonNode ca = objNode.get("actionType");
             * actionLog.setActionType(ca.asText());
             *
             * JsonNode pr = objNode.get("personResponsible");
             * actionLog.setPersonResponsible(pr.asText());
             *
             * JsonNode tat = objNode.get("turnAroundTime");
             * actionLog.setTurnAroundTime(tat.asInt());
             *
             * JsonNode dc = objNode.get("dateCompleted"); String date = dc.asText();
             * actionLog.setDateCompleted(getDate(date, "yyyy-MM-dd"));
             *
             * if (objNode.has("ncEventId")) {
             * actionLog.setNcEventId(objNode.get("ncEventId").asInt()); } if
             * (objNode.has("id")) { actionLog.setId(objNode.get("id").asInt() + ""); }
             * nceActionLogList.add(actionLog); }
             */
            return nceActionLogList;
        } /*
           * catch (JsonParseException e) { jpLogEvent.logDebug(e); } catch
           * (JsonMappingException e) { jmLogEvent.logDebug(e); } catch (IOException e) {
           * io.printStackTrace(); }
           */ catch (DocumentException e) {
            LogEvent.logDebug(e);
        }
        return null;
    }

    private void setActionLogs(NonConformingEventForm form, NcEvent ncEvent) {
        if (form.getActionLog() != null) {
            List<NceActionLog> actionLogs = form.getActionLog();
            // The React corrective-action form sends the completion date only at
            // the top level (bound to nc_event.date_completed); it never sets the
            // per-row action-log date, so nce_action_log.date_completed was lost.
            // Mirror the NCE completion date onto each log whose own date is unset,
            // parsed exactly as the callers parse it so the two stay consistent.
            Date completed = parseCompletionDate(form.getDateCompleted());
            if (actionLogs != null) {
                for (NceActionLog actionLog : actionLogs) {
                    actionLog.setNcEventId(ncEvent.getId());
                    actionLog.setSysUserId(form.getCurrentUserId());
                    if (actionLog.getDateCompleted() == null && completed != null) {
                        actionLog.setDateCompleted(completed);
                    }
                    nceActionLogService.save(actionLog);
                }
            }
        }
    }

    @Override
    public boolean updateCorrectiveAction(NonConformingEventForm form) {
        NcEvent ncEvent = ncEventService.get(Integer.valueOf(form.getId()));
        if (ncEvent != null) {
            ncEvent.setDiscussionDate(form.getDiscussionDate());
            setDateCompletedUnlessBlank(ncEvent, form.getDateCompleted());
            setActionLogs(form, ncEvent);

            // Record the effectiveness verdict when the review was answered. Only a
            // "Yes" verdict resolves the NCE (routed to resolveNCEvent by the controller);
            // a "No" verdict lands here and is persisted without closing, so the
            // ineffective outcome is not discarded.
            String effective = form.getEffective();
            boolean reviewed = effective != null && !effective.isEmpty();
            if (reviewed) {
                ncEvent.setEffective(effective);
            }

            // Saving a corrective action advances the NCE into "CAPA" so the list badge
            // and status filter distinguish it from NCEs without any. Guarded: never
            // override a resolved ("Completed") NCE, and don't re-log when already "CAPA".
            String status = ncEvent.getStatus();
            boolean advancedToCapa = !"Completed".equals(status) && !"CAPA".equals(status);
            if (advancedToCapa) {
                ncEvent.setStatus("CAPA");
            }

            ncEvent.setSysUserId(form.getCurrentUserId());
            ncEventService.update(ncEvent);

            // Log history for corrective action update
            Integer userId = parseIntegerSafely(form.getCurrentUserId());
            nceHistoryService.logActivity(ncEvent.getId(), "CORRECTIVE_ACTION", "Corrective action updated", null, null,
                    userId);
            if (advancedToCapa) {
                nceHistoryService.logActivity(ncEvent.getId(), "STATUS_CHANGED", "Status changed to CAPA", null, "CAPA",
                        userId);
            }
            if (reviewed) {
                nceHistoryService.logActivity(ncEvent.getId(), "EFFECTIVENESS_REVIEW",
                        "Effectiveness review: " + ("Yes".equalsIgnoreCase(effective) ? "effective" : "not effective"),
                        null, null, userId);
            }

            return true;
        }
        return false;
    }

    @Override
    public boolean resolveNCEvent(NonConformingEventForm form) {
        NcEvent ncEvent = ncEventService.get(Integer.valueOf(form.getId()));
        if (ncEvent != null) {
            // Captured before the transition to "Completed": tells us whether the
            // corrective action is being recorded fresh in this same submit (prior
            // status not yet "CAPA") vs. already logged when it entered CAPA.
            String priorStatus = ncEvent.getStatus();
            ncEvent.setDiscussionDate(form.getDiscussionDate());
            setActionLogs(form, ncEvent);
            ncEvent.setStatus("Completed");
            ncEvent.setEffective(form.getEffective());
            SystemUser systemUser = systemUserService.getUserById(form.getCurrentUserId());
            ncEvent.setSignature(systemUser.getNameForDisplay());
            setDateCompletedUnlessBlank(ncEvent, form.getDateCompleted());
            ncEvent.setSysUserId(form.getCurrentUserId());
            ncEventService.update(ncEvent);

            // Log history for resolution
            Integer userId = parseIntegerSafely(form.getCurrentUserId());
            // Resolving straight from report/investigation with a corrective action
            // in the same submit skips updateCorrectiveAction, so log the
            // CORRECTIVE_ACTION trail here too — otherwise the CAPA-completed metric
            // (which keys off that history event) under-counts. Skip when already
            // "CAPA": the event was logged when it entered that stage.
            boolean recordedCorrectiveAction = form.getActionLog() != null && form.getActionLog().stream()
                    .anyMatch(a -> a.getCorrectiveAction() != null && !a.getCorrectiveAction().isBlank());
            if (!"CAPA".equals(priorStatus) && recordedCorrectiveAction) {
                nceHistoryService.logActivity(ncEvent.getId(), "CORRECTIVE_ACTION",
                        "Corrective action recorded at resolution", null, null, userId);
            }
            nceHistoryService.logActivity(ncEvent.getId(), "RESOLVED", "NCE resolved and marked as Completed", null,
                    "Completed", userId);

            return true;
        }
        return false;
    }

    private Integer parseIntegerSafely(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
