/**
 * The contents of this file are subject to the Mozilla Public License Version 1.1 (the "License");
 * you may not use this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.mozilla.org/MPL/
 *
 * <p>Software distributed under the License is distributed on an "AS IS" basis, WITHOUT WARRANTY OF
 * ANY KIND, either express or implied. See the License for the specific language governing rights
 * and limitations under the License.
 *
 * <p>The Original Code is OpenELIS code.
 *
 * <p>Copyright (C) CIRG, University of Washington, Seattle WA. All Rights Reserved.
 */
package org.openelisglobal.menu.util;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.menu.service.MenuConfigurationSeeder;
import org.openelisglobal.menu.service.MenuService;
import org.openelisglobal.menu.valueholder.Menu;
import org.openelisglobal.spring.util.SpringContext;

public class MenuUtil {

    private static List<MenuItem> root;
    private static final List<Menu> insertedMenus = new ArrayList<>();

    /**
     * Looked up per call, not in the class initializer: the string checks of this
     * class ({@link #isModuleEntry}) are used where no Spring context exists yet,
     * and an eager lookup made the class unloadable in that case.
     */
    private static MenuService menuService() {
        return SpringContext.getBean(MenuService.class);
    }

    /**
     * The intent of this method is to allow menu items to be added outside of the
     * database.
     *
     * @param menu The menu item to be added
     */
    public static void addMenu(Menu menu) {
        menu.setIsActive(true);
        insertedMenus.add(menu);
    }

    // Update Menu items added outside the database
    /**
     * Drops an in-memory entry (one added through {@link #addMenu}) and rebuilds
     * the tree.
     */
    public static void removeMenu(String elementId) {
        if (insertedMenus.removeIf(menu -> elementId != null && elementId.equals(menu.getElementId()))) {
            forceRebuild();
        }
    }

    /**
     * Whether an entry with this element id was contributed in memory by a module
     * (id {@code module:<elementId>}).
     */
    public static boolean isModuleEntry(String elementId) {
        return elementId != null && insertedMenus.stream().anyMatch(menu -> elementId.equals(menu.getElementId())
                && menu.getId() != null && menu.getId().startsWith("module:"));
    }

    public static void updateMenu(Menu menu) {
        insertedMenus.forEach(insertedMenu -> {
            if (insertedMenu.getElementId().equals(menu.getElementId())) {
                insertedMenu.setActionURL(menu.getActionURL());
                insertedMenu.setIsActive(menu.getIsActive());
                if (menu.isPresentationStyleSpecified()) {
                    insertedMenu.setPresentationStyle(menu.getPresentationStyle());
                }
                if (menu.isIconSpecified()) {
                    insertedMenu.setIcon(menu.getIcon());
                }
            }
        });
    }

    public static void forceRebuild() {
        root = null;
    }

    public static List<MenuItem> getMenuTree() {
        if (root == null) {
            createTree();
        }

        // Filtered here, not in MenuController, so banner.jsp gets the same tree.
        return menuService().filterByPrivilege(root);
    }

    public static List<MenuItem> getUnfilteredMenuTree() {
        if (root == null) {
            createTree();
        }

        return root;
    }

