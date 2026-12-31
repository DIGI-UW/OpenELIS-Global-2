package org.openelisglobal.siteinformation.controller.rest;

import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.commons.validator.GenericValidator;
import org.hibernate.StaleObjectStateException;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.controller.BaseController;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.services.PhoneNumberService;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.URLUtil;
import org.openelisglobal.common.validator.BaseErrors;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.siteinformation.form.SiteInformationForm;
import org.openelisglobal.siteinformation.service.SiteInformationDomainService;
import org.openelisglobal.siteinformation.service.SiteInformationInstructions;
import org.openelisglobal.siteinformation.service.SiteInformationService;
import org.openelisglobal.siteinformation.validator.SiteInformationFormValidator;
import org.openelisglobal.siteinformation.valueholder.SiteInformation;
import org.openelisglobal.siteinformation.valueholder.SiteInformationDomain;
import org.openelisglobal.validation.constraintvalidator.NameValidator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.BindingResult;
import org.springframework.validation.Errors;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttributes;
import org.springframework.web.bind.support.SessionStatus;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@RestController
@RequestMapping("/rest")
@SessionAttributes("form")
@PreAuthorize("hasRole('ADMIN')")
public class SiteInformationRestController extends BaseController {

    private static final String[] ALLOWED_FIELDS = new String[] { "paramName", "value", "localization.localeValues*" };

    private static final String SAFE_HTML_CODE = "SafeHtml";

    private static final String MARKUP_REFUSED = "error.SiteInformation.markup";

    @Autowired
    SiteInformationFormValidator formValidator;
    @Autowired
    private SiteInformationService siteInformationService;
    @Autowired
    private LocalizationService localizationService;
    @Autowired
    private SiteInformationDomainService siteInformationDomainService;
    @Autowired
    private DictionaryService dictionaryService;
    @Autowired
    private SampleService sampleService;
    @Autowired
    private LocaleResolver localeResolver;

    @ModelAttribute("form")
    public SiteInformationForm form(HttpServletRequest request) {
        SiteInformationForm form = new SiteInformationForm();
        setupFormForRequest(form, request);
        return form;
    }

    private static final String ACCESSION_NUMBER_PREFIX = "Accession number prefix";
    private SiteInformationDomain SITE_IDENTITY_DOMAIN;
    private SiteInformationDomain RESULT_CONFIG_DOMAIN;

    @PostConstruct
    private void initialize() {
        SITE_IDENTITY_DOMAIN = siteInformationDomainService.getByName("siteIdentity");
        RESULT_CONFIG_DOMAIN = siteInformationDomainService.getByName("resultConfiguration");
    }

    @InitBinder
    public void initBinder(WebDataBinder binder) {
        binder.setAllowedFields(ALLOWED_FIELDS);
    }

