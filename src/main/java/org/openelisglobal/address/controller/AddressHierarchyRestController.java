package org.openelisglobal.address.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import org.openelisglobal.address.service.AddressHierarchyConfigurationHandler;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.common.util.validator.GenericValidator;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.service.OrganizationTypeService;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.organization.valueholder.OrganizationType;
import org.openelisglobal.siteinformation.service.SiteInformationService;
import org.openelisglobal.siteinformation.valueholder.SiteInformation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for address hierarchy navigation. Provides endpoints for
 * retrieving hierarchy levels and their values.
 */
@RestController
@RequestMapping(value = "/rest/address-hierarchy")
@PreAuthorize("hasAnyRole('RECEPTION', 'ADMIN')")
public class AddressHierarchyRestController {

    private static final String DEFAULT_INPUT_TYPE = "dropdown";

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private OrganizationTypeService organizationTypeService;

    @Autowired
    private SiteInformationService siteInformationService;

    /**
     * Get all configured address hierarchy levels.
     *
     * @return List of hierarchy levels with their type names and default values
     */
    @GetMapping(value = "/levels", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<AddressHierarchyLevel> getLevels() {
        List<AddressHierarchyLevel> levels = new ArrayList<>();
        List<OrganizationType> allTypes = organizationTypeService.getAllOrganizationTypes();

        for (OrganizationType orgType : allTypes) {
            int level = AddressHierarchyConfigurationHandler.getHierarchyLevel(orgType);
            if (level > 0) {
                String defaultValue = getDefaultValueForLevel(level);
                String defaultId = resolveDefaultValueToId(defaultValue, orgType.getName());
                String inputType = getInputTypeForLevel(level);
                String displayKey = getDisplayKeyForLevel(level);
                Integer sortOrder = getSortOrderForLevel(level);
                String bindKey = getBindKeyForLevel(level);
                levels.add(new AddressHierarchyLevel(level, orgType.getId(), orgType.getName(), defaultValue, defaultId,
                        inputType, displayKey, sortOrder, bindKey));
            }
        }

        // Sort by level number
        levels.sort(Comparator.comparingInt(AddressHierarchyLevel::getLevel));

        // If no hierarchy levels configured, return legacy Health Region/Health
        // District
        if (levels.isEmpty()) {
            OrganizationType healthRegion = organizationTypeService.getOrganizationTypeByName("Health Region");
            OrganizationType healthDistrict = organizationTypeService.getOrganizationTypeByName("Health District");

            if (healthRegion != null) {
                String defaultValue = getDefaultValueForLevel(1);
                String defaultId = resolveDefaultValueToId(defaultValue, healthRegion.getName());
                levels.add(new AddressHierarchyLevel(1, healthRegion.getId(), healthRegion.getName(), defaultValue,
                        defaultId, DEFAULT_INPUT_TYPE));
            }
            if (healthDistrict != null) {
                String defaultValue = getDefaultValueForLevel(2);
                String defaultId = resolveDefaultValueToId(defaultValue, healthDistrict.getName());
                levels.add(new AddressHierarchyLevel(2, healthDistrict.getId(), healthDistrict.getName(), defaultValue,
                        defaultId, DEFAULT_INPUT_TYPE));
            }
        }

        return levels;
    }

    private String getDefaultValueForLevel(int level) {
        String siteInfoName = AddressHierarchyConfigurationHandler.getDefaultValueSiteInfoName(level);
        SiteInformation siteInfo = siteInformationService.getSiteInformationByName(siteInfoName);
        return siteInfo != null ? siteInfo.getValue() : null;
    }

    private String getInputTypeForLevel(int level) {
        String siteInfoName = AddressHierarchyConfigurationHandler.getInputTypeSiteInfoName(level);
        SiteInformation siteInfo = siteInformationService.getSiteInformationByName(siteInfoName);
        if (siteInfo == null || GenericValidator.isBlankOrNull(siteInfo.getValue())) {
            return DEFAULT_INPUT_TYPE;
        }
        // Defense-in-depth: even if the persisted value got there via a
        // legacy code path or manual DB write that bypassed the handler's
        // write-side normalization, the frontend must receive a known token.
        return AddressHierarchyConfigurationHandler.normalizeInputType(siteInfo.getValue());
    }

    private String getDisplayKeyForLevel(int level) {
        return getMetadataValue(AddressHierarchyConfigurationHandler.getDisplayKeySiteInfoName(level));
    }

    private Integer getSortOrderForLevel(int level) {
        String value = getMetadataValue(AddressHierarchyConfigurationHandler.getSortOrderSiteInfoName(level));
        if (GenericValidator.isBlankOrNull(value)) {
            return null;
        }
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String getBindKeyForLevel(int level) {
        return getMetadataValue(AddressHierarchyConfigurationHandler.getBindKeySiteInfoName(level));
    }

    private String getMetadataValue(String siteInfoName) {
        SiteInformation siteInfo = siteInformationService.getSiteInformationByName(siteInfoName);
        if (siteInfo == null || GenericValidator.isBlankOrNull(siteInfo.getValue())) {
            return null;
        }
        return siteInfo.getValue();
    }

    private String resolveDefaultValueToId(String defaultValue, String typeName) {
        if (GenericValidator.isBlankOrNull(defaultValue) || GenericValidator.isBlankOrNull(typeName)) {
            return null;
        }
        // Find the organization with this name and type
        List<Organization> orgs = organizationService.getOrganizationsByTypeName("organizationName", typeName);
        for (Organization org : orgs) {
            if (defaultValue.equals(org.getOrganizationName())) {
                return org.getId();
            }
        }
        return null;
    }

    /**
     * Get all values at a specific hierarchy level.
     *
     * @param levelNumber The hierarchy level number (1 = top level)
     * @return List of locations at that level
     */
    @GetMapping(value = "/level/{levelNumber}", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<IdValuePair> getValuesAtLevel(@PathVariable int levelNumber) {
        String typeName = getTypeNameForLevel(levelNumber);
        if (typeName == null) {
            return Collections.emptyList();
        }

        List<Organization> orgs = organizationService.getOrganizationsByTypeName("organizationName", typeName);
        return orgs.stream().sorted(Comparator.comparing(Organization::getOrganizationName))
                .map(org -> new IdValuePair(org.getId(), org.getOrganizationName())).collect(Collectors.toList());
    }

    /**
     * Get children of a specific location by parent ID. This endpoint is backward
     * compatible with the existing health-districts-for-region endpoint.
     *
     * @param parentId The parent organization ID
     * @return List of child locations
     */
    @GetMapping(value = "/children", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<IdValuePair> getChildren(HttpServletRequest request, @RequestParam(required = false) String parentId,
            @RequestParam(required = false) String parentCode) {

        Organization parent = null;

        if (!GenericValidator.isBlankOrNull(parentId)) {
            parent = organizationService.getOrganizationById(parentId);
        } else if (!GenericValidator.isBlankOrNull(parentCode)) {
            parent = organizationService.getOrganizationByCode(parentCode);
        }

        if (parent == null) {
            return Collections.emptyList();
        }

        List<Organization> children = organizationService.getOrganizationsByParentId(parent.getId());
        return children.stream().sorted(Comparator.comparing(Organization::getOrganizationName))
                .map(org -> new IdValuePair(org.getId(), org.getOrganizationName())).collect(Collectors.toList());
    }

    /**
     * Get the full hierarchy path for a location (from top level down to the
     * specified location).
     *
     * @param organizationId The organization ID
     * @return List of locations from top level to the specified location
     */
    @GetMapping(value = "/path/{organizationId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<IdValuePair> getHierarchyPath(@PathVariable String organizationId) {
        List<IdValuePair> path = new ArrayList<>();

        Organization current = organizationService.getOrganizationById(organizationId);
        while (current != null) {
            path.add(0, new IdValuePair(current.getId(), current.getOrganizationName()));
            current = current.getOrganization(); // Get parent
        }

        return path;
    }

    /**
     * Search for locations by name across all levels. Returns results with full
     * hierarchy path and IDs for each level, enabling auto-population of address
     * fields.
     *
     * @param query The search query (minimum 2 characters)
     * @param limit Maximum number of results (default 20, max 50)
     * @return List of matching locations with full hierarchy information
     */
    @GetMapping(value = "/search", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<AddressSearchResult> search(@RequestParam String query, @RequestParam(defaultValue = "20") int limit) {
        if (GenericValidator.isBlankOrNull(query) || query.length() < 2) {
            return Collections.emptyList();
        }

        // Ensure limit is reasonable
        limit = Math.min(Math.max(limit, 1), 50);

        List<AddressSearchResult> results = new ArrayList<>();
        // Use searchOrganizationsWithTypes to eagerly load organization types
        List<Organization> orgs = organizationService.searchOrganizationsWithTypes(query);

        for (Organization org : orgs) {
            // Check if this organization is part of an address hierarchy
            if (isAddressHierarchyOrganization(org)) {
                AddressSearchResult result = buildSearchResult(org);
                results.add(result);
            }
        }

        return results.stream().sorted(Comparator.comparing(AddressSearchResult::getFullPath)).limit(limit)
                .collect(Collectors.toList());
    }

    /**
     * Build a search result with full hierarchy path and level IDs.
     */
    private AddressSearchResult buildSearchResult(Organization org) {
        AddressSearchResult result = new AddressSearchResult();
        result.setId(org.getId());
        result.setCode(org.getCode());
        result.setName(org.getOrganizationName());

        // Build the full path and collect level IDs
        List<String> pathParts = new ArrayList<>();
        List<AddressSearchResult.HierarchyLevel> levels = new ArrayList<>();

        Organization current = org;
        while (current != null) {
            pathParts.add(0, current.getOrganizationName());

            // Determine the level number for this organization
            int levelNum = getOrganizationLevel(current);

            AddressSearchResult.HierarchyLevel levelInfo = new AddressSearchResult.HierarchyLevel();
            levelInfo.setLevel(levelNum);
            levelInfo.setId(current.getId());
            levelInfo.setName(current.getOrganizationName());
            levels.add(0, levelInfo);

            current = current.getOrganization();
        }

        result.setFullPath(String.join(" > ", pathParts));
        result.setHierarchyLevels(levels);

        return result;
    }

    /**
     * Determine the hierarchy level number for an organization based on its type.
     * This method is defensive against lazy loading issues.
     */
    private int getOrganizationLevel(Organization org) {
        try {
            if (org.getOrganizationTypes() == null || org.getOrganizationTypes().isEmpty()) {
                return countParentLevels(org);
            }

            for (OrganizationType type : org.getOrganizationTypes()) {
                int level = AddressHierarchyConfigurationHandler.getHierarchyLevel(type);
                if (level > 0) {
                    return level;
                }
                // Legacy types
                if ("Health Region".equals(type.getName())) {
                    return 1;
                }
                if ("Health District".equals(type.getName())) {
                    return 2;
                }
            }
        } catch (Exception e) {
            // Lazy loading exception - fall back to counting parents
        }

        return countParentLevels(org);
    }

    /**
     * Count the level by walking up the parent hierarchy.
     */
    private int countParentLevels(Organization org) {
        int level = 1;
        try {
            Organization parent = org.getOrganization();
            while (parent != null) {
                level++;
                parent = parent.getOrganization();
            }
        } catch (Exception e) {
            // If we can't traverse parents, return what we have
        }
        return level;
    }

    private String getTypeNameForLevel(int levelNumber) {
        List<OrganizationType> allTypes = organizationTypeService.getAllOrganizationTypes();

        for (OrganizationType orgType : allTypes) {
            int level = AddressHierarchyConfigurationHandler.getHierarchyLevel(orgType);
            if (level == levelNumber) {
                return orgType.getName();
            }
        }

        // Fall back to legacy types
        if (levelNumber == 1) {
            OrganizationType healthRegion = organizationTypeService.getOrganizationTypeByName("Health Region");
            return healthRegion != null ? healthRegion.getName() : null;
        } else if (levelNumber == 2) {
            OrganizationType healthDistrict = organizationTypeService.getOrganizationTypeByName("Health District");
            return healthDistrict != null ? healthDistrict.getName() : null;
        }

        return null;
    }

    private boolean isAddressHierarchyOrganization(Organization org) {
        try {
            if (org.getOrganizationTypes() == null || org.getOrganizationTypes().isEmpty()) {
                return false;
            }

            for (OrganizationType type : org.getOrganizationTypes()) {
                if (AddressHierarchyConfigurationHandler.isAddressHierarchyType(type)) {
                    return true;
                }
                // Also check legacy types
                if ("Health Region".equals(type.getName()) || "Health District".equals(type.getName())) {
                    return true;
                }
            }
        } catch (Exception e) {
            // Lazy loading exception - assume not part of hierarchy
            return false;
        }
        return false;
    }

    private String buildFullPath(Organization org) {
        List<String> pathParts = new ArrayList<>();
        Organization current = org;
        while (current != null) {
            pathParts.add(0, current.getOrganizationName());
            current = current.getOrganization();
        }
        return String.join(" > ", pathParts);
    }

    /**
     * DTO for address hierarchy level information.
     */
    public static class AddressHierarchyLevel {
        private int level;
        private String typeId;
        private String typeName;
        private String defaultValue;
        private String defaultId;
        private String inputType;
        private String displayKey;
        private Integer sortOrder;
        private String bindKey;

        public AddressHierarchyLevel(int level, String typeId, String typeName) {
            this(level, typeId, typeName, null, null, DEFAULT_INPUT_TYPE);
        }

        public AddressHierarchyLevel(int level, String typeId, String typeName, String defaultValue, String defaultId) {
            this(level, typeId, typeName, defaultValue, defaultId, DEFAULT_INPUT_TYPE);
        }

        public AddressHierarchyLevel(int level, String typeId, String typeName, String defaultValue, String defaultId,
                String inputType) {
            this(level, typeId, typeName, defaultValue, defaultId, inputType, null, null, null);
        }

        public AddressHierarchyLevel(int level, String typeId, String typeName, String defaultValue, String defaultId,
                String inputType, String displayKey, Integer sortOrder, String bindKey) {
            this.level = level;
            this.typeId = typeId;
            this.typeName = typeName;
            this.defaultValue = defaultValue;
            this.defaultId = defaultId;
            this.inputType = inputType;
            this.displayKey = displayKey;
            this.sortOrder = sortOrder;
            this.bindKey = bindKey;
        }

        public int getLevel() {
            return level;
        }

        public void setLevel(int level) {
            this.level = level;
        }

        public String getTypeId() {
            return typeId;
        }

        public void setTypeId(String typeId) {
            this.typeId = typeId;
        }

        public String getTypeName() {
            return typeName;
        }

        public void setTypeName(String typeName) {
            this.typeName = typeName;
        }

        public String getDefaultValue() {
            return defaultValue;
        }

        public void setDefaultValue(String defaultValue) {
            this.defaultValue = defaultValue;
        }

        public String getDefaultId() {
            return defaultId;
        }

        public void setDefaultId(String defaultId) {
            this.defaultId = defaultId;
        }

        public String getInputType() {
            return inputType;
        }

        public void setInputType(String inputType) {
            this.inputType = inputType;
        }

        public String getDisplayKey() {
            return displayKey;
        }

        public void setDisplayKey(String displayKey) {
            this.displayKey = displayKey;
        }

        public Integer getSortOrder() {
            return sortOrder;
        }

        public void setSortOrder(Integer sortOrder) {
            this.sortOrder = sortOrder;
        }

        public String getBindKey() {
            return bindKey;
        }

        public void setBindKey(String bindKey) {
            this.bindKey = bindKey;
        }
    }

    /**
     * DTO for address search results.
     */
    public static class AddressSearchResult {
        private String id;
        private String code;
        private String name;
        private String fullPath;
        private List<HierarchyLevel> hierarchyLevels;

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getCode() {
            return code;
        }

        public void setCode(String code) {
            this.code = code;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getFullPath() {
            return fullPath;
        }

        public void setFullPath(String fullPath) {
            this.fullPath = fullPath;
        }

        public List<HierarchyLevel> getHierarchyLevels() {
            return hierarchyLevels;
        }

        public void setHierarchyLevels(List<HierarchyLevel> hierarchyLevels) {
            this.hierarchyLevels = hierarchyLevels;
        }

        /**
         * DTO for individual hierarchy level within a search result.
         */
        public static class HierarchyLevel {
            private int level;
            private String id;
            private String name;

            public int getLevel() {
                return level;
            }

            public void setLevel(int level) {
                this.level = level;
            }

            public String getId() {
                return id;
            }

            public void setId(String id) {
                this.id = id;
            }

            public String getName() {
                return name;
            }

            public void setName(String name) {
                this.name = name;
            }
        }
    }
}