    private static void createTree() {
        List<Menu> menuList = new ArrayList<>(menuService().getAll());

        Map<String, Menu> idToMenuMap = new HashMap<>();

        for (Menu menu : menuList) {
            idToMenuMap.put(menu.getId(), menu);
        }
        for (Menu menu : insertedMenus) {
            if (idToMenuMap.get(menu.getId()) == null) {
                idToMenuMap.put(menu.getId(), menu);
            }
        }

        for (Menu menu : insertedMenus) {
            Menu parent = idToMenuMap.get(menu.getParent().getId());
            if (parent != null) {
                menu.setParent(parent);
            }
        }

        menuList.addAll(insertedMenus);

        Map<Menu, MenuItem> menuToMenuItemMap = new HashMap<>();

        for (Menu menu : menuList) {
            createMenuItems(menuToMenuItemMap, menu);
        }

        MenuItem rootWrapper = new MenuItem();

        for (Menu menu : menuList) {
            if (menu.getParent() == null) {
                rootWrapper.getChildMenus().add(menuToMenuItemMap.get(menu));
            } else {
                Menu parent = idToMenuMap.get(menu.getParent().getId());
                MenuItem menuItem = menuToMenuItemMap.get(parent);
                if (menuItem == null) {
                    LogEvent.logWarn("MenuUtil", "createTree",
                            "parent menu item is not active so can't attach child node " + menu.getElementId()
                                    + ". Continuing without child node");
                } else {
                    menuItem.getChildMenus().add(menuToMenuItemMap.get(menu));
                }
            }
        }

        sortChildren(rootWrapper);
        // The rows took the file's selection when the menu was seeded; entries added at
        // runtime take it here.
        dropLeftOut(rootWrapper, runtimeEntriesLeftOut(rootWrapper.getChildMenus()));

        root = rootWrapper.getChildMenus();
    }

    /** Empty in a context without the seeder, which has no selection to apply. */
    private static Set<String> runtimeEntriesLeftOut(List<MenuItem> tree) {
        try {
            return SpringContext.getBean(MenuConfigurationSeeder.class).leftOut(tree);
        } catch (org.springframework.beans.factory.NoSuchBeanDefinitionException e) {
            return Set.of();
        }
    }

    private static void dropLeftOut(MenuItem parent, Set<String> leftOut) {
        if (leftOut.isEmpty()) {
            return;
        }
        parent.getChildMenus().removeIf(child -> insertedMenus.stream().anyMatch(menu -> menu == child.getMenu())
                && leftOut.contains(child.getMenu().getElementId()));
        parent.getChildMenus().forEach(child -> dropLeftOut(child, leftOut));
    }

    private static void createMenuItems(Map<Menu, MenuItem> menuToMenuItemMap, Menu menu) {
        MenuItem menuItem = new MenuItem();
        menuItem.setMenu(menu);
        menuToMenuItemMap.put(menu, menuItem);
    }

    public static String getMenuAsHTML() {
        StringBuffer html = new StringBuffer();
        html.append("<ul class=\"nav-menu\" id=\"main-nav\" >\n");
        addChildMenuItems(html, getMenuTree(), true);
        html.append("</ul>");
        return html.toString();
    }

    private static void addChildMenuItems(StringBuffer html, List<MenuItem> menuTree, boolean topLevel) {
        String locale = ConfigurationProperties.getInstance()
                .getPropertyValue(ConfigurationProperties.Property.DEFAULT_LANG_LOCALE);
        int topLevelCount = 0;
        for (MenuItem menuItem : menuTree) {
            Menu menu = menuItem.getMenu();
            if (menu.getIsActive() && !menu.isHideInOldUI()) {
                if (topLevel) {
                    if (topLevelCount == 0) {
                        html.append("\t<li id=\"nav-first\" >\n");
                    } else if (topLevelCount == menuTree.size() - 1) {
                        html.append("\t<li id=\"nav-last\" >\n");
                    } else {
                        html.append("\t<li>\n");
                    }

                    topLevelCount++;
                } else {
                    html.append("\t<li>\n");
                }

                html.append("\t\t<a ");
                html.append("id=\"");
                html.append(menu.getElementId());
                html.append("\" ");

                // tooltips disabled as they were unnecessary and distracting in the menu
                // if (!GenericValidator.isBlankOrNull(menu.getLocalizedTooltip())) {
                // html.append(" title=\"");
                // html.append(getTooltip(menu, locale));
                // html.append("\" ");
                // }

                if (menu.isOpenInNewWindow()) {
                    html.append(" target=\"_blank\" ");
                }

                if (GenericValidator.isBlankOrNull(menu.getActionURL())
                        && GenericValidator.isBlankOrNull(menu.getClickAction())) {
                    html.append(" class=\"no-link\" >");
                } else {
                    html.append(" href=\"");
                    String url = menu.getActionURL().startsWith("/")
                            ? menu.getActionURL().substring(1, menu.getActionURL().length())
                            : menu.getActionURL();
                    html.append(url);
                    html.append("\" >");
                }

                html.append(getLabel(menu, locale));
                html.append("</a>\n");

                if (!menuItem.getChildMenus().isEmpty()) {
                    html.append("<ul>\n");
                    addChildMenuItems(html, menuItem.getChildMenus(), false);
                    html.append("</ul>\n");
                }

                html.append("\t</li>\n");
            }
        }
    }

