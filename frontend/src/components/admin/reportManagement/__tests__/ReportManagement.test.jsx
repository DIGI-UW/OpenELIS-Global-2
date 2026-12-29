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
      await screen.findByText(messages["config.stale"]),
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
      await screen.findByText("Field value is an invalid option"),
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

    expect(await screen.findByText("Refused")).toBeInTheDocument();
    expect(posted()).toHaveLength(1);
    expect(screen.getByRole("radio", { name: "List" })).toBeChecked();
  });

  it("lists the patient report and hides the reports managed in code until asked", async () => {
    await renderPage();
    const list = screen.getByTestId("report-list");
    const row = within(list).getByTestId("report-patientCILNSP_vreduit");
    expect(within(row).getAllByText("Patient Status Report")).toHaveLength(2);
    expect(within(row).getByText("Shipped default")).toBeInTheDocument();
    expect(within(list).queryByText("Statistics Report")).toBeNull();
    const hidden = reportCatalog({
      formatMessage: ({ id }) => id,
    }).filter((report) => !report.configurable).length;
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

  it("searches the list by name and by category", async () => {
    await renderPage();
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
  it("takes every report of the Reports menu, with only the patient report configurable", () => {
    const reports = reportCatalog({ formatMessage: ({ id }) => id });
    expect(reports.filter((report) => report.configurable)).toEqual([
      expect.objectContaining({ id: "patientCILNSP_vreduit" }),
    ]);
    expect(reports.map((report) => report.id)).not.toContain(
      "/ReportPrintQueue",
    );
    expect(new Set(reports.map((report) => report.id)).size).toBe(
      reports.length,
    );
  });
});