    @GetMapping(value = { "/NonConformityConfiguration", "/WorkplanConfiguration", "/PrintedReportsConfiguration",
            "/SampleEntryConfig", "/ResultConfiguration", "/MenuStatementConfig", "/PatientConfiguration",
            "/ValidationConfiguration", "/SiteInformation", "/NextPreviousNonConformityConfiguration",
            "/NextPreviousWorkplanConfiguration", "/NextPreviousPrintedReportsConfiguration",
            "/NextPreviousSampleEntryConfig", "/NextPreviousResultConfiguration", "/NextPreviousMenuStatementConfig",
            "/NextPreviousPatientConfiguration", "/NextPreviousSiteInformation",
            "/NextPreviousValidationConfiguration" }, produces = MediaType.APPLICATION_JSON_VALUE)
    // TODO decide if still needing NextPrevious (functionality is not implemented)
    public SiteInformationForm showSiteInformation(HttpServletRequest request, SiteInformationForm oldForm)
            throws IllegalAccessException, InvocationTargetException, NoSuchMethodException, InstantiationException {
        // protect form from injection arbitrary values on the get step (since csrf is
        // not checked at this stage)
        SiteInformationForm newForm = resetSessionFormToType(oldForm, SiteInformationForm.class);
        setupFormForRequest(newForm, request);

        String id = request.getParameter(ID);

        request.setAttribute(ALLOW_EDITS_KEY, "true");
        request.setAttribute(PREVIOUS_DISABLED, TRUE);
        request.setAttribute(NEXT_DISABLED, TRUE);

        boolean isNew = id == null || "0".equals(id);

        if (!isNew) {
            SiteInformation siteInformation = siteInformationService.get(id);

            request.setAttribute(ID, siteInformation.getId());

            newForm.setParamName(siteInformation.getName());
            newForm.setDescription(getInstruction(siteInformation));
            newForm.setDescriptionTranslated(SiteInformationInstructions.isTranslated(siteInformation));
            newForm.setValue(siteInformation.getValue());
            setLocalizationValues(newForm, siteInformation);
            newForm.setEncrypted(siteInformation.isEncrypted());
            newForm.setValueType(siteInformation.getValueType());
            newForm.setEditable(isEditable(siteInformation));
            newForm.setTag(siteInformation.getTag());
            newForm.setLastupdated(
                    siteInformation.getLastupdated() == null ? null : siteInformation.getLastupdated().getTime());
            // saving a translation leaves the setting's own row untouched
            if ("localization".equals(siteInformation.getTag())) {
                newForm.setLastupdated(localizationService.lastChanged(newForm.getLocalization()));
            }

            if ("dictionary".equals(siteInformation.getValueType())) {
                List<String> dictionaryValues = new ArrayList<>();

                List<Dictionary> dictionaries = dictionaryService
                        .getDictionaryEntriesByCategoryId(siteInformation.getDictionaryCategoryId());

                for (Dictionary dictionary : dictionaries) {
                    dictionaryValues.add(dictionary.getDictEntry());
                }

                newForm.setDictionaryValues(dictionaryValues);
            }
        }

        String domainName = newForm.getSiteInfoDomainName();
        if ("SiteInformation".equals(domainName)) {
            if (isNew) {
                request.setAttribute("key", "siteInformation.add.title");
            } else {
                request.setAttribute("key", "siteInformation.edit.title");
            }
        } else if ("ResultConfiguration".equals(domainName)) {
            if (isNew) {
                request.setAttribute("key", "resultConfiguration.add.title");
            } else {
                request.setAttribute("key", "resultConfiguration.edit.title");
            }
        }

        return (newForm);
    }

    private void setupFormForRequest(SiteInformationForm form, HttpServletRequest request) {
        String path = request.getServletPath();
        if (path.contains("NonConformityConfiguration")) {
            form.setSiteInfoDomainName("non_conformityConfiguration");
            form.setFormName("NonConformityConfigurationForm");
            form.setFormAction("NonConformityConfiguration");

        } else if (path.contains("WorkplanConfiguration")) {
            form.setSiteInfoDomainName("WorkplanConfiguration");
            form.setFormName("WorkplanConfigurationForm");
            form.setFormAction("WorkplanConfiguration");

        } else if (path.contains("PrintedReportsConfiguration")) {
            form.setSiteInfoDomainName("PrintedReportsConfiguration");
            form.setFormName("PrintedReportsConfigurationForm");
            form.setFormAction("PrintedReportsConfiguration");

        } else if (path.contains("SampleEntryConfig")) {
            form.setSiteInfoDomainName("sampleEntryConfig");
            form.setFormName("sampleEntryConfigForm");
            form.setFormAction("SampleEntryConfig");

        } else if (path.contains("ResultConfiguration")) {
            form.setSiteInfoDomainName("ResultConfiguration");
            form.setFormName("resultConfigurationForm");
            form.setFormAction("ResultConfiguration");

        } else if (path.contains("MenuStatementConfig")) {
            form.setSiteInfoDomainName("MenuStatementConfig");
            form.setFormName("MenuStatementConfigForm");
            form.setFormAction("MenuStatementConfig");

        } else if (path.contains("PatientConfiguration")) {
            form.setSiteInfoDomainName("PaitientConfiguration");
            form.setFormName("PatientConfigurationForm");
            form.setFormAction("PatientConfiguration");

        } else if (path.contains("ValidationConfiguration")) {
            form.setSiteInfoDomainName("validationConfig");
            form.setFormName("ValidationConfigurationForm");
            form.setFormAction("ValidationConfiguration");

        } else {
            form.setSiteInfoDomainName("SiteInformation");
            form.setFormName("SiteInformationForm");
            form.setFormAction("SiteInformation");
        }

        form.setCancelAction("Cancel" + form.getFormAction());
    }