    @SuppressWarnings("unused")
    private static String getTooltip(Menu menu, String locale) {
        return menu.getLocalizedTooltip();
    }

    private static String getLabel(Menu menu, String locale) {
        return menu.getLocalizedTitle();
    }

    private static void sortChildren(MenuItem menuItem) {
        menuItem.sortChildren();

        for (MenuItem child : menuItem.getChildMenus()) {
            sortChildren(child);
        }
    }

    /**
     * Entries retired for the one page that replaced them: the legacy workplans for
     * Batch Workplan (OGC-1807) and the legacy result-entry pages for Results
     * Entry. A menu file written before a retirement names the old entries, and its
     * includes keep the replacement, so the page that took their place stays in the
     * navigation.
     */
    private static final Map<String, String> REPLACED_BY = Map.of("menu_workplan_test", "menu_workplan_batch",
            "menu_workplan_panel", "menu_workplan_batch", "menu_workplan_bench", "menu_workplan_batch",
            "menu_workplan_priority", "menu_workplan_batch", "menu_results_logbook", "menu_results_unified",
            "menu_results_patient", "menu_results_unified", "menu_results_accession", "menu_results_unified",
            "menu_results_range", "menu_results_unified", "menu_results_status", "menu_results_unified");

    /**
     * The menu tree as the configuration's "includes" (whitelist) or "excludes"
     * (blacklist) would show it, or null when it has neither. Includes that name a
     * retired entry also keep the entry that replaced it.
     */
    public static List<MenuItem> filterByConfiguration(List<MenuItem> menuTree, JsonNode configNode) {
        Set<String> elementIds = new HashSet<>();
        Set<String> wildcardParentIds = new HashSet<>();
        if (configNode.has("includes") && configNode.get("includes").isArray()) {
            extractElementIds(configNode.get("includes"), elementIds, wildcardParentIds);
            new ArrayList<>(elementIds).stream().map(REPLACED_BY::get).filter(Objects::nonNull)
                    .forEach(elementIds::add);
            return filterByIncludes(menuTree, elementIds, wildcardParentIds);
        }
        if (configNode.has("excludes") && configNode.get("excludes").isArray()) {
            extractElementIds(configNode.get("excludes"), elementIds, wildcardParentIds);
            return filterByExcludes(menuTree, elementIds, wildcardParentIds);
        }
        return null;
    }

    /**
     * Recursively extracts element IDs from the JSON config structure. Supports
     * wildcard: if "childMenus": ["*"], the parent's elementId is added to
     * wildcardParentIds so all its actual children are included/excluded.
     *
     * @param nodes             The JSON array of menu items
     * @param elementIds        The set to populate with element IDs
     * @param wildcardParentIds The set to populate with element IDs that have
     *                          wildcard children
     */
    private static void extractElementIds(JsonNode nodes, Set<String> elementIds, Set<String> wildcardParentIds) {
        if (nodes == null || !nodes.isArray()) {
            return;
        }

        for (JsonNode node : nodes) {
            if (node.has("elementId") && node.get("elementId").isTextual()) {
                String elementId = node.get("elementId").asText();
                if (!GenericValidator.isBlankOrNull(elementId)) {
                    elementIds.add(elementId);
                }

                // Check for wildcard children
                if (node.has("childMenus") && node.get("childMenus").isArray()) {
                    JsonNode childMenus = node.get("childMenus");
                    if (isWildcard(childMenus)) {
                        wildcardParentIds.add(elementId);
                    } else {
                        extractElementIds(childMenus, elementIds, wildcardParentIds);
                    }
                }
            }
        }
    }

