package org.openelisglobal.admin.controller;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import org.apache.commons.lang3.StringUtils;
import org.openelisglobal.admin.form.LabNumberManagementForm;
import org.openelisglobal.common.provider.validation.AccessionNumberValidatorFactory.AccessionFormat;
import org.openelisglobal.common.provider.validation.LabNumberTemplateEngine;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.siteinformation.service.SiteInformationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@PreAuthorize("hasRole('ADMIN')")
public class LabNumberManagementController {

    // Alpha Numeric lab numbers are made of letters and digits; other characters
    // are refused by the lab number check or cut short in URLs
    private static final Pattern PREFIX_CHARACTERS = Pattern.compile("[A-Za-z0-9]*");

    @Autowired
    private SiteInformationService siteInformationService;

    /**
     * The settings as lab numbers are generated and checked: a stored prefix is in
     * use whatever the Use Prefix flag says, because the lab number validator reads
     * the prefix alone. A site that set its prefix in the database without the flag
     * therefore sees Use Prefix ticked, and saving the page keeps that prefix.
     */
    @GetMapping("/rest/labnumbermanagement")
    public LabNumberManagementForm getValues() {
        LabNumberManagementForm form = new LabNumberManagementForm();

        String prefix = StringUtils.defaultIfBlank(
                ConfigurationProperties.getInstance().getPropertyValueUpperCase(Property.ALPHANUM_ACCESSION_PREFIX),
                "");
        form.setAlphanumPrefix(prefix);
        form.setLabNumberType(AccessionFormat
                .valueOf(ConfigurationProperties.getInstance().getPropertyValue(Property.AccessionFormat)));
        form.setUsePrefix("true"
                .equals(ConfigurationProperties.getInstance().getPropertyValue(Property.USE_ALPHANUM_ACCESSION_PREFIX))
                || StringUtils.isNotBlank(prefix));
        form.setLabNumberTemplate(StringUtils
                .defaultString(ConfigurationProperties.getInstance().getPropertyValue(Property.LAB_NUMBER_TEMPLATE)));

        return form;
    }

    /**
     * Saves the settings. With Use Prefix off no prefix is stored, so new lab
     * numbers are generated and checked without one, as the page's preview shows.
     * With it on, the prefix is trimmed, and for Alpha Numeric and Custom lab
     * numbers (which use it through {@code {PREFIX}}) it may hold only letters and
     * digits. The other types don't use the prefix, so a bad stored prefix doesn't
     * stop a site from switching to them.
     * The CUSTOM format needs a valid template; any other format keeps a template
     * left blank as it was stored.
     */
    @PostMapping("/rest/labnumbermanagement")
    public LabNumberManagementForm setValues(@Valid @RequestBody LabNumberManagementForm form) {
        boolean usePrefix = Boolean.TRUE.equals(form.getUsePrefix());
        String prefix = usePrefix ? StringUtils.trimToEmpty(form.getAlphanumPrefix()).toUpperCase() : "";
        boolean prefixIsUsed = form.getLabNumberType() == AccessionFormat.ALPHANUM
                || form.getLabNumberType() == AccessionFormat.CUSTOM;
        if (prefixIsUsed && !PREFIX_CHARACTERS.matcher(prefix).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "labNumber.prefix.invalid");
        }
        String template = StringUtils.trimToEmpty(form.getLabNumberTemplate());
        if (form.getLabNumberType() == AccessionFormat.CUSTOM || !template.isEmpty()) {
            String error = LabNumberTemplateEngine.validateTemplate(template);
            if (error != null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, error);
            }
        }
        Map<String, String> map = new HashMap<>();

        map.put(Property.ALPHANUM_ACCESSION_PREFIX.getDBName(), prefix);
        map.put(Property.AccessionFormat.getDBName(), form.getLabNumberType().name());
        map.put(Property.USE_ALPHANUM_ACCESSION_PREFIX.getDBName(), Boolean.toString(usePrefix));
        if (!template.isEmpty()) {
            map.put(Property.LAB_NUMBER_TEMPLATE.getDBName(), template);
        }
        siteInformationService.updateSiteInformationByName(map);

        ConfigurationProperties.loadDBValuesIntoConfiguration();
        form.setUsePrefix(usePrefix);
        form.setAlphanumPrefix(prefix);
        form.setLabNumberTemplate(StringUtils
                .defaultString(ConfigurationProperties.getInstance().getPropertyValue(Property.LAB_NUMBER_TEMPLATE)));
        return form;
    }

    /**
     * The first lab number a template would give today, for the page to show while
     * the template is typed. Nothing is stored and no number is reserved.
     *
     * @return {@code example} for a valid template, otherwise {@code error}
     */
    @GetMapping("/rest/labnumbermanagement/preview")
    public Map<String, String> preview(@RequestParam("template") String template,
            @RequestParam(value = "prefix", required = false) String prefix) {
        Map<String, String> result = new LinkedHashMap<>();
        // trimmed as setValues() trims it, so the preview accepts what Submit saves
        String trimmed = StringUtils.trimToEmpty(template);
        String error = LabNumberTemplateEngine.validateTemplate(trimmed);
        if (error != null) {
            result.put("error", error);
        } else {
            result.put("example", LabNumberTemplateEngine.generate(trimmed, 1,
                    StringUtils.upperCase(StringUtils.defaultString(prefix)), LocalDate.now()));
        }
        return result;
    }
}
