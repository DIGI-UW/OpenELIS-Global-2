package org.openelisglobal.admin.controller;

import jakarta.validation.Valid;
import java.util.HashMap;
import java.util.Map;
import org.apache.commons.lang3.StringUtils;
import org.openelisglobal.admin.form.LabNumberManagementForm;
import org.openelisglobal.common.provider.validation.AccessionNumberValidatorFactory.AccessionFormat;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.siteinformation.service.SiteInformationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@PreAuthorize("hasRole('ADMIN')")
public class LabNumberManagementController {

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

        return form;
    }

    /**
     * Saves the settings. With Use Prefix off no prefix is stored, so new lab
     * numbers are generated and checked without one, as the page's preview shows.
     */
    @PostMapping("/rest/labnumbermanagement")
    public LabNumberManagementForm setValues(@Valid @RequestBody LabNumberManagementForm form) {
        boolean usePrefix = Boolean.TRUE.equals(form.getUsePrefix());
        String prefix = usePrefix && form.getAlphanumPrefix() != null ? form.getAlphanumPrefix().toUpperCase() : "";
        Map<String, String> map = new HashMap<>();

        map.put(Property.ALPHANUM_ACCESSION_PREFIX.getDBName(), prefix);
        map.put(Property.AccessionFormat.getDBName(), form.getLabNumberType().name());
        map.put(Property.USE_ALPHANUM_ACCESSION_PREFIX.getDBName(), Boolean.toString(usePrefix));
        siteInformationService.updateSiteInformationByName(map);

        ConfigurationProperties.loadDBValuesIntoConfiguration();
        form.setUsePrefix(usePrefix);
        form.setAlphanumPrefix(prefix);
        return form;
    }
}
