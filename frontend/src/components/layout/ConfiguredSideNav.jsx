import React, { useMemo } from "react";
import { Link, useLocation } from "react-router-dom";
import { useIntl } from "react-intl";
import {
  SideNavDivider,
  SideNavLink,
  SideNavMenu,
  SideNavMenuItem,
} from "@carbon/react";
import { useMenuAutoExpand } from "./useMenuAutoExpand";
import { canonicalReportingUrl } from "../reports/CustomDataExport/routes";
import { reportingMenuDestination } from "../reports/CustomDataExport/useReportingRoute";

import { navigationIcons as icons } from "./navigationIcons";

// Retired result-entry pages; their menu rows may still exist on a site.
const legacyResults = new Set([
  "menu_results_logbook",
  "menu_results_patient",
  "menu_results_accession",
  "menu_results_range",
  "menu_results_status",
]);

// Menu rows seeded before a page moved still carry its old path; App.jsx
// redirects that path, and the nav must link to where the page now lives.
const movedPaths = { "/AuditTrailReport": "/qa/qms/audit-trail" };

export function canonicalMenuUrl(url) {
  const reporting = canonicalReportingUrl(url);
  if (!reporting) return reporting;
  const path = reporting.split(/[?#]/)[0];
  const moved = movedPaths[path.replace(/\/$/, "")];
  return moved ? moved + reporting.slice(path.length) : reporting;
}

// A module's entries (keys under mod.<id>.) render once the shell has the
// module's messages; until then, or without a bundle, they stay hidden rather
// than show a raw key.
export function hasModuleLabel(displayKey, messages) {
  return (
    !displayKey ||
    !displayKey.startsWith("mod.") ||
    Boolean(messages && messages[displayKey])
  );
}

export default function ConfiguredSideNav({ menus }) {
  const intl = useIntl();
  const location = useLocation();
  const messages = intl.messages;
  const visibleMenus = useMemo(() => {
    const filter = (items, level = 0) =>
      items
        .filter(
          ({ menu }) =>
            menu.isActive &&
            !legacyResults.has(menu.elementId) &&
            hasModuleLabel(menu.displayKey, messages),
        )
        .map((item) => ({
          ...item,
          menu: {
            ...item.menu,
            actionURL: canonicalMenuUrl(item.menu.actionURL),
          },
          childMenus: filter(item.childMenus || [], level + 1),
        }))
        .filter(
          (item) =>
            !(
              level === 0 &&
              item.menu.presentationStyle === "section" &&
              item.childMenus.length === 0
            ),
        );
    return filter(menus || []);
  }, [menus, messages]);
  const expandedMenus = useMenuAutoExpand(visibleMenus);
  const label = (key) => intl.formatMessage({ id: key, defaultMessage: key });

  const renderItem = (item, level = 0, allowSection = level === 0) => {
    const { menu, childMenus, routeActive, activeDescendantId, expanded } =
      item;
    const id = menu.elementId || menu.id;
    if (level === 0 && allowSection && menu.presentationStyle === "section") {
      return (
        <React.Fragment key={id}>
          <SideNavDivider />
          <li className="configured-nav-section">
            <h2>{label(menu.displayKey)}</h2>
          </li>
          {childMenus.map((child) => renderItem(child, level, false))}
        </React.Fragment>
      );
    }
    if (childMenus.length) {
      return (
        <SideNavMenu
          // Carbon owns expansion internally. Reinitialize only when navigation
          // changes the active descendant, preserving manual folds in between.
          key={`${id}:${activeDescendantId || ""}`}
          ref={(button) => {
            if (button) {
              button.id = id;
              button.dataset.cy = id.replace(/[^\w\s]/gi, "_");
            }
          }}
          title={label(menu.displayKey)}
          renderIcon={icons[menu.icon]}
          defaultExpanded={expanded}
          isActive={routeActive}
        >
          {childMenus.map((child) => renderItem(child, level + 1))}
        </SideNavMenu>
      );
    }
    // A new-window item is left to the browser: a router Link would navigate
    // the current tab.
    const internal =
      menu.actionURL?.startsWith("/") &&
      !menu.actionURL.startsWith("//") &&
      !menu.openInNewWindow;
    const unavailable = !menu.actionURL;
    const Item = level === 0 ? SideNavLink : SideNavMenuItem;
    const destination = unavailable
      ? { as: "span", "aria-disabled": true, tabIndex: -1 }
      : internal
        ? { as: Link, to: reportingMenuDestination(menu.actionURL, location) }
        : {
            href: menu.actionURL,
            target: menu.openInNewWindow ? "_blank" : undefined,
            rel: menu.openInNewWindow ? "noopener noreferrer" : undefined,
          };
    return (
      <Item
        key={id}
        {...destination}
        {...(level === 0 ? { renderIcon: icons[menu.icon] } : {})}
        id={`${id}_nav`}
        data-cy={id.replace(/[^\w\s]/gi, "_")}
        className={unavailable ? "configured-nav-unavailable" : undefined}
        isActive={routeActive}
        aria-current={routeActive ? "page" : undefined}
      >
        <span id={id}>
          {label(menu.displayKey)}
          {unavailable && menu.toolTipKey && messages[menu.toolTipKey] && (
            <small>{label(menu.toolTipKey)}</small>
          )}
        </span>
      </Item>
    );
  };
  return expandedMenus.map((item, index) => {
    const followsSection =
      index > 0 &&
      expandedMenus[index - 1].menu.presentationStyle === "section";
    const rendered = renderItem(item);
    if (followsSection && item.menu.presentationStyle !== "section") {
      const id = item.menu.elementId || item.menu.id;
      return (
        <React.Fragment key={`divider-${id}`}>
          <SideNavDivider />
          {rendered}
        </React.Fragment>
      );
    }
    return rendered;
  });
}
