package org.openelisglobal.common.rest;

import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.validator.GenericValidator;
import org.apache.logging.log4j.core.util.KeyValuePair;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.formfields.FormFields;
import org.openelisglobal.common.rest.provider.bean.TestDisplayBean;
import org.openelisglobal.common.rest.provider.form.DisplayListPagingForm;
import org.openelisglobal.common.rest.util.DisplayListPaging;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.common.util.LabelValuePair;
import org.openelisglobal.common.util.StringUtil;
import org.openelisglobal.common.valueholder.BaseObject;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.person.service.PersonService;
import org.openelisglobal.person.valueholder.Person;
import org.openelisglobal.project.service.ProjectService;
import org.openelisglobal.project.valueholder.Project;
import org.openelisglobal.provider.service.ProviderService;
import org.openelisglobal.provider.valueholder.Provider;
import org.openelisglobal.reports.action.implementation.ExportStudyProjectByDate;
import org.openelisglobal.reports.action.implementation.ExportTrendsByDate;
import org.openelisglobal.result.service.ResultEntryAcknowledgementService;
import org.openelisglobal.role.service.RoleService;
import org.openelisglobal.role.valueholder.Role;
import org.openelisglobal.siteinformation.service.SiteInformationService;
import org.openelisglobal.siteinformation.valueholder.SiteInformation;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.storage.service.SampleItemStorageStatus;
import org.openelisglobal.systemuser.controller.UnifiedSystemUserController;
import org.openelisglobal.systemuser.service.UserService;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.service.TestServiceImpl;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.testresult.service.TestResultService;
import org.openelisglobal.testresult.valueholder.TestResult;
import org.openelisglobal.testresultcomponent.service.TestResultComponentService;
import org.openelisglobal.testresultcomponent.valueholder.TestResultComponent;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.openelisglobal.validation.constraintvalidator.NameValidator;
import org.openelisglobal.validation.constraintvalidator.NameValidator.NameType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ResolvableType;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

@Controller
@RequestMapping(value = "/rest/")
public class DisplayListController extends BaseRestController {
    /**
     * The characters the site allows in a login name (site information
     * userNameCharset, a regular-expression character class), as the server checks
     * it on save, so the user form states and checks the same rule (OGC-1786).
     */
    static final String USER_NAME_CHARSET = "USER_NAME_CHARSET";

    @Value("${org.itech.login.saml:false}")
    private Boolean useSAML;

    @Value("${org.itech.login.saml.loginpage:true}")
    private Boolean useSamlLoginPage;

    @Value("${org.itech.login.oauth:false}")
    private Boolean useOAUTH;

    @Value("${org.itech.login.form:true}")
    private Boolean useFormLogin;

    @Autowired
    private ProviderService providerService;

    @Autowired
    private ResultEntryAcknowledgementService acknowledgementService;

    @Autowired
    private PersonService personService;

    @Autowired
    private UserService userService;

    @Autowired
    protected TestService testService;

    @Autowired
    private RoleService roleService;

    @Autowired
    TypeOfSampleService typeOfSampleService;

    @Autowired
    TestSectionService testSectionService;

    @Autowired
    private LocalizationService localizationService;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private SiteInformationService siteInformationService;

    @Autowired
    private TestResultService testResultService;

    @Autowired
    private TestResultComponentService testResultComponentService;

    @Autowired
    DictionaryService dictionaryService;

    @Autowired(required = false)
    private ClientRegistrationRepository clientRegistrationRepository;
    private static String authorizationRequestBaseUri = "oauth2/authorization";
    Map<String, String> oauth2AuthenticationUrls = new HashMap<>();

    private static boolean HAS_NFS_PANEL = false;

    static {
        HAS_NFS_PANEL = ConfigurationProperties.getInstance().isPropertyValueEqual(Property.CONDENSE_NFS_PANEL, "true");
    }

    protected static List<Integer> statusList;
    protected static List<String> nfsTestIdList;

    /**
     * The localized text behind a localization id, or "" when the id is blank or
     * unknown (the shipped default for a label setting is "-1").
     */
    private String localizedOrBlank(String localizationId) {
        if (GenericValidator.isBlankOrNull(localizationId)) {
            return "";
        }
        try {
            return StringUtil.blankIfNull(localizationService.getLocalizedValueById(localizationId));
        } catch (RuntimeException e) {
            return "";
        }
    }

    private String escapeRegexChars(String regex) {
        // TODO Auto-generated method stub
        return regex;
    }

    // Manually create an instance of ExportTrendsByDate
    private ExportTrendsByDate exportTrendsByDate = new ExportTrendsByDate();

