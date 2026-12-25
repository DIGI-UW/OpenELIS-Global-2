import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter, Route } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import messages from "../../../../languages/en.json";
import { ConfigurationContext } from "../../../layout/contexts";
import { loadLabClock, resetLabClock } from "../../../utils/labClock";
import { getFromOpenElisServer } from "../../../utils/Utils";
import ActiveViolationsBanner from "../ActiveViolationsBanner";
import ActivityTimelineTab from "../ActivityTimelineTab";
import AlertsTab from "../AlertsTab";
import BenchQcTab from "../BenchQcTab";
import InstrumentDetailModal from "../InstrumentDetailModal";
import InstrumentDetailPage from "../InstrumentDetailPage";
import InstrumentsTab from "../InstrumentsTab";

vi.mock("../../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerFullResponse: vi.fn(),
  toLocalIsoDate: (date) => date.toISOString().slice(0, 10),
}));

vi.mock("../../charts/LeveyJenningsChart", () => ({ default: () => null }));

// 10 June 2025, 14:30 on the clock of a lab in Kolkata.
const INSTANT = "2025-06-10T09:00:00Z";

// The endpoints send violation times as epoch milliseconds, instrument times as
// ISO instants and bench times as an ISO date and time without a zone.
const violation = (id, resolutionStatus) => ({
  id,
  severity: "REJECTION",
  ruleCode: `rule-${id}`,
  violationDateTime: Date.parse(INSTANT),
  acknowledgedDate:
    resolutionStatus === "ACKNOWLEDGED" ? Date.parse(INSTANT) : undefined,
  resolutionStatus,
});

const instrument = {
  instrumentId: "42",
  instrumentName: "GeneXpert",
  complianceColor: "GREEN",
  lastResultTime: INSTANT,
  analyteDetails: [{ testId: "1", testName: "Glucose", lastRunTime: INSTANT }],
};

const serve = (responses) =>
  getFromOpenElisServer.mockImplementation((url, callback) => {
    const path = Object.keys(responses).find((key) => url.startsWith(key));
    callback(path ? responses[path] : []);
  });

const renderOnSite = (dateLocale, component) =>
  render(
    <ConfigurationContext.Provider
      value={{ configurationProperties: { DEFAULT_DATE_LOCALE: dateLocale } }}
    >
      <IntlProvider locale="en" messages={messages}>
        <MemoryRouter initialEntries={["/analyzers/qc/instruments/42"]}>
          {component}
        </MemoryRouter>
      </IntlProvider>
    </ConfigurationContext.Provider>,
  );

// Both formats are checked, so the browser's own locale cannot satisfy them.
describe.each([
  ["fr-FR", "10/06/2025"],
  ["en-US", "06/10/2025"],
])("QC dashboard dates on a %s site", (dateLocale, day) => {
  beforeEach(async () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(Date.parse("2025-06-10T12:00:00Z"));
    getFromOpenElisServer.mockImplementation((url, callback) =>
      callback({ timezone: "Asia/Kolkata" }),
    );
    await loadLabClock();
  });

  afterEach(() => {
    resetLabClock();
    vi.useRealTimers();
    getFromOpenElisServer.mockReset();
  });

  test("the active violations banner", () => {
    serve({ "/rest/qc/violations": [violation("1", "UNRESOLVED")] });
    renderOnSite(dateLocale, <ActiveViolationsBanner />);

    expect(screen.getByText(`${day} 14:30`)).toBeInTheDocument();
  });

  test("the active and acknowledged alerts", () => {
    serve({
      "/rest/qc/violations": [
        violation("1", "UNRESOLVED"),
        violation("2", "ACKNOWLEDGED"),
      ],
    });
    renderOnSite(dateLocale, <AlertsTab />);

    expect(screen.getAllByText(`${day} 14:30`)).toHaveLength(2);
  });

  test("the activity timeline", () => {
    serve({ "/rest/qc/violations": [violation("1", "UNRESOLVED")] });
    renderOnSite(
      dateLocale,
      <ActivityTimelineTab instrument={instrument} open />,
    );

    expect(screen.getByText(`${day} 14:30`)).toBeInTheDocument();
  });

  test("the instruments list", () => {
    renderOnSite(dateLocale, <InstrumentsTab instruments={[instrument]} />);

    expect(screen.getByText(`${day} 14:30`)).toBeInTheDocument();
  });

  test("the instrument detail modal", () => {
    serve({});
    renderOnSite(
      dateLocale,
      <InstrumentDetailModal instrument={instrument} open onClose={vi.fn()} />,
    );

    expect(screen.getByText(`${day} 14:30`)).toBeInTheDocument();
  });

  test("the instrument detail page", () => {
    window.scrollTo = vi.fn();
    serve({ "/rest/qc/dashboard/instruments/42": instrument });
    renderOnSite(
      dateLocale,
      <Route path="/analyzers/qc/instruments/:instrumentId">
        <InstrumentDetailPage />
      </Route>,
    );

    expect(screen.getByText(`${day} 14:30`)).toBeInTheDocument();
  });

  test("the bench QC list, whose time names no zone and is shown as sent", () => {
    serve({
      "/rest/qc/dashboard/bench": [
        {
          testSectionId: "701",
          testId: "6601",
          source: "MANUAL",
          totalRuns: 1,
          failedRuns: 0,
          lastRun: "2025-06-10T09:00:00",
        },
      ],
    });
    renderOnSite(dateLocale, <BenchQcTab />);

    expect(screen.getByText(`${day} 09:00`)).toBeInTheDocument();
  });
});