    /**
     * Checks if a childMenus JSON array is a wildcard (contains just the string
     * "*").
     */
    private static boolean isWildcard(JsonNode childMenusArray) {
        if (childMenusArray.size() == 1 && childMenusArray.get(0).isTextual()) {
            return "*".equals(childMenusArray.get(0).asText());
        }
        return false;
    }

    /**
     * Filters menu tree to include only specified menu items and their children. If
     * a parent's elementId is in wildcardParentIds, all its children are included.
     *
     * @param menuTree          The original menu tree
     * @param includes          The set of element IDs to include
     * @param wildcardParentIds The set of element IDs whose children are all
     *                          included
     * @return The filtered menu tree containing only included items
     */
    public static List<MenuItem> filterByIncludes(List<MenuItem> menuTree, Set<String> includes,
            Set<String> wildcardParentIds) {
        return filterByIncludes(menuTree, includes, wildcardParentIds, false);
    }

    private static List<MenuItem> filterByIncludes(List<MenuItem> menuTree, Set<String> includes,
            Set<String> wildcardParentIds, boolean includeAll) {
        List<MenuItem> filtered = new ArrayList<>();

        for (MenuItem menuItem : menuTree) {
            String elementId = menuItem.getMenu().getElementId();
            if (includeAll || includes.contains(elementId)) {
                // Include this item
                MenuItem filteredItem = new MenuItem();
                filteredItem.setMenu(menuItem.getMenu());
                // If this element has wildcard children, include all children
                boolean childrenIncludeAll = wildcardParentIds.contains(elementId);
                filteredItem.setChildMenus(
                        filterByIncludes(menuItem.getChildMenus(), includes, wildcardParentIds, childrenIncludeAll));
                filtered.add(filteredItem);
            } else {
                // Check if any child is included - if so, include this parent but filter
                // children
                List<MenuItem> filteredChildren = filterByIncludes(menuItem.getChildMenus(), includes,
                        wildcardParentIds, false);
                if (!filteredChildren.isEmpty()) {
                    MenuItem filteredItem = new MenuItem();
                    filteredItem.setMenu(menuItem.getMenu());
                    filteredItem.setChildMenus(filteredChildren);
                    filtered.add(filteredItem);
                }
            }
        }

        return filtered;
    }

    /**
     * Filters menu tree to exclude specified menu items and their children. If a
     * parent's elementId is in wildcardParentIds, all its children are excluded.
     *
     * @param menuTree          The original menu tree
     * @param excludes          The set of element IDs to exclude
     * @param wildcardParentIds The set of element IDs whose children are all
     *                          excluded
     * @return The filtered menu tree with excluded items removed
     */
    private static List<MenuItem> filterByExcludes(List<MenuItem> menuTree, Set<String> excludes,
            Set<String> wildcardParentIds) {
        return filterByExcludes(menuTree, excludes, wildcardParentIds, false);
    }

    private static List<MenuItem> filterByExcludes(List<MenuItem> menuTree, Set<String> excludes,
            Set<String> wildcardParentIds, boolean excludeAll) {
        List<MenuItem> filtered = new ArrayList<>();

        for (MenuItem menuItem : menuTree) {
            String elementId = menuItem.getMenu().getElementId();
            if (excludeAll || excludes.contains(elementId)) {
                // Excluded - skip this item and all its children
                continue;
            }
            // Not excluded - include this item and recursively filter its children
            MenuItem filteredItem = new MenuItem();
            filteredItem.setMenu(menuItem.getMenu());
            boolean childrenExcludeAll = wildcardParentIds.contains(elementId);
            filteredItem.setChildMenus(
                    filterByExcludes(menuItem.getChildMenus(), excludes, wildcardParentIds, childrenExcludeAll));
            filtered.add(filteredItem);
        }

        return filtered;
    }
}
