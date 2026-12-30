/** The report whose layout Report Management configures (the patient report). */
export const CONFIGURABLE_REPORT = "patientCILNSP_vreduit";

/** The menu entry whose branch lists the reports. */
export const REPORTS_MENU = "menu_reports";

/** Pages in the Reports menu that are not reports. */
const NOT_REPORTS = ["/ReportPrintQueue", "/SentMessages", "/dashboards/"];

const keyOf = (link) => {
  const query = link.includes("?") ? link.slice(link.indexOf("?") + 1) : "";
  return new URLSearchParams(query).get("report") || link;
};

const findBranch = (items, elementId) => {
  for (const entry of items || []) {
    if (entry.menu?.elementId === elementId) {
      return entry;
    }
    const found = findBranch(entry.childMenus, elementId);
    if (found) {
      return found;
    }
  }
  return null;
};

const active = (entry) => entry.menu?.isActive !== false;

/**
 * The reports a user prints from the Reports menu, in its order, each with the
 * menu entry it sits under as its category ("Reports" for one at the top). The
 * list follows the menu the header shows, read from /rest/menu, so a report
 * family a site turned on (Study, Tuberculosis, turnaround time, vector
 * surveillance) is listed and one it turned off is not. A report listed in
 * two places is listed once.
 */
export const reportCatalog = (intl, menu) => {
  const reports = [];
  const seen = new Set();
  const nameOf = (entry) =>
    intl.formatMessage({
      id: entry.menu.displayKey,
      defaultMessage: entry.menu.elementId,
    });
  const walk = (entry, category) => {
    const children = (entry.childMenus || []).filter(active);
    if (children.length > 0) {
      children.forEach((child) => walk(child, nameOf(entry)));
      return;
    }
    const link = entry.menu.actionURL;
    if (!link || NOT_REPORTS.some((page) => link.includes(page))) {
      return;
    }
    const key = keyOf(link);
    if (seen.has(key)) {
      return;
    }
    seen.add(key);
    reports.push({
      id: key,
      name: nameOf(entry),
      category,
      configurable: key === CONFIGURABLE_REPORT,
    });
  };
  const branch = findBranch(menu, REPORTS_MENU);
  if (branch && active(branch)) {
    (branch.childMenus || [])
      .filter(active)
      .forEach((entry) => walk(entry, nameOf(branch)));
  }
  return reports;
};