    @Autowired
    private ProjectService projectService; // Inject the ProjectService

    @GetMapping(value = "projects", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('REPORTS', 'ADMIN')")
    @ResponseBody
    public List<IdValuePair> getProjects() {
        List<Project> projectList = projectService.getAllProjects(); // Assuming a method in ProjectService to fetch all
                                                                     // projects
        List<IdValuePair> projects = new ArrayList<>();

        // Convert Project objects to IdValuePair and add to the list
        for (Project project : projectList) {
            projects.add(new IdValuePair(project.getId(), project.getProjectName()));
        }

        return projects;
    }

    /** The studies the general export by date can write (CIStudyExport). */
    @GetMapping(value = "studyprojects", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('REPORTS', 'ADMIN')")
    @ResponseBody
    public List<IdValuePair> getStudyExportProjects() {
        List<IdValuePair> projectList = new ArrayList<>();
        new ExportStudyProjectByDate().getProjectList()
                .forEach(project -> projectList.add(new IdValuePair(project.getId(), project.getProjectName())));
        return projectList;
    }

    @GetMapping(value = "trendsprojects", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('REPORTS', 'ADMIN')")
    @ResponseBody
    public List<IdValuePair> getTempProjects() {
        // Use the manually created instance of ExportTrendsByDate
        List<Project> projects = exportTrendsByDate.getProjectList();
        List<IdValuePair> projectList = new ArrayList<>();
        projects.forEach(project -> {
            projectList.add(new IdValuePair(project.getId(), project.getProjectName()));
        });
        return projectList;
    }

    @PostConstruct
    private void initialize() {
        if (statusList == null) {
            statusList = new ArrayList<>();
            statusList.add(Integer
                    .parseInt(SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.NotStarted)));
            statusList.add(Integer.parseInt(
                    SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.BiologistRejected)));
            statusList.add(Integer.parseInt(
                    SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.TechnicalRejected)));
            statusList.add(Integer.parseInt(
                    SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.NonConforming_depricated)));
        }

