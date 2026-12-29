import { RoutineReportsMenu } from "../../reports/Routine";

/** The report whose layout Report Management configures (the patient report). */
export const CONFIGURABLE_REPORT = "patientCILNSP_vreduit";

/** Pages in the Reports menu that are not reports. */
const NOT_REPORTS = ["/ReportPrintQueue", "/SentMessages"];

const messageOf = (element) => ({
  id: element?.props?.id,
  defaultMessage: element?.props?.defaultMessage,
});

const keyOf = (link) => {
  const query = link.includes("?") ? link.slice(link.indexOf("?") + 1) : "";
  return new URLSearchParams(query).get("report") || link;
};

/**
 * The reports a user prints from the Reports menu, in its order, each with the
 * menu section it sits in as its category. The list follows the Reports menu
 * rather than the old report configuration table, which no page reads and
 * whose rows no longer match the reports OpenELIS prints.
 */
export const reportCatalog = (intl, menu = RoutineReportsMenu) =>
  menu.sideNavMenuItems.flatMap((section) =>
    section.SideNavMenuItem.filter(
      (item) => !NOT_REPORTS.some((page) => item.link.includes(page)),
    ).map((item) => {
      const key = keyOf(item.link);
      return {
        id: key,
        name: intl.formatMessage(messageOf(item.label)),
        category: intl.formatMessage(messageOf(section.title)),
        configurable: key === CONFIGURABLE_REPORT,
      };
    }),
  );
