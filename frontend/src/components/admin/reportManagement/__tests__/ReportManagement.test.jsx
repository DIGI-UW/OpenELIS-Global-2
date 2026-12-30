/**
 * OGC-1111: Report Management, the Print defaults tile and the report list.
 */
import React from "react";
import { act, fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../../languages/en.json";
import {
  getFromOpenElisServer,
  postToOpenElisServerFullResponse,
} from "../../../utils/Utils";
import ReportManagement from "../ReportManagement";
import { reportCatalog } from "../reportCatalog";

vi.mock("../../../utils/Utils", async (importOriginal) => ({
  ...(await importOriginal()),
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerFullResponse: vi.fn(),
}));

const menu = (overrides = {}) => ({
  menuList: [
    {
      id: "57",
      name: "additional site info",
      value: "Call 0800",
      valueType: "freeText",
      lastupdated: 50,
    },
    {
      id: "54",
      name: "reportPageNumbers",
      value: "false",
      valueType: "boolean",
      lastupdated: 100,
    },
    {
      id: "176",
      name: "reportPaperSize",
      value: overrides.paper || "A4",
      valueType: "dictionary",
      lastupdated: overrides.paperVersion || 200,
    },
    {
      id: "200",
      name: "envReportResultsLayout",
      value: "Table",
      valueType: "dictionary",
      lastupdated: 300,
    },
  ],
});

/**
 * The settings as the save reads them back: each a version newer than the one
 * the page loaded, so a save that sent the stored version instead of the
 * loaded one would overwrite a change made in between.
 */
const DETAIL = {
  54: { paramName: "reportPageNumbers", value: "false", lastupdated: 998 },
  176: {
    paramName: "reportPaperSize",
    value: "A4",
    dictionaryValues: ["A4", "Letter", "Legal"],
    lastupdated: 999,
  },
  200: {
    paramName: "envReportResultsLayout",
    value: "Table",
    dictionaryValues: ["Table", "List"],
    lastupdated: 300,
  },
};

const item = (
  elementId,
  displayKey,
  actionURL,
  children = [],
  isActive = true,
) => ({
  menu: { elementId, displayKey, actionURL, isActive },
  childMenus: children,
});

/** The Reports branch of /rest/menu, as the header shows it. */
const MENU_TREE = [
  item("menu_home", "banner.menu.home", "/", []),
  item("menu_reports", "banner.menu.reports", null, [
    item(
      "menu_reports_management_overview",
      "sideNav.title.managementOverview",
      "/dashboards/management",
    ),
    item(
      "menu_reports_routine",
      "banner.menu.reports.routine",
      "/RoutineReports",
      [
        item(
          "menu_reports_status_patient",
          "openreports.patientTestStatus",
          "/Report?type=patient&report=patientCILNSP_vreduit",
        ),
        item("menu_reports_aggregate", "openreports.aggregate.title", null, [
          item(
            "menu_reports_aggregate_statistics",
            "openreports.stat.aggregate",
            "/Report?type=indicator&report=statisticsReport",
          ),
        ]),
        item(
          "menu_reports_printqueue",
          "sidenav.label.reports.printQueue",
          "/ReportPrintQueue",
        ),
        item("menu_reports_management", "openreports.management.title", null, [
          item(
            "menu_reports_management_rejection",
            "openreports.mgt.rejection",
            "/Report?type=indicator&report=sampleRejectionReport",
          ),
          item(
            "menu_reports_validation_backlog",
            "banner.menu.report.validation.backlog",
            "/ReportPrint?type=indicator&report=validationBacklog",
          ),
          item(
            "menu_reports_auditTrail",
            "reports.auditTrail",
            "/AuditTrailReport",
            [],
            false,
          ),
        ]),
        item(
          "menu_reports_sentmessages",
          "sidenav.label.reports.sentMessages",
          "/SentMessages",
        ),
      ],
    ),
    item("menu_reports_study", "banner.menu.reports.study", "/StudyReports", [
      item("menu_reports_indicator", "reports.label.indicator", null, [
        item(
          "menu_reports_validation_backlog.study",
          "banner.menu.report.validation.backlog",
          "/ReportPrint?type=indicator&report=validationBacklog",
        ),
      ]),
      item("menu_reports_export", "reports.export.byDate", null, [
        item(
          "menu_reports_export_general",
          "reports.export.general",
          "/Report?type=patient&report=CIStudyExport",
        ),
        item(
          "menu_reports_export_valid",
          "reports.export.valid",
          "/Report?type=patient&report=CISampleExport",
          [],
          false,
        ),
      ]),
    ]),
    item("menu_report_microbiology", "banner.menu.microbiology", null, [
      item("menu_tb_report", "banner.menu.microbiology_tb", "", [
        item(
          "menu_tb_patient_report",
          "openreports.patientreports.title",
          "/Report?type=patient&report=TBPatientReport",
        ),
      ]),
    ]),
    item("menu_reports_tatreport", "sideNav.title.tatreport", "/TATReport"),
    item(
      "menu_reports_environmental",
      "sideNav.title.environmentalReports",
      "",
      [
        item(
          "menu_reports_environmental_laporanhasil",
          "sideNav.label.laporanHasil",
          "/LaporanHasil",
        ),
      ],
      false,
    ),
    item(
      "menu_reports_vectorsurveillance",
      "vectorReport.title",
      "/VectorSurveillanceReport",
    ),
  ]),
];

const IDS = { formatMessage: ({ id }) => messages[id] || id };

let served;

const answer = (status, body = {}) => ({
  status,
  json: () => Promise.resolve(body),
});

const renderPage = async () => {
  render(
    <IntlProvider locale="en" messages={messages}>
      <MemoryRouter>
        <ReportManagement />
      </MemoryRouter>
    </IntlProvider>,
  );
  await screen.findByRole("radio", { name: "A4 (210 × 297 mm)" });
};

const save = () => screen.getByRole("button", { name: "Save" });

const posted = () =>
  postToOpenElisServerFullResponse.mock.calls.map(([url, body]) => {
    const form = JSON.parse(body);
    return [url, form.value, form.lastupdated];
  });

describe("Report Management", () => {
  beforeEach(() => {
    served = menu();
    getFromOpenElisServer.mockReset();
    postToOpenElisServerFullResponse.mockReset();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/PrintedReportsConfigurationMenu") {
        callback(served);
        return;
      }
      if (url === "/rest/menu") {
        callback(MENU_TREE);
        return;
      }
      callback(DETAIL[url.split("=")[1]]);
    });
    postToOpenElisServerFullResponse.mockImplementation((url, body, callback) =>
      callback(answer(200)),
    );
  });

  it("names the page under Admin Management", async () => {
    await renderPage();
    expect(
      screen.getByRole("heading", { name: "Report Management" }),
    ).toBeInTheDocument();
    expect(
      screen.getByText("Choose how OpenELIS prints reports for this lab."),
    ).toBeInTheDocument();
    expect(screen.getByText("Admin Management")).toBeInTheDocument();
  });

  it("shows the stored print defaults and keeps Save off until one changes", async () => {
    await renderPage();
    expect(
      screen.getByRole("radio", { name: "A4 (210 × 297 mm)" }),
    ).toBeChecked();
    expect(
      screen.getByRole("radio", { name: "US Letter (8.5 × 11 in)" }),
    ).not.toBeChecked();
    expect(
      screen.getByRole("switch", { name: /Page numbers on other reports/ }),
    ).not.toBeChecked();
    expect(screen.getByRole("radio", { name: "Table" })).toBeChecked();
    expect(screen.queryByText("Call 0800")).toBeNull();
    expect(save()).toBeDisabled();

    fireEvent.click(screen.getByRole("radio", { name: "List" }));
    expect(save()).toBeEnabled();
    fireEvent.click(screen.getByRole("radio", { name: "Table" }));
    expect(save()).toBeDisabled();
  });

  it("saves only the changed defaults with the version it loaded, then reads them back", async () => {
    await renderPage();
    fireEvent.click(
      screen.getByRole("radio", { name: "US Letter (8.5 × 11 in)" }),
    );
    fireEvent.click(
      screen.getByRole("switch", { name: /Page numbers on other reports/ }),
    );
    served = menu({ paper: "Letter", paperVersion: 201 });
    served.menuList[1] = { ...served.menuList[1], value: "true" };

    await act(async () => {
      fireEvent.click(save());
    });

    expect(posted()).toEqual([
      ["/rest/PrintedReportsConfiguration?ID=176", "Letter", 200],
      ["/rest/PrintedReportsConfiguration?ID=54", "true", 100],
    ]);
    expect(
      await screen.findByText(
        "Print defaults saved. New reports use them from now on.",
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("radio", { name: "US Letter (8.5 × 11 in)" }),
    ).toBeChecked();
    expect(
      getFromOpenElisServer.mock.calls.filter(
        ([url]) => url === "/rest/PrintedReportsConfigurationMenu",
      ),
    ).toHaveLength(2);
    expect(save()).toBeDisabled();
  });

  it("says when someone else changed a default meanwhile and shows the latest value", async () => {
    postToOpenElisServerFullResponse.mockImplementation((url, body, callback) =>
      callback(answer(409)),
    );
    await renderPage();
    fireEvent.click(
      screen.getByRole("radio", { name: "US Letter (8.5 × 11 in)" }),
    );
    served = menu({ paper: "Legal", paperVersion: 250 });

    await act(async () => {
      fireEvent.click(save());
    });

    expect(
      await screen.findByText(
        "Paper size was changed by someone else since this page loaded. The page now shows the latest values: check them and save again.",
      ),
    ).toBeInTheDocument();
    expect(screen.getByRole("radio", { name: "Legal" })).toBeChecked();
    expect(
      screen.getByRole("radio", { name: "US Letter (8.5 × 11 in)" }),
    ).not.toBeChecked();
    expect(save()).toBeDisabled();
  });

  it("shows the reason a value was refused and keeps the entry", async () => {
    postToOpenElisServerFullResponse.mockImplementation((url, body, callback) =>
      callback(answer(400, { error: "Field value is an invalid option" })),
    );
    await renderPage();
    fireEvent.click(screen.getByRole("radio", { name: "List" }));

    await act(async () => {
      fireEvent.click(save());
    });

    expect(
      await screen.findByText(
        "Environmental results report layout was not saved: Field value is an invalid option",
      ),
    ).toBeInTheDocument();
    expect(screen.getByRole("radio", { name: "List" })).toBeChecked();
    expect(save()).toBeEnabled();
  });

  it("stops at the first refused default and leaves the rest unsaved", async () => {
    postToOpenElisServerFullResponse.mockImplementation((url, body, callback) =>
      callback(answer(400, { error: "Refused" })),
    );
    await renderPage();
    fireEvent.click(
      screen.getByRole("radio", { name: "US Letter (8.5 × 11 in)" }),
    );
    fireEvent.click(screen.getByRole("radio", { name: "List" }));

    await act(async () => {
      fireEvent.click(save());
    });

    expect(
      await screen.findByText("Paper size was not saved: Refused"),
    ).toBeInTheDocument();
    expect(posted()).toHaveLength(1);
    expect(screen.getByRole("radio", { name: "List" })).toBeChecked();
  });

  it("names the defaults already saved when a later one was changed by someone else", async () => {
    postToOpenElisServerFullResponse.mockImplementation((url, body, callback) =>
      callback(answer(url.endsWith("ID=200") ? 409 : 200)),
    );
    await renderPage();
    fireEvent.click(
      screen.getByRole("radio", { name: "US Letter (8.5 × 11 in)" }),
    );
    fireEvent.click(screen.getByRole("radio", { name: "List" }));
    served = menu({ paper: "Letter", paperVersion: 201 });

    await act(async () => {
      fireEvent.click(save());
    });

    expect(
      await screen.findByText(
        "Saved Paper size. Environmental results report layout was changed by someone else since this page loaded, so it was not saved. The page now shows the latest values: check them and save again.",
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("radio", { name: "US Letter (8.5 × 11 in)" }),
    ).toBeChecked();
    expect(screen.getByRole("radio", { name: "Table" })).toBeChecked();
    expect(save()).toBeDisabled();
  });

  it("says a default could not be saved when the server gives no reason", async () => {
    postToOpenElisServerFullResponse.mockImplementation((url, body, callback) =>
      callback(answer(503)),
    );
    await renderPage();
    fireEvent.click(screen.getByRole("radio", { name: "List" }));

    await act(async () => {
      fireEvent.click(save());
    });

    expect(
      await screen.findByText(
        "Environmental results report layout could not be saved. Press Save to try again.",
      ),
    ).toBeInTheDocument();
    expect(screen.getByRole("radio", { name: "List" })).toBeChecked();
  });

  it("locks the defaults while they save", async () => {
    let answerSave;
    postToOpenElisServerFullResponse.mockImplementation(
      (url, body, callback) => {
        answerSave = () => callback(answer(200));
      },
    );
    await renderPage();
    fireEvent.click(screen.getByRole("radio", { name: "List" }));

    fireEvent.click(save());

    await waitFor(() => expect(answerSave).toBeDefined());
    expect(screen.getByRole("radio", { name: "Table" })).toBeDisabled();
    expect(
      screen.getByRole("radio", { name: "US Letter (8.5 × 11 in)" }),
    ).toBeDisabled();
    expect(
      screen.getByRole("switch", { name: /Page numbers on other reports/ }),
    ).toBeDisabled();

    await act(async () => {
      answerSave();
    });

    expect(
      await screen.findByText(
        "Print defaults saved. New reports use them from now on.",
      ),
    ).toBeInTheDocument();
    expect(screen.getByRole("radio", { name: "Table" })).toBeEnabled();
  });

  it("lists the patient report and hides the reports managed in code until asked", async () => {
    await renderPage();
    const list = await screen.findByTestId("report-list");
    const row = await within(list).findByTestId("report-patientCILNSP_vreduit");
    expect(within(row).getByText("Patient Status Report")).toBeInTheDocument();
    expect(within(row).getByText("Routine")).toBeInTheDocument();
    expect(within(row).getByText("Shipped default")).toBeInTheDocument();
    expect(within(list).queryByText("Statistics Report")).toBeNull();
    const hidden = reportCatalog(IDS, MENU_TREE).filter(
      (report) => !report.configurable,
    ).length;
    expect(screen.getByTestId("report-list-hidden")).toHaveTextContent(
      `${hidden} reports are managed in code and hidden.`,
    );

    fireEvent.click(
      screen.getByRole("switch", { name: "Show not configurable" }),
    );

    const statistics = within(list).getByTestId("report-statisticsReport");
    expect(
      within(statistics).getByText("Statistics Report"),
    ).toBeInTheDocument();
    expect(
      within(statistics).getByText("Aggregate Reports"),
    ).toBeInTheDocument();
    expect(within(statistics).getByText("Managed in code")).toBeInTheDocument();
    expect(within(list).queryByText("Report Print Queue")).toBeNull();
    expect(within(list).queryByText("Sent Messages")).toBeNull();
    expect(screen.queryByTestId("report-list-hidden")).toBeNull();
  });

  it("lists the Study, Tuberculosis, turnaround time and vector reports of the Reports menu", async () => {
    await renderPage();
    fireEvent.click(
      await screen.findByRole("switch", { name: "Show not configurable" }),
    );
    const list = screen.getByTestId("report-list");

    const tb = within(list).getByTestId("report-TBPatientReport");
    expect(within(tb).getByText("Tuberculosis")).toBeInTheDocument();
    expect(
      within(within(list).getByTestId("report-CIStudyExport")).getByText(
        "Export By Date",
      ),
    ).toBeInTheDocument();
    expect(within(list).getByText("Turn Around Time")).toBeInTheDocument();
    expect(within(list).getByText("Vector Surveillance")).toBeInTheDocument();
    expect(within(list).getAllByText("Delayed Validation")).toHaveLength(1);
    expect(within(list).queryByText("Compliance Report")).toBeNull();
    expect(within(list).queryByText("Management Overview")).toBeNull();
  });

  it("says so when the report list cannot be loaded", async () => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/menu") {
        callback(undefined);
        return;
      }
      if (url === "/rest/PrintedReportsConfigurationMenu") {
        callback(served);
        return;
      }
      callback(DETAIL[url.split("=")[1]]);
    });
    await renderPage();

    expect(
      await screen.findByText(messages["admin.reports.list.loadFailed"]),
    ).toBeInTheDocument();
    expect(screen.queryByTestId("report-list")).toBeNull();
  });

  it("searches the list by name and by category", async () => {
    await renderPage();
    await screen.findByTestId("report-patientCILNSP_vreduit");
    fireEvent.click(
      screen.getByRole("switch", { name: "Show not configurable" }),
    );
    const search = screen.getByRole("searchbox");

    fireEvent.change(search, { target: { value: "aggregate" } });
    const list = screen.getByTestId("report-list");
    await waitFor(() =>
      expect(within(list).queryByText("Rejection Report")).toBeNull(),
    );
    expect(within(list).getByText("Statistics Report")).toBeInTheDocument();

    fireEvent.change(search, { target: { value: "rejection" } });
    await waitFor(() =>
      expect(within(list).queryByText("Statistics Report")).toBeNull(),
    );
    expect(
      within(list).getAllByText("Rejection Report").length,
    ).toBeGreaterThan(0);

    fireEvent.change(search, { target: { value: "no such report" } });
    expect(
      await within(list).findByText("No reports match your search."),
    ).toBeInTheDocument();
  });

  it("says so when the print defaults cannot be loaded", async () => {
    getFromOpenElisServer.mockImplementation((url, callback) =>
      callback(undefined),
    );
    render(
      <IntlProvider locale="en" messages={messages}>
        <MemoryRouter>
          <ReportManagement />
        </MemoryRouter>
      </IntlProvider>,
    );
    expect(
      await screen.findByText(messages["admin.reports.defaults.loadFailed"]),
    ).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Save" })).toBeNull();
    expect(screen.queryByRole("radio")).toBeNull();
  });
});

describe("reportCatalog", () => {
  it("takes every active report of the Reports menu once, with only the patient report configurable", () => {
    const reports = reportCatalog(IDS, MENU_TREE);
    expect(reports.filter((report) => report.configurable)).toEqual([
      expect.objectContaining({ id: "patientCILNSP_vreduit" }),
    ]);
    expect(reports.map((report) => [report.id, report.category])).toEqual([
      ["patientCILNSP_vreduit", "Routine"],
      ["statisticsReport", "Aggregate Reports"],
      ["sampleRejectionReport", "Management Reports"],
      ["validationBacklog", "Management Reports"],
      ["CIStudyExport", "Export By Date"],
      ["TBPatientReport", "Tuberculosis"],
      ["/TATReport", "Reports"],
      ["/VectorSurveillanceReport", "Reports"],
    ]);
  });

  it("is empty until the menu is known", () => {
    expect(reportCatalog(IDS, undefined)).toEqual([]);
    expect(
      reportCatalog(IDS, [item("menu_home", "banner.menu.home", "/")]),
    ).toEqual([]);
  });
});