    private String getInstruction(SiteInformation siteInformation) {
        return SiteInformationInstructions.describe(siteInformation);
    }

    private void setLocalizationValues(SiteInformationForm form, SiteInformation siteInformation) {
        if ("localization".equals(siteInformation.getTag())) {
            form.setLocalization(localizationService.get(siteInformation.getValue()));
        }
    }

    private Boolean isEditable(SiteInformation siteInformation) {
        if (ACCESSION_NUMBER_PREFIX.endsWith(siteInformation.getName())) {
            return sampleService.getCount() == 0;
        }
        return Boolean.TRUE;
    }

    @PostMapping(value = { "/NonConformityConfiguration", "/WorkplanConfiguration", "/PrintedReportsConfiguration",
            "/SampleEntryConfig", "/ResultConfiguration", "/MenuStatementConfig", "/PatientConfiguration",
            "/ValidationConfiguration", "/SiteInformation" }, consumes = MediaType.APPLICATION_JSON_VALUE)
    public org.springframework.http.ResponseEntity<?> showUpdateSiteInformation(HttpServletRequest request,
            HttpServletResponse response, @RequestBody @Valid SiteInformationForm form, BindingResult result,
            SessionStatus status, RedirectAttributes redirectAttributes) {
        formValidator.validate(form, result);
        if (result.hasErrors()) {
            saveErrors(result);
            return ResponseEntity.badRequest().body(refusalBody(request));
        }
        if (isStale(request.getParameter(ID), form)) {
            return org.springframework.http.ResponseEntity.status(org.springframework.http.HttpStatus.CONFLICT)
                    .body(java.util.Map.of("error", "stale"));
        }
        String forward;

        request.setAttribute(ALLOW_EDITS_KEY, "true");
        request.setAttribute(PREVIOUS_DISABLED, "false");
        request.setAttribute(NEXT_DISABLED, "false");

        String id = request.getParameter(ID);
        boolean isNew = id == null || id.equals("0");

        // N.B. The reason for this branch is that localization does not actually update
        // site information, it updates the
        // localization table
        if ("localization".equals(form.getTag())) {
            String localizationId = form.getValue();
            forward = validateAndUpdateLocalization(request, localizationId, form.getLocalization());
        } else {
            forward = validateAndUpdateSiteInformation(request, response, form, isNew);
        }
        if (FWD_FAIL_INSERT.equals(forward)) {
            return ResponseEntity.badRequest().body(refusalBody(request));
        }
        // makes the changes take effect immediately
        ConfigurationProperties.loadDBValuesIntoConfiguration();
        DisplayListService.getInstance().refreshLists();
        if (FWD_SUCCESS_INSERT.equals(forward)) {
            redirectAttributes.addFlashAttribute(FWD_SUCCESS, true);
            // signal to remove form from session
            status.setComplete();
        }
        return org.springframework.http.ResponseEntity.ok(form);
    }