        if (nfsTestIdList == null) {
            nfsTestIdList = new ArrayList<>();
            nfsTestIdList.add(getTestId("GB"));
            nfsTestIdList.add(getTestId("Neut %"));
            nfsTestIdList.add(getTestId("Lymph %"));
            nfsTestIdList.add(getTestId("Mono %"));
            nfsTestIdList.add(getTestId("Eo %"));
            nfsTestIdList.add(getTestId("Baso %"));
            nfsTestIdList.add(getTestId("GR"));
            nfsTestIdList.add(getTestId("Hb"));
            nfsTestIdList.add(getTestId("HCT"));
            nfsTestIdList.add(getTestId("VGM"));
            nfsTestIdList.add(getTestId("TCMH"));
            nfsTestIdList.add(getTestId("CCMH"));
            nfsTestIdList.add(getTestId("PLQ"));
        }
    }

    protected String getTestId(String testName) {
        Test test = testService.getTestByLocalizedName(testName);
        if (test == null) {
            test = new Test();
        }
        return test.getId();
    }

    protected List<IdValuePair> adjustNFSTests(List<IdValuePair> allTestsList) {
        List<IdValuePair> adjustedList = new ArrayList<>(allTestsList.size());
        for (IdValuePair idValuePair : allTestsList) {
            if (!nfsTestIdList.contains(idValuePair.getId())) {
                adjustedList.add(idValuePair);
            }
        }
        // add NFS to the list
        adjustedList.add(new IdValuePair("NFS", "NFS"));
        return adjustedList;
    }

    protected boolean allNFSTestsRequested(List<String> testIdList) {
        return (testIdList.containsAll(nfsTestIdList));
    }

    @GetMapping(value = "displayList/{listType}", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("isAuthenticated()")
    @ResponseBody
    public List<IdValuePair> getDisplayList(@PathVariable DisplayListService.ListType listType) {
        return DisplayListService.getInstance().getFreshList(listType);
    }

    @GetMapping(value = "paginatedDisplayList/{listType}", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("isAuthenticated()")
    @ResponseBody
    public DisplayListPagingForm getPaginatedDisplayList(HttpServletRequest request,
            @PathVariable DisplayListService.ListType listType)
            throws IllegalAccessException, InvocationTargetException, NoSuchMethodException {
        DisplayListPagingForm displayListform = new DisplayListPagingForm();
        DisplayListPaging paging = new DisplayListPaging();
        List<IdValuePair> displayItems = new ArrayList<>();
        String requestedPage = request.getParameter("page");
        if (GenericValidator.isBlankOrNull(requestedPage)) {
            displayItems = DisplayListService.getInstance().getFreshList(listType);

            paging.setDatabaseResults(request, displayListform, displayItems);
        } else {
            int requestedPageNumber = Integer.parseInt(requestedPage);
            paging.page(request, displayListform, requestedPageNumber);
        }
        return displayListform;
    }

    @Autowired
    private org.openelisglobal.testmethod.service.TestMethodService testMethodService;

    public static class MethodsForTestResponse {
        public List<IdValuePair> methods;
        public String defaultMethodId;

        public MethodsForTestResponse(List<IdValuePair> methods, String defaultMethodId) {
            this.methods = methods;
            this.defaultMethodId = defaultMethodId;
        }
    }

    /**
     * Returns the active methods linked to the given test, A to Z, plus the default
     * method id. Falls back to every active method, A to Z (no default), if the
     * test has no active links.
     */
    @GetMapping(value = "methods-for-test/{testId}", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("isAuthenticated()")
    @ResponseBody
    public MethodsForTestResponse getMethodsForTest(@PathVariable String testId) {
        List<IdValuePair> linked = testMethodService.getMethodDisplayListForTest(testId);
        return new MethodsForTestResponse(testMethodService.getMethodChoicesForTest(testId),
                linked == null ? null : testMethodService.getDefaultMethodId(testId));
    }

    @GetMapping(value = "tests-by-sample", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("isAuthenticated()")
    @ResponseBody
    public List<IdValuePair> getTestsBySample(@RequestParam String sampleType) {
        List<IdValuePair> tests = new ArrayList<>();
        List<Test> testList = new ArrayList<>();
        if (StringUtils.isNotBlank(sampleType)) {
            testList = typeOfSampleService.getActiveTestsBySampleTypeId(sampleType, false);
        } else {
            return tests;
        }

        testList.forEach(test -> {
            tests.add(new IdValuePair(test.getId(), TestServiceImpl.getLocalizedTestNameWithType(test)));
        });
        return tests;
    }

    @GetMapping(value = "configuration-properties", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("isAuthenticated()")
    @ResponseBody
    public Map<String, Object> getConfigurationProperties() {
        SiteInformation DEFAULT_SITE_INFORATION = new SiteInformation();
        String DEFAULT_REGEX = "0-9a-z .'_@-";
        DEFAULT_SITE_INFORATION.setValue(DEFAULT_REGEX);
        String FIRST_NAME_REGEX = "^[" + escapeRegexChars(
                siteInformationService.getMatch("name", "firstNameCharset").orElse(DEFAULT_SITE_INFORATION).getValue())
                + "]*$";
        String LAST_NAME_REGEX = "^[" + escapeRegexChars(
                siteInformationService.getMatch("name", "lastNameCharset").orElse(DEFAULT_SITE_INFORATION).getValue())
                + "]*$";
        Map<String, Object> configs = getOpenConfigurationProperties();

        configs.put(Property.allowResultRejection.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.allowResultRejection));
        configs.put(Property.SHOW_FAX_FIELDS.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.SHOW_FAX_FIELDS));
        configs.put(Property.TRACK_PATIENT_PAYMENT.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.TRACK_PATIENT_PAYMENT));
        configs.put(Property.USE_BILLING_REFERENCE_NUMBER.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.USE_BILLING_REFERENCE_NUMBER));
        configs.put(Property.BILLING_REFERENCE_NUMBER_LABEL.toString(), localizedOrBlank(
                ConfigurationProperties.getInstance().getPropertyValue(Property.BILLING_REFERENCE_NUMBER_LABEL)));

        configs.put(Property.AccessionFormat.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.AccessionFormat));
        configs.put(Property.USE_ALPHANUM_ACCESSION_PREFIX.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.USE_ALPHANUM_ACCESSION_PREFIX));
        configs.put(Property.ALERT_FOR_INVALID_RESULTS.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.ALERT_FOR_INVALID_RESULTS));
        configs.put(Property.customCriticalMessage.toString(),
                StringUtil.blankIfNull(acknowledgementService.getCustomCriticalMessage()));
        configs.put(Property.DEFAULT_DATE_LOCALE.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.DEFAULT_DATE_LOCALE));
        configs.put(Property.UseExternalPatientInfo.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.UseExternalPatientInfo));
        configs.put(Property.DEFAULT_ORDER_LABEL_PRINTED.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.DEFAULT_ORDER_LABEL_PRINTED));
        configs.put(Property.MAX_ORDER_LABEL_PRINTED.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.MAX_ORDER_LABEL_PRINTED));
        configs.put(Property.DEFAULT_SPECIMEN_LABEL_PRINTED.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.DEFAULT_SPECIMEN_LABEL_PRINTED));
        configs.put(Property.MAX_SPECIMEN_LABEL_PRINTED.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.MAX_SPECIMEN_LABEL_PRINTED));
        configs.put("DEFAULT_PAGE_SIZE",
                ConfigurationProperties.getInstance().getPropertyValue("page.defaultPageSize"));
        configs.put("FIRST_NAME_REGEX", FIRST_NAME_REGEX);
        configs.put("LAST_NAME_REGEX", LAST_NAME_REGEX);
        configs.put(USER_NAME_CHARSET, NameValidator.allowedCharacters(NameType.USERNAME));
        configs.put(Property.USE_NEW_ADDRESS_HIERARCHY.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.USE_NEW_ADDRESS_HIERARCHY));
        configs.put(Property.PATIENT_NATIONAL_ID_REQUIRED.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.PATIENT_NATIONAL_ID_REQUIRED));
        configs.put(Property.PATIENT_SEX_REQUIRED.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.PATIENT_SEX_REQUIRED));
        configs.put(Property.PATIENT_AGE_REQUIRED.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.PATIENT_AGE_REQUIRED));
        configs.put(Property.PATIENT_ALIAS_ENABLED.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.PATIENT_ALIAS_ENABLED));
        configs.put(Property.PATIENT_ALIAS_LABEL.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.PATIENT_ALIAS_LABEL));
        configs.put(Property.PATIENT_ID_DOCUMENTS_LABEL.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.PATIENT_ID_DOCUMENTS_LABEL));
        configs.put(Property.REQUESTER_REQUIRED.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.REQUESTER_REQUIRED));
        configs.put(Property.notesRequiredForModifyResults.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.notesRequiredForModifyResults));
        configs.put(Property.roleRequiredForModifyResults.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.roleRequiredForModifyResults));
        configs.put(Property.ALLOW_BULK_RELEASE_CLEAR.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.ALLOW_BULK_RELEASE_CLEAR));
        configs.put(Property.RETEST_NOTE_REQUIRED.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.RETEST_NOTE_REQUIRED));
        configs.put(Property.QC_FAIL_BLOCKS_VALIDATION.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.QC_FAIL_BLOCKS_VALIDATION));
        // The case view's stage rail renders a stage the deployment has switched off
        // as not applicable rather than hiding it (FR-2.3).
        configs.put(Property.PATHOLOGY_STAGE_DECALCIFICATION_ENABLED.toString(), ConfigurationProperties.getInstance()
                .getPropertyValue(Property.PATHOLOGY_STAGE_DECALCIFICATION_ENABLED));
        configs.put(Property.PATHOLOGY_STAGE_PROCESSING_ENABLED.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.PATHOLOGY_STAGE_PROCESSING_ENABLED));
        configs.put(Property.PATHOLOGY_STAGE_EMBEDDING_ENABLED.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.PATHOLOGY_STAGE_EMBEDDING_ENABLED));
        configs.put(Property.PATHOLOGY_STAGE_MICROTOMY_ENABLED.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.PATHOLOGY_STAGE_MICROTOMY_ENABLED));
        configs.put(Property.PATHOLOGY_STAGE_STAINING_ENABLED.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.PATHOLOGY_STAGE_STAINING_ENABLED));
        configs.put(Property.PATHOLOGY_STAGE_COVERSLIPPING_ENABLED.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.PATHOLOGY_STAGE_COVERSLIPPING_ENABLED));
        configs.put(Property.PATHOLOGY_STAGE_UNDER_REVIEW_ENABLED.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.PATHOLOGY_STAGE_UNDER_REVIEW_ENABLED));
        configs.put(Property.PATHOLOGY_SCAN_VERIFICATION_REQUIRED.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.PATHOLOGY_SCAN_VERIFICATION_REQUIRED));
        // Required-field settings the order-entry lanes must honour. These have
        // always existed as FormFields, consulted only by the legacy JSP screens,
        // so the React lanes silently overrode what every shipped profile sets.
        configs.put(Property.CONSENT_REQUIRED_FOR_COLLECTION.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.CONSENT_REQUIRED_FOR_COLLECTION));
        configs.put(FormFields.Field.PatientRequired.name(),
                String.valueOf(FormFields.getInstance().useField(FormFields.Field.PatientRequired)));
        configs.put(FormFields.Field.SampleEntryReferralSiteNameRequired.name(), String
                .valueOf(FormFields.getInstance().useField(FormFields.Field.SampleEntryReferralSiteNameRequired)));
        return configs;
    }

    // these are fetched before login
    @GetMapping(value = "open-configuration-properties", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("permitAll()")
    @ResponseBody
    public Map<String, Object> getOpenConfigurationProperties() {
        Map<String, Object> configs = new HashMap<>();
        configs.put(Property.restrictFreeTextProviderEntry.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.restrictFreeTextProviderEntry));
        configs.put(Property.restrictFreeTextRequestorEntry.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.restrictFreeTextRequestorEntry));
        configs.put(Property.restrictFreeTextRefSiteEntry.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.restrictFreeTextRefSiteEntry));
        configs.put(Property.restrictFreeTextSampSiteEntry.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.restrictFreeTextSampSiteEntry));
        configs.put(Property.PHONE_FORMAT.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.PHONE_FORMAT));
        configs.put(Property.PHONE_FORMAT_LABEL.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.PHONE_FORMAT_LABEL));
        configs.put(Property.PHONE_INTERNATIONAL_VALIDATION.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.PHONE_INTERNATIONAL_VALIDATION));
        configs.put(Property.PHONE_INTERNATIONAL_FORMAT_LABEL.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.PHONE_INTERNATIONAL_FORMAT_LABEL));
        configs.put(Property.DEFAULT_NATIONALITY.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.DEFAULT_NATIONALITY));
        // The login page is translated too, so the UI needs this before it has a
        // session — hence the open endpoint rather than the authenticated one.
        configs.put(Property.OVERRIDE_DEFAULT_TRANSLATION.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.OVERRIDE_DEFAULT_TRANSLATION));
        configs.put(Property.releaseNumber.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.releaseNumber));
        configs.put(Property.ACCESSION_NUMBER_VALIDATE.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.ACCESSION_NUMBER_VALIDATE));
        configs.put(Property.AUTOFILL_COLLECTION_DATE.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.AUTOFILL_COLLECTION_DATE));
        configs.put(Property.ACCEPT_EXTERNAL_ORDERS.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.ACCEPT_EXTERNAL_ORDERS));
        configs.put("currentDateAsText", DateUtil.getCurrentDateAsText());
        configs.put("currentTimeAsText", DateUtil.getCurrentTimeAsText());
        configs.put(Property.BANNER_TEXT.toString(), localizationService
                .getLocalizedValueById(ConfigurationProperties.getInstance().getPropertyValue(Property.BANNER_TEXT)));
        SiteInformation studyManagementTab = siteInformationService.getSiteInformationByName("Study Management tab");
        configs.put("studyManagementTab", studyManagementTab != null ? studyManagementTab.getValue() : "false");
        configs.put("useSaml", useSAML ? "true" : "false");
        configs.put("useSamlLoginPage", useSamlLoginPage ? "true" : "false");
        configs.put("useOauth", useOAUTH ? "true" : "false");
        if (useOAUTH) {
            ResolvableType type = ResolvableType.forInstance(clientRegistrationRepository).as(Iterable.class);
            if (type != ResolvableType.NONE && ClientRegistration.class.isAssignableFrom(type.resolveGenerics()[0])) {
                @SuppressWarnings("unchecked")
                Iterable<ClientRegistration> clientRegistrations = (Iterable<ClientRegistration>) clientRegistrationRepository;
                clientRegistrations.forEach(registration -> oauth2AuthenticationUrls.put(registration.getClientName(),
                        authorizationRequestBaseUri + "/" + registration.getRegistrationId()));
            }
            configs.put("oauthUrls",
                    oauth2AuthenticationUrls.entrySet().stream().map(e -> new KeyValuePair(e.getKey(), e.getValue())));
        }
        configs.put("useFormLogin", useFormLogin ? "true" : "false");
        configs.put(Property.SUBJECT_ON_WORKPLAN.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.SUBJECT_ON_WORKPLAN));
        configs.put(Property.NEXT_VISIT_DATE_ON_WORKPLAN.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.NEXT_VISIT_DATE_ON_WORKPLAN));
        configs.put(Property.configurationName.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.configurationName));
        configs.put(Property.REQUIRE_LAB_UNIT_AT_LOGIN.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.REQUIRE_LAB_UNIT_AT_LOGIN));
        configs.put(Property.ENABLE_CLIENT_REGISTRY.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.ENABLE_CLIENT_REGISTRY));
        configs.put(Property.GPS_ENABLED.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.GPS_ENABLED));
        configs.put(Property.PATIENT_GPS_CAPTURE_ENABLED.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.PATIENT_GPS_CAPTURE_ENABLED));
        configs.put(Property.GPS_ACCURACY_METERS.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.GPS_ACCURACY_METERS));
        configs.put(Property.GPS_TIMEOUT_SECONDS.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.GPS_TIMEOUT_SECONDS));
        configs.put(Property.EQA_ENABLED.toString(),
                ConfigurationProperties.getInstance().getPropertyValue(Property.EQA_ENABLED));
        return configs;
    }

    @GetMapping(value = "practitioner", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('RECEPTION', 'ADMIN')")
    @ResponseBody
    public Provider getProviderInformation(@RequestParam String providerId) {
        if (providerId != null) {
            Person person = personService.getPersonById(providerId);
            Provider provider = providerService.getProviderByPerson(person);
            return provider;
        }
        return null;
    }

    @GetMapping(value = "test-list", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("isAuthenticated()")
    @ResponseBody
    public List<IdValuePair> getTestDropdownList(HttpServletRequest request) {
        List<IdValuePair> testList = userService.getAllDisplayUserTestsByLabUnit(getSysUserId(request),
                Constants.ROLE_RESULTS);

        if (HAS_NFS_PANEL) {
            testList = adjustNFSTests(testList);
        }
        Collections.sort(testList, new ValueComparator());
        return testList;
    }

    /**
     * OGC-189 (M2): every consumer of this endpoint is a <em>viewer</em> control —
     * the Workplan test-section picker, the Results and Validation search filters,
     * the by-unit report selectors and the dashboard — so it lists
     * {@code isActive OR hasContent}. A lab unit switched off with analyses still
     * in flight stays selectable until that work is finished, then drops out on its
     * own; it never widens what the user is authorized to see.
     *
     * <p>
     * Choosers ("assign this test to a lab unit") must not use this endpoint.
     */
    @GetMapping(value = "user-test-sections/{roleName}", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("isAuthenticated()")
    @ResponseBody
    public List<IdValuePair> createUserTestSectionsList(HttpServletRequest request, @PathVariable String roleName) {
        if (roleName.equals("ALL")) {
            return userService.getUserViewerTestSections(getSysUserId(request), null);
        } else {
            Role role = roleService.getRoleByName(roleName);
            if (role == null) {
                return new ArrayList<>();
            }
            String resultsRoleId = role.getId();
            return userService.getUserViewerTestSections(getSysUserId(request), resultsRoleId);
        }
    }

    @GetMapping(value = "analysis-status-types", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("isAuthenticated()")
    @ResponseBody
    public List<IdValuePair> getAnalysisStatusTypes() {

        List<IdValuePair> list = new ArrayList<>();
        list.add(new IdValuePair("0", ""));

        list.add(new IdValuePair(SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.NotStarted),
                SpringContext.getBean(IStatusService.class).getStatusName(AnalysisStatus.NotStarted)));
        list.add(new IdValuePair(SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Canceled),
                SpringContext.getBean(IStatusService.class).getStatusName(AnalysisStatus.Canceled)));
        list.add(new IdValuePair(
                SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.TechnicalAcceptance),
                SpringContext.getBean(IStatusService.class).getStatusName(AnalysisStatus.TechnicalAcceptance)));
        list.add(new IdValuePair(
                SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.TechnicalRejected),
                SpringContext.getBean(IStatusService.class).getStatusName(AnalysisStatus.TechnicalRejected)));
        list.add(new IdValuePair(
                SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.BiologistRejected),
                SpringContext.getBean(IStatusService.class).getStatusName(AnalysisStatus.BiologistRejected)));
        // OGC-811 gallery parity: Finalized was missing, so finalized analyses
        // rendered as a bare status id on the unified worklist
        list.add(new IdValuePair(SpringContext.getBean(IStatusService.class).getStatusID(AnalysisStatus.Finalized),
                SpringContext.getBean(IStatusService.class).getStatusName(AnalysisStatus.Finalized)));

        return list;
    }

    @GetMapping(value = "sample-status-types", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("isAuthenticated()")
    @ResponseBody
    public List<IdValuePair> getSampleStatusTypes() {

        List<IdValuePair> list = new ArrayList<>();
        list.add(new IdValuePair("0", ""));

        list.add(new IdValuePair(
                SpringContext.getBean(IStatusService.class).getStatusID(StatusService.OrderStatus.Entered),
                SpringContext.getBean(IStatusService.class).getStatusName(StatusService.OrderStatus.Entered)));
        list.add(new IdValuePair(
                SpringContext.getBean(IStatusService.class).getStatusID(StatusService.OrderStatus.Started),
                SpringContext.getBean(IStatusService.class).getStatusName(StatusService.OrderStatus.Started)));

        return list;
    }

    /**
     * Get sample item status types for filtering (specs/001-sample-storage/spec.md
     * FR-056) Returns user-friendly status names (active, disposed, cancelled,
     * rejected) for sample item filtering; see SampleItemStorageStatus
     */
    @GetMapping(value = "sample-item-status-types", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("isAuthenticated()")
    @ResponseBody
    public List<IdValuePair> getSampleItemStatusTypes() {
        List<IdValuePair> list = new ArrayList<>();
        list.add(new IdValuePair("", "All"));
        list.add(new IdValuePair(SampleItemStorageStatus.ACTIVE, "Active"));
        list.add(new IdValuePair(SampleItemStorageStatus.DISPOSED, "Disposed"));
        list.add(new IdValuePair(SampleItemStorageStatus.CANCELLED, "Cancelled"));
        list.add(new IdValuePair(SampleItemStorageStatus.REJECTED, "Rejected"));
        return list;
    }

    class ValueComparator implements Comparator<IdValuePair> {

        @Override
        public int compare(IdValuePair p1, IdValuePair p2) {
            return p1.getValue().toUpperCase().compareTo(p2.getValue().toUpperCase());
        }
    }

    @GetMapping(value = "departments-for-site", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('RECEPTION', 'REPORTS', 'ADMIN')")
    @ResponseBody
    public List<IdValuePair> getDepartmentsForReferingSite(@RequestParam String refferingSiteId) {

        List<IdValuePair> list = new ArrayList<>();
        List<Organization> departments = organizationService.getOrganizationsByParentId(refferingSiteId).stream()
                .filter(org -> org.getIsActive().equals(IActionConstants.YES)).collect(Collectors.toList());
        departments.forEach(d -> {
            list.add(new IdValuePair(d.getId(), d.getOrganizationName()));
        });

        return list;
    }

    @GetMapping(value = "test-display-beans", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseBody
    public List<TestDisplayBean> getTestBeansBySample(@RequestParam(required = false) String sampleType) {
        return getTestBeansForSample(sampleType);
    }

    @GetMapping(value = "test-display-beans-map", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseBody
    public Map<String, List<TestDisplayBean>> getTestBeansMap(@RequestParam(required = false) String samplesTypes) {

        List<String> samplesList = new ArrayList<>();
        if (StringUtils.isNotBlank(samplesTypes)) {
            samplesList = Arrays.asList(samplesTypes.split(","));
        }
        Set<String> sampleSet = new HashSet<>(samplesList);
        Map<String, List<TestDisplayBean>> testBeanMap = new HashMap<>();

        sampleSet.forEach(sampleType -> {
            testBeanMap.put(sampleType, getTestBeansForSample(sampleType));
        });
        return testBeanMap;
    }

    private List<TestDisplayBean> getTestBeansForSample(String sampleType) {

        List<TestDisplayBean> testItems = new ArrayList<>();
        List<Test> testList = new ArrayList<>();
        if (StringUtils.isNotBlank(sampleType)) {
            testList = typeOfSampleService.getActiveTestsBySampleTypeId(sampleType, true);
        } else {
            return testItems;
        }

        for (Test test : testList) {
            TestDisplayBean testDisplayBean = new TestDisplayBean(test.getId(),
                    TestServiceImpl.getLocalizedTestNameWithType(test), testService.getResultType(test));
            List<IdValuePair> resultList = new ArrayList<>();
            Map<String, List<IdValuePair>> optionsByComponent = new HashMap<>();
            List<TestResult> results = testResultService.getActiveTestResultsByTest(test.getId());
            results.forEach(result -> {
                String type = result.getTestResultType();
                if (result.getValue() != null && ("D".equals(type) || "M".equals(type) || "C".equals(type))) {
                    Dictionary dict = dictionaryService.getDictionaryById(result.getValue());
                    if (dict != null) {
                        IdValuePair option = new IdValuePair(dict.getId(), dict.getLocalizedName());
                        resultList.add(option);
                        if (StringUtils.isNotBlank(result.getComponentId())) {
                            optionsByComponent.computeIfAbsent(result.getComponentId(), k -> new ArrayList<>())
                                    .add(option);
                        }
                    }
                }
            });
            testDisplayBean.setResultList(resultList);
            // A test can report several result types at once - a coded
            // interpretation beside numeric Ct values - so the rule builders
            // are told what each component reports rather than being left to
            // read the primary's type as the whole test's.
            testDisplayBean.setComponents(componentBeansFor(test, testDisplayBean.getResultType(), optionsByComponent));
            testItems.add(testDisplayBean);

            Collections.sort(testItems, new Comparator<TestDisplayBean>() {

                @Override
                public int compare(TestDisplayBean o1, TestDisplayBean o2) {
                    return o1.getValue().compareTo(o2.getValue());
                }
            });
        }
        return testItems;

    }

    /**
     * The test's components with the result type each one reports. A component that
     * declares none reports the test's own type, which is what a single-component
     * test has always done; a test with no components at all yields an empty list
     * and callers fall back to the test-level type.
     *
     * <p>
     * Each carries the coded values configured against it. The test-level list is
     * every component's merged together, which cannot say which options belong to
     * the component a rule actually names.
     */
    private List<TestDisplayBean.ComponentBean> componentBeansFor(Test test, String testLevelType,
            Map<String, List<IdValuePair>> optionsByComponent) {
        List<TestDisplayBean.ComponentBean> beans = new ArrayList<>();
        List<TestResultComponent> components = testResultComponentService.getActiveComponentsByTestId(test.getId());
        if (components == null) {
            return beans;
        }
        for (TestResultComponent component : components) {
            String label = StringUtils.isNotBlank(component.getLocalizedLabel()) ? component.getLocalizedLabel()
                    : component.getCode();
            String type = StringUtils.isNotBlank(component.getResultType()) ? component.getResultType() : testLevelType;
            beans.add(new TestDisplayBean.ComponentBean(component.getId(), label, type, component.getIsPrimary(),
                    optionsByComponent.get(component.getId())));
        }
        return beans;
    }

    @GetMapping(value = "systemroles", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseBody
    public List<LabelValuePair> getRoles(@RequestParam(required = false) String sampleType) {
        return roleService.getAllActiveRoles().stream().filter(r -> !r.getGroupingRole())
                .map(r -> new LabelValuePair(r.getDescription(), r.getName())).collect(Collectors.toList());
    }

    @GetMapping(value = "systemroles-testsections", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseBody
    public List<LabelValuePair> getRolesWithTestSections() {
        List<LabelValuePair> rolesWithTestSections = new ArrayList<>();
        String globalParentRoleId = roleService.getRoleByName(Constants.GLOBAL_ROLES_GROUP).getId();
        String labUnitRoleId = roleService.getRoleByName(Constants.LAB_ROLES_GROUP).getId();
        List<TestSection> testSections = testSectionService.getAllActiveTestSections();

        List<Role> roles = roleService.getAllActiveRoles();
        List<Role> globalRoles = roles.stream().filter(role -> globalParentRoleId.equals(role.getGroupingParent()))
                .collect(Collectors.toList());
        List<Role> labUnitRoles = roles.stream().filter(role -> labUnitRoleId.equals(role.getGroupingParent()))
                .collect(Collectors.toList());
        rolesWithTestSections.addAll(
                globalRoles.stream().map(r -> new LabelValuePair(r.getDescription(), "oeg-" + r.getName().trim()))
                        .collect(Collectors.toList()));

        rolesWithTestSections.addAll(labUnitRoles.stream()
                .map(r -> new LabelValuePair(r.getDescription(),
                        "oeg-" + r.getName().trim() + "-" + UnifiedSystemUserController.ALL_LAB_UNITS))
                .collect(Collectors.toList()));
        testSections.forEach(e -> rolesWithTestSections.addAll(labUnitRoles.stream()
                .map(r -> new LabelValuePair(r.getDescription(),
                        "oeg-" + r.getName().trim() + "-" + e.getTestSectionName().trim()))
                .collect(Collectors.toList())));
        return rolesWithTestSections;
    }

    /**
     * The entries of a dictionary category still in use, for a picker.
     *
     * <p>
     * They come in the category's own sort order, so a shipped list such as the
     * pathology stains keeps the order it was shipped in, H&E first. Entries with
     * the same sort order, or with none, which come last, keep the order by name
     * this endpoint always gave, so a category that carries no sort order at all,
     * such as the tissue types a laboratory adds, reads as it did.
     *
     * @param categoryName the dictionary category name
     * @return list of id/value pairs
     */
    @GetMapping(value = "dictionary/category/{categoryName}", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("isAuthenticated()")
    @ResponseBody
    public List<IdValuePair> getDictionaryByCategory(@PathVariable String categoryName) {
        List<Dictionary> entries = new ArrayList<>(
                dictionaryService.getActiveSortedEntriesByCategoryName(categoryName));
        BaseObject.sortByLocalizedName(entries);
        // A stable sort, so entries of one sort order keep the order by name.
        entries.sort(Comparator.comparing(Dictionary::getSortOrder, Comparator.nullsLast(Comparator.naturalOrder())));
        List<IdValuePair> result = new ArrayList<>();
        for (Dictionary entry : entries) {
            result.add(new IdValuePair(entry.getId(), entry.getLocalizedName()));
        }
        return result;
    }
}
