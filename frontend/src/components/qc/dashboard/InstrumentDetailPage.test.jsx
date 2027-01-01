import React from "react";
import { act, render, screen, within } from "@testing-library/react";
import "@testing-library/jest-dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { BrowserRouter, Route } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";

import messages from "../../../languages/en.json";
import { getFromOpenElisServer } from "../../utils/Utils";
import InstrumentDetailPage from "./InstrumentDetailPage";

vi.mock("../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  toLocalIsoDate: (date) => date.toISOString().slice(0, 10),
}));

vi.mock("../charts/LeveyJenningsChart", () => ({
  default: ({ data }) => (
    <div>{data.map((point) => point.value).join(", ")}</div>
  ),
}));

const renderPage = () =>
  render(
    <BrowserRouter>
      <IntlProvider locale="en" messages={messages}>
        <Route path="/analyzers/qc/instruments/:instrumentId">
          <InstrumentDetailPage />
        </Route>
      </IntlProvider>
    </BrowserRouter>,
  );

describe("InstrumentDetailPage analyzer context", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    window.scrollTo = vi.fn();
    window.history.replaceState(
      {},
      "",
      "/analyzers/qc/instruments/42?returnTo=%2Fanalyzers%3Fsearch%3Dgene%26status%3DACTIVE",
    );
    getFromOpenElisServer.mockImplementation((url, callback) => {
      callback(
        url === "/rest/qc/dashboard/instruments/42"
          ? {
              instrumentId: "42",
              instrumentName: "GeneXpert - Main Lab",
              instrumentType: "GeneXpert",
              instrumentLocation: "Molecular Biology",
              complianceColor: "NOT_CONFIGURED",
              analyteDetails: [],
              activeControlLots: 0,
            }
          : [],
      );
    });
  });

  it("opens the linked QC detail at the top of the page", async () => {
    let resolveInstrument;
    getFromOpenElisServer.mockImplementation((_url, callback) => {
      resolveInstrument = callback;
    });

    renderPage();

    expect(window.scrollTo).toHaveBeenCalledTimes(1);

    act(() => {
      resolveInstrument({
        instrumentId: "42",
        instrumentName: "GeneXpert - Main Lab",
        instrumentType: "GeneXpert",
        instrumentLocation: "Molecular Biology",
        complianceColor: "NOT_CONFIGURED",
        analyteDetails: [],
        activeControlLots: 0,
      });
    });

    await screen.findByRole("heading", {
      level: 1,
      name: "GeneXpert - Main Lab",
    });

    expect(window.scrollTo).toHaveBeenCalledTimes(2);
    expect(window.scrollTo).toHaveBeenCalledWith({
      top: 0,
      left: 0,
      behavior: "auto",
    });
  });

  it("shows a linkable breadcrumb back to the exact analyzer dashboard state", async () => {
    renderPage();

    expect(
      await screen.findByRole("heading", {
        level: 1,
        name: "GeneXpert - Main Lab",
      }),
    ).toBeVisible();

    const breadcrumb = screen.getByRole("navigation", { name: "Breadcrumb" });
    const breadcrumbQueries = within(breadcrumb);
    expect(
      breadcrumbQueries.getByRole("link", { name: "Instruments" }),
    ).toHaveAttribute("href", "/analyzers?search=gene&status=ACTIVE");
    expect(
      breadcrumbQueries.getByRole("link", {
        name: "Quality Control Dashboard",
      }),
    ).toHaveAttribute("href", "/qa/qc/dashboard");
    const currentCrumb = breadcrumb.querySelector('[aria-current="page"]');
    expect(currentCrumb).toHaveTextContent("GeneXpert - Main Lab");
  });

  it("restores the selected QC view from the URL and preserves the analyzer return path", async () => {
    window.history.replaceState(
      {},
      "",
      "/analyzers/qc/instruments/42?returnTo=%2Fanalyzers%3Fsearch%3Dgene%26status%3DACTIVE&view=chart",
    );

    renderPage();

    const chartTab = await screen.findByRole("tab", {
      name: "Control Chart",
    });
    const activityTab = screen.getByRole("tab", {
      name: "Activity Timeline",
    });
    expect(chartTab).toHaveAttribute("aria-selected", "true");

    await userEvent.click(activityTab);

    const params = new URLSearchParams(window.location.search);
    expect(params.get("view")).toBe("activity");
    expect(params.get("returnTo")).toBe("/analyzers?search=gene&status=ACTIVE");
    expect(activityTab).toHaveAttribute("aria-selected", "true");
  });

  it("loads recorded lots through the chart tab even without dashboard analyte summaries", async () => {
    const instrumentResponse = getFromOpenElisServer.getMockImplementation();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/qc/controlLots?instrumentId=42")
        return callback([
          {
            id: "normal",
            lotNumber: "SHARED",
            controlLevel: "NORMAL",
            testId: "test-a",
            productName: "Control",
            testName: "Viral load",
          },
          {
            id: "high",
            lotNumber: "SHARED",
            controlLevel: "HIGH",
            testId: "test-a",
            productName: "Control",
            testName: "Viral load",
          },
        ]);
      if (url === "/rest/qc/charts/high")
        return callback({
          dataPoints: [
            { resultId: "recorded", value: 1009.64, controlLevel: "HIGH" },
          ],
        });
      if (url === "/rest/qc/charts/normal") return callback({ dataPoints: [] });
      if (url.endsWith("/statistics"))
        return callback({
          mean: 1009.64,
          resultCount: url.includes("/high/") ? 1 : 0,
        });
      if (url.includes("ruleConfig/enabled"))
        return callback([{ id: "rule", ruleCode: "1_3s", enabled: true }]);
      instrumentResponse(url, callback);
    });
    renderPage();
    await userEvent.click(
      await screen.findByRole("tab", { name: "Control Chart", exact: true }),
    );
    await userEvent.click(
      await screen.findByRole("tab", { name: "High", exact: true }),
    );
    expect(await screen.findByTestId("chart-panel-HIGH")).toHaveTextContent(
      "1009.64",
    );
    expect(
      screen.getByRole("combobox", { name: "Control lot", exact: true }),
    ).toHaveTextContent("SHARED — High — Viral load");
    expect(await screen.findByText("1_3s")).toBeVisible();
    expect(
      screen.queryByTestId("control-chart-detail-header"),
    ).not.toBeInTheDocument();
    expect(new URLSearchParams(window.location.search).get("returnTo")).toBe(
      "/analyzers?search=gene&status=ACTIVE",
    );
    await userEvent.click(
      screen.getByRole("tab", { name: "Normal", exact: true }),
    );
    expect(screen.getByTestId("chart-panel-NORMAL")).not.toHaveTextContent(
      "1009.64",
    );
  });

  it("keeps custom levels and same-product analytes distinguishable", async () => {
    const instrumentResponse = getFromOpenElisServer.getMockImplementation();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url.includes("/controlLots?"))
        return callback([
          {
            id: "hiv",
            lotNumber: "SHARED",
            controlLevel: "LPC",
            testId: "a",
            testName: "HIV RNA",
            productName: "Control",
          },
          {
            id: "hcv",
            lotNumber: "SHARED",
            controlLevel: "LPC",
            testId: "b",
            testName: "HCV RNA",
            productName: "Control",
          },
        ]);
      if (url === "/rest/qc/charts/hiv")
        return callback({
          dataPoints: [
            { resultId: "one", value: 1009.64, controlLevel: "LPC" },
          ],
        });
      if (url === "/rest/qc/charts/hcv")
        return callback({
          dataPoints: [{ resultId: "two", value: 42.5, controlLevel: "LPC" }],
        });
      if (url.endsWith("/statistics")) return callback({ mean: 10 });
      instrumentResponse(url, callback);
    });
    renderPage();
    await userEvent.click(
      await screen.findByRole("tab", { name: "Control Chart", exact: true }),
    );
    expect(
      await screen.findByRole("tab", { name: "LPC", exact: true }),
    ).toBeVisible();
    expect(await screen.findByTestId("chart-panel-LPC")).toHaveTextContent(
      "1009.64",
    );
    await userEvent.click(
      screen.getByRole("combobox", { name: "Control lot", exact: true }),
    );
    expect(
      screen.getByRole("option", {
        name: "SHARED — LPC — HIV RNA",
        exact: true,
      }),
    ).toBeVisible();
    await userEvent.click(
      screen.getByRole("option", {
        name: "SHARED — LPC — HCV RNA",
        exact: true,
      }),
    );
    expect(await screen.findByTestId("chart-panel-LPC")).toHaveTextContent(
      "42.5",
    );
    expect(screen.getByTestId("chart-panel-LPC")).not.toHaveTextContent(
      "1009.64",
    );
  });

  it("shows an unconfigured operational QC state without exposing a bare database id", async () => {
    renderPage();

    const statusHeader = await screen.findByTestId(
      "instrument-detail-modal-header",
    );
    expect(within(statusHeader).getByText("Not configured")).toBeVisible();
    expect(within(statusHeader).getByText("GeneXpert")).toBeVisible();
    expect(within(statusHeader).getByText("Molecular Biology")).toBeVisible();
    expect(within(statusHeader).queryByText("42")).not.toBeInTheDocument();
    expect(screen.queryByText("In Control")).not.toBeInTheDocument();
    expect(
      screen.getByText(
        "No active control lots or QC results are linked to this analyzer.",
      ),
    ).toBeVisible();
  });

  it("links an analyte whose latest control was recorded on a run to that run (OGC-1200 FR-G2)", async () => {
    getFromOpenElisServer.mockImplementation((url, callback) =>
      callback(
        url === "/rest/qc/dashboard/instruments/42"
          ? {
              instrumentId: "42",
              instrumentName: "GeneXpert - Main Lab",
              complianceColor: "GREEN",
              analyteDetails: [
                {
                  testId: "1",
                  testName: "Glucose",
                  latestZScore: 0.4,
                  lastRunTime: "2026-11-25T08:00:00Z",
                  lastRunId: 42,
                },
                {
                  testId: "2",
                  testName: "Cholesterol",
                  latestZScore: 0.1,
                  lastRunTime: "2026-11-25T08:00:00Z",
                },
              ],
              activeControlLots: 1,
            }
          : [],
      ),
    );

    renderPage();

    const link = await screen.findByTestId("analyte-run-1");
    expect(link).toHaveTextContent("Latest control on RUN-42");
    expect(link).toHaveAttribute("href", "/Results?run=42");
    expect(screen.queryByTestId("analyte-run-2")).not.toBeInTheDocument();
  });
});