    /**
     * Why a save stored nothing, as its message key and that message in the user's
     * language. A refused save used to answer 200 with the form, so the page said
     * the setting was saved (OGC-1786: an unreadable list of allowed login
     * characters was refused, and the page still said Saved). The same held for a
     * value the form checks refused (a switch that is neither true nor false, a
     * value with markup), until OGC-1111. A value with markup is named as such:
     * settings take plain text, and the reports print them as typed.
     */
    private Map<String, String> refusalBody(HttpServletRequest request) {
        Errors refused = (Errors) request.getAttribute(Constants.REQUEST_ERRORS);
        ObjectError first = refused == null ? null
                : refused.getAllErrors().stream().filter(error -> error.getCode() != null).findFirst().orElse(null);
        String code = first == null ? "errors.UpdateException" : first.getCode();
        Object[] arguments = first == null ? null : first.getArguments();
        if (SAFE_HTML_CODE.equals(code)) {
            code = MARKUP_REFUSED;
            arguments = null;
        }
        Map<String, String> body = new HashMap<>();
        body.put("errorKey", code);
        body.put("error", MessageUtil.getMessage(code, arguments));
        return body;
    }

    /**
     * Whether the page that sent this save loaded an older version of the setting
     * than the one stored now. A form without a version (older clients) is not
     * checked.
     */
    private boolean isStale(String id, SiteInformationForm form) {
        if (id == null || "0".equals(id)) {
            return false;
        }
        if ("localization".equals(form.getTag())) {
            Long loaded = form.getLastupdated();
            return loaded != null
                    && !loaded.equals(localizationService.lastChanged(localizationService.get(form.getValue())));
        }
        return siteInformationService.changedSince(id, form.getLastupdated());
    }

    private String validateAndUpdateLocalization(HttpServletRequest request, String localizationId,
            Localization newLocalization) {
        Localization localization = localizationService.get(localizationId);
        localization.setSysUserId(getSysUserId(request));
        String forward = FWD_SUCCESS_INSERT;
        if (localizationService.languageChanged(localization, newLocalization)) {
            Errors errors;
            for (Locale locale : newLocalization.getAllActiveLocales()) {
                localization.setLocalizedValue(locale.getLanguage(), newLocalization.getLocalizedValue(locale));
            }
            try {
                localizationService.update(localization);
            } catch (LIMSRuntimeException e) {
                errors = new BaseErrors();
                errors.reject("errors.UpdateException");
                saveErrors(errors);
                forward = FWD_FAIL_INSERT;
            }
        }
        return forward;
    }

    public String validateAndUpdateSiteInformation(HttpServletRequest request, HttpServletResponse response,
            SiteInformationForm form, boolean newSiteInformation) {

        String name = form.getParamName();
        String value = form.getValue();
        Errors errors = new BaseErrors();

        if (!isValid(request, name, value, errors)) {
            return FWD_FAIL_INSERT;
        }

        String forward = FWD_SUCCESS_INSERT;
        SiteInformation siteInformation = new SiteInformation();

        if (newSiteInformation) {
            siteInformation.setName(name);
            siteInformation.setDescription(form.getDescription());
            siteInformation.setValueType("text");
            siteInformation.setEncrypted(form.isEncrypted());
            siteInformation.setDomain(SITE_IDENTITY_DOMAIN);
        } else {
            siteInformation = siteInformationService.get(request.getParameter(ID));
        }

        siteInformation.setValue(value);
        siteInformation.setSysUserId(getSysUserId(request));

        String domainName = form.getSiteInfoDomainName();

        if ("SiteInformation".equals(domainName)) {
            siteInformation.setDomain(SITE_IDENTITY_DOMAIN);
        } else if ("ResultConfiguration".equals(domainName)) {
            siteInformation.setDomain(RESULT_CONFIG_DOMAIN);
        }
        try {
            siteInformationService.persistData(siteInformation, newSiteInformation);
            if (siteInformation.getName().equals(Property.DEFAULT_LANG_LOCALE.getDBName())) {
                localeResolver.setLocale(request, response, Locale.forLanguageTag(siteInformation.getValue()));
            }
        } catch (LIMSRuntimeException e) {
            String errorMsg;
            if (e.getCause() instanceof StaleObjectStateException) {

                errorMsg = "errors.OptimisticLockException";

            } else {
                errorMsg = "errors.UpdateException";
            }

            errors.reject(errorMsg);
            saveErrors(errors);

            // disable previous and next
            request.setAttribute(PREVIOUS_DISABLED, TRUE);
            request.setAttribute(NEXT_DISABLED, TRUE);
            forward = FWD_FAIL_INSERT;
        }
        return forward;
    }

