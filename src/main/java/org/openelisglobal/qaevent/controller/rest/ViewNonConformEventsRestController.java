package org.openelisglobal.qaevent.controller.rest;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.openelisglobal.common.rest.BaseRestController;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.qaevent.form.NonConformingEventForm;
import org.openelisglobal.qaevent.service.NCEventService;
import org.openelisglobal.qaevent.service.NceCategoryService;
import org.openelisglobal.qaevent.service.NceSpecimenService;
import org.openelisglobal.qaevent.service.NceTypeService;
import org.openelisglobal.qaevent.valueholder.NcEvent;
import org.openelisglobal.qaevent.valueholder.NceSpecimen;
import org.openelisglobal.qaevent.worker.NonConformingEventWorker;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ViewNonConformEventsRestController extends BaseRestController {

    @Autowired
    private NCEventService ncEventService;

    @Autowired
    private NceCategoryService nceCategoryService;

    @Autowired
    private NceTypeService nceTypeService;

    @Autowired
    private NceSpecimenService nceSpecimenService;

    @Autowired
    private SampleItemService sampleItemService;

    private final NonConformingEventWorker nonConformingEventWorker;

    public ViewNonConformEventsRestController(NonConformingEventWorker nonConformingEventWorker) {
        this.nonConformingEventWorker = nonConformingEventWorker;
    }

    @GetMapping(value = "/rest/viewNonConformEvents")
    public ResponseEntity<?> getNceNumber(@RequestParam(required = false) String labNumber,
            @RequestParam(required = false) String nceNumber, @RequestParam(required = false) String status,
            HttpServletRequest request) {
        Map<String, Object> searchParameters = new HashMap<>();
        // blank status = any status, matching the other params' guards below —
        // deep links (?nceNumber=...) must resolve NCEs that moved past Pending
        if (status != null && !status.isBlank()) {
            searchParameters.put("status", status);
        }
        List<NcEvent> searchResults = new ArrayList<>();
        if (labNumber != null && !labNumber.isBlank()) {
            searchParameters.put("labOrderNumber", labNumber);
        } else if (nceNumber != null && !nceNumber.isBlank()) {
            searchParameters.put("nceNumber", nceNumber);
        }

        searchResults = ncEventService.getAllMatching(searchParameters);

        if (searchResults.size() == 0) {
            return ResponseEntity.ok().body("No results found for search criteria.");
        }

        String newNceNumber = searchResults.get(0).getNceNumber();

        NcEvent event = ncEventService.getMatch("nceNumber", newNceNumber).get();

        NonConformingEventForm response = new NonConformingEventForm();

        response.setnceEventsSearchResults(searchResults);
        response.setNceCategories(nceCategoryService.getSelectableCategoriesAsIdValuePairs(event.getNceCategoryId()));
        response.setNceTypes(nceTypeService.getSelectableTypesAsIdValuePairs(event.getNceTypeId()));
        response.setLabComponentList(
                DisplayListService.getInstance().getList(DisplayListService.ListType.LABORATORY_COMPONENT));
        response.setSeverityConsequencesList(
                DisplayListService.getInstance().getList(DisplayListService.ListType.SEVERITY_CONSEQUENCES_LIST));
        response.setReportingUnits(
                DisplayListService.getInstance().getList(DisplayListService.ListType.TEST_SECTION_ACTIVE));
        response.setSeverityRecurrenceList(
                DisplayListService.getInstance().getList(DisplayListService.ListType.SEVERITY_RECURRENCE_LIST));
        response.setReportingUnit(event.getReportingUnitId());
        response.setCurrentUserId((getSysUserId(request)));

        List<NceSpecimen> specimenList = nceSpecimenService.getAllMatching("nceId", event.getId());
        List<SampleItem> sampleItems = new ArrayList<>();
        for (NceSpecimen specimen : specimenList) {
            SampleItem si = sampleItemService.getData(specimen.getSampleItemId() + "");
            sampleItems.add(si);
        }
        response.setSpecimens(sampleItems);
        response.setReportDate(event.getReportDate() != null ? DateUtil.formatDateAsText(event.getReportDate()) : "");
        response.setDateOfEvent(
                event.getDateOfEvent() != null ? DateUtil.formatDateAsText(event.getDateOfEvent()) : "");

        return ResponseEntity.ok().body(response);
    }

    @PostMapping(value = "/rest/viewNonConformEvents", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('RECEPTION', 'RESULTS', 'VALIDATION', 'QA_OFFICER', 'ADMIN')")
    public ResponseEntity<?> postReportNonConformingEvent(@RequestBody NonConformingEventForm form,
            HttpServletRequest request) {
        try {
            form.setCurrentUserId(getSysUserId(request));
            boolean updated = nonConformingEventWorker.updateFollowUp(form);
            if (updated) {
                return ResponseEntity.ok().body(Map.of("success", true));
            } else {
                return ResponseEntity.ok().body(Map.of("success", false));
            }
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body("An error occurred while processing the request." + e);
        }
    }
}
