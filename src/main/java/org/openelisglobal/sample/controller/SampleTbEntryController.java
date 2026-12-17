package org.openelisglobal.sample.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.apache.commons.lang3.ObjectUtils;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.services.DisplayListService.ListType;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.FhirUtil;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceService;
import org.openelisglobal.dataexchange.service.order.ElectronicOrderService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.panel.service.PanelService;
import org.openelisglobal.panel.valueholder.Panel;
import org.openelisglobal.panelitem.service.PanelItemService;
import org.openelisglobal.panelitem.valueholder.PanelItem;
import org.openelisglobal.sample.form.SampleTbEntryForm;
import org.openelisglobal.sample.service.TbSampleService;
import org.openelisglobal.systemuser.service.UserService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class SampleTbEntryController extends BaseSampleEntryController {

    @Value("${org.openelisglobal.requester.identifier:}")
    private String requestFhirUuid;

    @Autowired
    private ElectronicOrderService electronicOrderService;
    @Autowired
    private OrganizationService organizationService;
    @Autowired
    private FhirPersistanceService fhirPersistanceService;

    @Autowired
    private FhirConfig fhirConfig;
    @Autowired
    private FhirUtil fhirUtil;
    @Autowired
    private UserService userService;
    @Autowired
    private TestService testService;
    @Autowired
    private PanelService panelService;
    @Autowired
    private TbSampleService tbSampleService;

    @Autowired
    private PanelItemService panelItemService;

    private static final String[] ALLOWED_FIELDS = new String[] {};

    private static final Pattern METHOD_IDS = Pattern.compile("\\d+(,\\d+)*");

    @InitBinder
    public void initBinder(WebDataBinder binder) {
        binder.setAllowedFields(ALLOWED_FIELDS);
    }

    @RequestMapping(value = "/MicrobiologyTb", method = RequestMethod.GET)
    public ModelAndView showSampleEntryByProject(HttpServletRequest request) {
        SampleTbEntryForm form = new SampleTbEntryForm();

        Date today = Calendar.getInstance().getTime();
        String dateAsText = DateUtil.formatDateAsText(today);
        form.setReceivedDate(dateAsText);

        setDisplayLists(form);
        addFlashMsgsToRequest(request);

        return findForward(FWD_SUCCESS, form);
    }

    @RequestMapping(value = "/MicrobiologyTb", method = RequestMethod.POST)
    public ModelAndView postTbSampleEntryByProject(HttpServletRequest request,
            @ModelAttribute("form") @Valid SampleTbEntryForm form, BindingResult result,
            RedirectAttributes redirectAttributes) {
        if (result.hasErrors()) {
            saveErrors(result);
            setDisplayLists(form);
            return findForward(FWD_FAIL_INSERT, form);
        }
        form.setSysUserId(this.getSysUserId(request));
        if (saved(form, request)) {
            redirectAttributes.addFlashAttribute(FWD_SUCCESS, true);
            setDisplayLists(form);
            return findForward(FWD_SUCCESS_INSERT, form);
        }
        logAndAddMessage(request, "postTbSampleEntryByProject", "sample.tb.save.failed");
        setDisplayLists(form);
        return findForward(FWD_FAIL_INSERT, form);
    }

    /**
     * Saves the order. A save the database refuses has been rolled back by the time
     * it reaches here, so it counts as not saved and the order goes back to the
     * user rather than to an error page.
     */
    private boolean saved(SampleTbEntryForm form, HttpServletRequest request) {
        try {
            return tbSampleService.persistTbData(form, request);
        } catch (RuntimeException e) {
            LogEvent.logError(e.getMessage(), e);
            return false;
        }
    }

    private void setDisplayLists(SampleTbEntryForm form) {
        List<Dictionary> listOfDictionary = new ArrayList<>();
        List<IdValuePair> genders = DisplayListService.getInstance().getList(ListType.GENDERS);

        for (IdValuePair i : genders) {
            Dictionary dictionary = new Dictionary();
            dictionary.setId(i.getId());
            dictionary.setDictEntry(i.getValue());
            listOfDictionary.add(dictionary);
        }

        form.setGenders(genders);
        form.setReferralOrganizations(
                DisplayListService.getInstance().getList(ListType.SAMPLE_PATIENT_REFERRING_CLINIC));
        form.setTbSpecimenNatures(
                userService.getUserSampleTypes(getSysUserId(request), Constants.ROLE_RECEPTION, "TB"));
        form.setTestSectionList(DisplayListService.getInstance().getList(ListType.TEST_SECTION_ACTIVE));
        form.setCurrentDate(DateUtil.getCurrentDateAsText());
        form.setRejectReasonList(DisplayListService.getInstance().getList(ListType.REJECTION_REASONS));
        form.setTbOrderReasons(DisplayListService.getInstance().getList(ListType.TB_ORDER_REASONS));
        form.setTbDiagnosticReasons(DisplayListService.getInstance().getList(ListType.TB_DIAGNOSTIC_REASONS));
        form.setTbFollowupReasons(DisplayListService.getInstance().getList(ListType.TB_FOLLOWUP_REASONS));
        form.setTbDiagnosticMethods(DisplayListService.getInstance().getList(ListType.TB_ANALYSIS_METHODS));
        form.setTbAspects(DisplayListService.getInstance().getList(ListType.TB_SAMPLE_ASPECTS));
        form.setTbFollowupPeriodsLine1(DisplayListService.getInstance().getList(ListType.TB_FOLLOWUP_LINE1));
        form.setTbFollowupPeriodsLine2(DisplayListService.getInstance().getList(ListType.TB_FOLLOWUP_LINE2));
    }

    /**
     * Lists the TB tests and panels of the analysis methods named by {@code method}
     * (comma-separated method ids). A value that is not a list of ids is refused
     * with 400, and a lookup that fails answers 500, each with an {@code error}
     * message the page shows instead of an empty test list.
     */
    @GetMapping(value = "MicrobiologyTb/panel_test")
    public ResponseEntity<Map<String, Object>> getPanelTestsElement(@RequestParam("method") String method) {
        Map<String, Object> response = new HashMap<String, Object>();
        if (method == null || !METHOD_IDS.matcher(method).matches()) {
            response.put("error", MessageUtil.getMessage("sample.tb.panelTest.invalidMethod"));
            return new ResponseEntity<>(response, HttpStatus.BAD_REQUEST);
        }
        try {
            List<Test> tests = testService.getTbTestByMethod(method);
            List<Panel> panels = testService.getTbPanelsByMethod(method);
            List<Map<String, Object>> testsList = new ArrayList<Map<String, Object>>();
            List<Map<String, Object>> panelsList = new ArrayList<Map<String, Object>>();
            tests.forEach(test -> {
                Map<String, Object> el = new HashMap<String, Object>();
                el.put("id", test.getId());
                el.put("name", test.getLocalizedName());
                List<PanelItem> pItems = panelItemService.getPanelItemByTestId(test.getId());
                pItems.forEach(item -> {
                    int idxPanel = 0;
                    Map<String, Object> sPanel = new HashMap<String, Object>();
                    for (int k = 0; k < panelsList.size(); k++) {
                        if (panelsList.get(k).get("name").equals(item.getPanel().getLocalizedName())) {
                            sPanel = panelsList.get(k);
                            idxPanel = k;
                            break;
                        }
                    }
                    if (ObjectUtils.isEmpty(sPanel)) {
                        sPanel.put("name", item.getPanel().getLocalizedName());
                        sPanel.put("id", item.getPanel().getId());
                        sPanel.put("test_ids", "" + test.getId());
                        panelsList.add(sPanel);
                    } else {
                        sPanel.put("test_ids", sPanel.get("test_ids") + "," + test.getId());
                        panelsList.set(idxPanel, sPanel);
                    }
                });
                testsList.add(el);
            });

            List<Map<String, Object>> newPanelsList = new ArrayList<Map<String, Object>>();
            List<String> realPanelIds = panels.stream().map(p -> p.getId()).collect(Collectors.toList());
            panelsList.forEach(elm -> {
                if (realPanelIds.contains(elm.get("id"))) {
                    newPanelsList.add(elm);
                }
            });

            response.put("tests", testsList);
            response.put("panels", newPanelsList);
        } catch (RuntimeException e) {
            LogEvent.logError(e.getMessage(), e);
            response.clear();
            response.put("error", MessageUtil.getMessage("sample.tb.panelTest.unavailable"));
            return new ResponseEntity<>(response, HttpStatus.INTERNAL_SERVER_ERROR);
        }
        return new ResponseEntity<>(response, HttpStatus.OK);
    }

    @Override
    protected String findLocalForward(String forward) {
        if (FWD_SUCCESS.equals(forward)) {
            return "sampleTbEntryDefinition";
        } else if (FWD_SUCCESS_INSERT.equals(forward)) {
            return "redirect:/MicrobiologyTb";
        } else if (FWD_FAIL_INSERT.equals(forward)) {
            return "sampleTbEntryDefinition";
        } else {
            return "PageNotFound";
        }
    }

    @Override
    protected String getPageTitleKey() {
        return null;
    }

    @Override
    protected String getPageSubtitleKey() {
        return "add.tb.sample.title";
    }
}