    private boolean isValid(HttpServletRequest request, String name, String value, Errors errors) {
        if (GenericValidator.isBlankOrNull(name)) {
            errors.reject("error.SiteInformation.name.required");
            saveErrors(errors);

            return false;
        }

        if (NameValidator.isCharacterListSetting(name) && !NameValidator.isReadableCharacterList(value)) {
            errors.reject("error.SiteInformation.charset.unreadable", new Object[] { value == null ? "" : value },
                    "error.SiteInformation.charset.unreadable");
            saveErrors(errors);

            return false;
        }

        if ("phone format".equals(name) && !PhoneNumberService.validatePhoneFormat(value)) {
            errors.reject("error.SiteInformation.phone.format");
            saveErrors(errors);

            return false;
        }

        if (("phone format label".equals(name) || "phone international format label".equals(name))
                && !GenericValidator.isBlankOrNull(value) && !PhoneNumberService.validatePhoneFormat(value)) {
            errors.reject("error.SiteInformation.phone.format");
            saveErrors(errors);

            return false;
        }

        if ("phone international validation".equals(name)
                && !PhoneNumberService.validateInternationalPhoneValidation(value)) {
            errors.reject("error.SiteInformation.phone.format");
            saveErrors(errors);

            return false;
        }

        return true;
    }

    @GetMapping(value = { "/CancelNonConformityConfiguration", "/CancelWorkplanConfiguration",
            "/CancelPrintedReportsConfiguration", "/CancelSampleEntryConfig", "/CancelResultConfiguration",
            "/CancelMenuStatementConfig", "/CancelPatientConfiguration", "/CancelValidationConfiguration",
            "/CancelSiteInformation" }, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> cancelSiteInformation(HttpServletRequest request, SessionStatus status) {
        status.setComplete();
        return ResponseEntity.status(HttpStatus.OK).body("Cancellation successful");
    }

    @GetMapping(value = "/labUnit/config", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<java.util.Map<String, Object>> getLabUnitConfig() {
        try {
            java.util.Map<String, Object> config = new java.util.HashMap<>();

            String configuredWorkflow = ConfigurationProperties.getInstance()
                    .getPropertyValue(Property.ORDER_ENTRY_WORKFLOW_TYPE);
            String workflowType = configuredWorkflow != null ? configuredWorkflow : "Both";
            config.put("workflowType", workflowType);
            config.put("labName", ConfigurationProperties.getInstance().getPropertyValue(Property.SiteName));
            config.put("useAccessionNumberValidation", ConfigurationProperties.getInstance()
                    .isPropertyValueEqual(Property.ACCESSION_NUMBER_VALIDATE, "true"));
            config.put("accessionFormat",
                    ConfigurationProperties.getInstance().getPropertyValue(Property.AccessionFormat));

            return ResponseEntity.ok(config);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    @Override
    protected String findLocalForward(String forward) {
        String pathNoSuffix = URLUtil.getReourcePathFromRequest(request);
        if (FWD_SUCCESS.equals(forward)) {
            return "siteInformationDefinition";
        } else if (FWD_FAIL.equals(forward)) {
            return "redirect:/MasterListsPage";
        } else if (FWD_SUCCESS_INSERT.equals(forward)) {
            String url = pathNoSuffix + "Menu";
            return "redirect:" + url;
        } else if (FWD_FAIL_INSERT.equals(forward)) {
            String url = pathNoSuffix;
            return "redirect:" + url;
        } else if (FWD_CANCEL.equals(forward)) {
            String prefix = "Cancel";
            String url = pathNoSuffix.substring(pathNoSuffix.indexOf(prefix) + prefix.length()) + "Menu";
            return "redirect:" + url;
        } else {
            return "PageNotFound";
        }
    }

    @Override
    protected String getPageTitleKey() {
        return (String) request.getAttribute("key");
    }

    @Override
    protected String getPageSubtitleKey() {
        return (String) request.getAttribute("key");
    }
}
