import React from "react";
import { act, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { MemoryRouter, Route, Router } from "react-router-dom";
import { createMemoryHistory } from "history";
import { vi } from "vitest";
import MicrobiologyWorklist from "../MicrobiologyWorklist";
import messages from "../../../languages/en.json";
import UserSessionDetailsContext from "../../../UserSessionDetailsContext";
import { ConfigurationContext } from "../../layout/Layout";
import { getFromOpenElisServer } from "../../utils/Utils";
import { loadLabClock, resetLabClock } from "../../utils/labClock";

vi.mock("../../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(actual.getFromOpenElisServer),
  };
});

vi.mock("../CaseWorkspaceService", () => ({
  searchCases: vi.fn().mockResolvedValue({ labUnits: [] }),
}));

const now = new Date(2026, 7, 4, 12, 0, 0);

const renderWorklist = (
  service,
  initialEntry = "/Microbiology/worklist",
  userSessionDetails = { roles: ["Global Administrator"] },
) =>
  render(
    <ConfigurationContext.Provider
      value={{ configurationProperties: { DEFAULT_DATE_LOCALE: "fr-FR" } }}
    >
      <MemoryRouter initialEntries={[initialEntry]}>
        <IntlProvider locale="en" messages={messages}>
          <UserSessionDetailsContext.Provider value={{ userSessionDetails }}>
            <MicrobiologyWorklist service={service} now={now} />
          </UserSessionDetailsContext.Provider>
          <Route
            render={({ location }) => (
              <output data-testid="microbiology-current-url">
                {location.pathname}
                {location.search}
              </output>
            )}
          />
        </IntlProvider>
      </MemoryRouter>
    </ConfigurationContext.Provider>,
  );

describe("MicrobiologyWorklist", () => {
  beforeEach(async () => {
    getFromOpenElisServer.mockImplementationOnce((url, callback) =>
      callback({ timezone: "Asia/Tokyo" }),
    );
    await loadLabClock();
  });
  afterEach(() => {
    vi.useRealTimers();
    resetLabClock();
  });

  it("shows due action and critical communication", async () => {
    const service = {
      getWorklistRows: vi.fn().mockResolvedValue({
        rows: [
          {
            caseId: "case-1",
            sampleItemId: "1001",
            accessionNumber: "LAB-1001",
            patientDisplay: "Mendez, Olivia",
            specimenDisplay: "Blood",
            stage: "AST_IN_PROGRESS",
            dueAction: "AST_REVIEW",
            urgency: "HIGH",
            priority: "STAT",
            lastActivityBy: "Morgan Lee",
            lastActivityAt: "2026-08-06T09:30:00Z",
            needsAstReview: true,
            hasOpenCriticalCommunication: true,
          },
        ],
        total: 1,
        page: 1,
        pageSize: 20,
        summary: {
          totalPending: 4,
          incubating: 1,
          growthDetected: 1,
          identification: 0,
          needsAstReview: 1,
          readyForCaseReview: 1,
          openCriticalFollowUps: 1,
          resistanceHits: {
            ESBL: 2,
            MRSA: 1,
            CRE: 0,
            VRE: 0,
            MDR: 1,
          },
        },
        recentActivity: [
          {
            caseId: "case-1",
            accessionNumber: "LAB-1001",
            activityType: "AST_REVIEWED",
            note: "AST run reviewed",
            occurredAt: "2026-08-06T09:30:00Z",
            performedByDisplay: "Morgan Lee",
          },
        ],
      }),
    };

    renderWorklist(service);

    expect(
      await screen.findByRole("heading", { name: "Microbiology worklist" }),
    ).toBeInTheDocument();
    expect(
      await screen.findByText("06/08/2026 18:30 GMT+9", {
        selector: ".microbiology-worklist__last-activity span",
      }),
    ).toBeInTheDocument();
    expect(
      screen.getByText("06/08/2026 18:30 GMT+9", {
        selector: ".microbiology-worklist__activity-meta span",
      }),
    ).toBeInTheDocument();
    expect(service.getWorklistRows).toHaveBeenCalledWith({
      grain: "cultures",
      status: "",
      labUnitIds: [],
      from: "",
      to: "",
      specimen: [],
      organism: [],
      origin: [],
      significance: [],
      stage: "",
      urgency: "",
      due: "",
      q: "",
      sort: "priority",
      page: 1,
      pageSize: 20,
    });
    const worklistRow = screen.getByTestId("microbiology-worklist-row-case-1");
    expect(screen.getByRole("columnheader", { name: "Lab #" })).toBeVisible();
    expect(
      screen.getByRole("columnheader", { name: "Patient or site" }),
    ).toBeVisible();
    expect(
      screen.getByRole("columnheader", { name: "Specimen" }),
    ).toBeVisible();
    expect(
      screen.getByRole("columnheader", { name: "Last activity by" }),
    ).toBeVisible();
    expect(worklistRow).toHaveTextContent("LAB-1001");
    expect(worklistRow).toHaveTextContent("Mendez, Olivia");
    expect(worklistRow).toHaveTextContent("Blood");
    expect(worklistRow).toHaveTextContent("Morgan Lee");
    expect(worklistRow).toHaveTextContent("AST Review");
    expect(worklistRow).toHaveTextContent("STAT");
    expect(worklistRow).not.toHaveTextContent("High");
    expect(worklistRow).toHaveTextContent("Critical communication");
    expect(
      screen.getByTestId("microbiology-worklist-summary-growth"),
    ).toHaveTextContent("Growth detected");
    expect(
      screen.getByTestId("microbiology-worklist-summary-critical"),
    ).toHaveTextContent("Open critical follow-ups");
    expect(
      screen.getByRole("heading", { name: "Today's resistance hits" }),
    ).toBeVisible();
    expect(
      screen.getByTestId("microbiology-resistance-hit-ESBL"),
    ).toHaveTextContent("2");
    await userEvent
      .setup()
      .click(screen.getByRole("button", { name: /Recent activity/ }));
    expect(screen.getByText("AST run reviewed")).toBeVisible();
    expect(screen.getAllByText("Morgan Lee")).toHaveLength(2);
  });

  it("shows a STAT or URGENT case's priority and the urgency of any other row", async () => {
    const service = {
      getWorklistRows: vi.fn().mockResolvedValue({
        rows: [
          {
            caseId: "case-stat",
            sampleItemId: "1001",
            stage: "RECEIVED",
            dueAction: "SETUP",
            urgency: "HIGH",
            priority: "STAT",
          },
          {
            caseId: "case-urgent",
            sampleItemId: "1002",
            stage: "RECEIVED",
            dueAction: "SETUP",
            urgency: "HIGH",
            priority: "URGENT",
          },
          {
            caseId: "case-review",
            sampleItemId: "1003",
            stage: "AST_IN_PROGRESS",
            dueAction: "AST_REVIEW",
            urgency: "HIGH",
            priority: "ROUTINE",
          },
        ],
        total: 3,
        page: 1,
        pageSize: 20,
      }),
    };

    renderWorklist(service);

    const stat = await screen.findByTestId(
      "microbiology-worklist-row-case-stat",
    );
    expect(within(stat).getByText("STAT")).toBeVisible();
    expect(
      within(
        screen.getByTestId("microbiology-worklist-row-case-urgent"),
      ).getByText("URGENT"),
    ).toBeVisible();
    expect(
      within(
        screen.getByTestId("microbiology-worklist-row-case-review"),
      ).getByText("High"),
    ).toBeVisible();
  });

  it("shows day-aware incubation detail and the accurate no-timing fallback", async () => {
    const service = {
      getWorklistRows: vi.fn().mockResolvedValue({
        rows: [
          {
            caseId: "case-timed",
            sampleItemId: "1001",
            stage: "INCUBATING",
            dueAction: "INCUBATING",
            incubationDay: 2,
            maxIncubationDays: 5,
            urgency: "ROUTINE",
          },
          {
            caseId: "case-fallback",
            sampleItemId: "1002",
            stage: "INCUBATING",
            dueAction: "INCUBATING",
            urgency: "ROUTINE",
          },
        ],
        total: 2,
        page: 1,
        pageSize: 20,
      }),
    };

    renderWorklist(service);

    const timed = await screen.findByTestId(
      "microbiology-worklist-row-case-timed",
    );
    const fallback = screen.getByTestId(
      "microbiology-worklist-row-case-fallback",
    );
    expect(timed).toHaveTextContent("Incubating");
    expect(timed).toHaveTextContent("Day 2 of 5");
    expect(fallback).toHaveTextContent("Incubating");
    expect(fallback).not.toHaveTextContent(/Day \d+ of \d+/);
  });

  it("preserves worklist filters when opening a case", async () => {
    const user = userEvent.setup();
    const service = {
      getWorklistRows: vi.fn().mockResolvedValue({
        rows: [
          {
            caseId: "case-1",
            sampleItemId: "1001",
            stage: "AST_IN_PROGRESS",
            dueAction: "AST_REVIEW",
            urgency: "HIGH",
            needsAstReview: true,
            hasOpenCriticalCommunication: false,
          },
        ],
        total: 1,
        page: 1,
        pageSize: 20,
      }),
    };

    renderWorklist(
      service,
      "/Microbiology/worklist?grain=cultures&urgency=HIGH&sort=newest",
    );

    await screen.findByRole("heading", { name: "Microbiology worklist" });
    await user.click(screen.getByRole("button", { name: "Row actions" }));
    await user.click(await screen.findByText("Open case"));

    await waitFor(() =>
      expect(screen.getByTestId("microbiology-current-url")).toHaveTextContent(
        "/Microbiology/cases/case-1?grain=cultures&urgency=HIGH&sort=newest",
      ),
    );
  });

  it("canonicalizes filter changes in the URL and re-queries the server", async () => {
    const user = userEvent.setup();
    const service = {
      getWorklistRows: vi.fn().mockResolvedValue({
        rows: [],
        total: 0,
        page: 1,
        pageSize: 20,
      }),
    };

    renderWorklist(service);

    await screen.findByRole("heading", { name: "Microbiology worklist" });
    await user.selectOptions(screen.getByLabelText("Stage"), "AST_IN_PROGRESS");

    await waitFor(() =>
      expect(screen.getByTestId("microbiology-current-url")).toHaveTextContent(
        "/Microbiology/worklist?grain=cultures&stage=AST_IN_PROGRESS",
      ),
    );
    await waitFor(() =>
      expect(service.getWorklistRows).toHaveBeenLastCalledWith({
        grain: "cultures",
        status: "",
        labUnitIds: [],
        from: "",
        to: "",
        specimen: [],
        organism: [],
        origin: [],
        significance: [],
        stage: "AST_IN_PROGRESS",
        urgency: "",
        due: "",
        q: "",
        sort: "priority",
        page: 1,
        pageSize: 20,
      }),
    );
  });

  it("exposes canonical AST surveillance scope and transfers no operational state to WHONET", async () => {
    const service = {
      getWorklistRows: vi.fn().mockResolvedValue({
        rows: [],
        total: 0,
        page: 1,
        pageSize: 20,
        filterOptions: {
          specimenTypes: [{ id: "blood", label: "Blood" }],
          organisms: [{ id: "organism-1", label: "E. coli" }],
          patientOrigins: [{ id: "INPATIENT", label: "Inpatient" }],
          significance: [
            { id: "CLINICALLY_SIGNIFICANT", label: "Clinically significant" },
          ],
        },
      }),
    };

    renderWorklist(
      service,
      "/Microbiology/worklist?grain=ast&status=reviewed&from=2026-08-01&to=2026-08-31&specimen=blood&organism=organism-1&origin=INPATIENT&significance=CLINICALLY_SIGNIFICANT&urgency=HIGH&q=LAB-001&sort=newest&page=3&pageSize=50",
    );

    expect(
      await screen.findByRole("heading", { name: "Surveillance scope" }),
    ).toBeVisible();
    expect(screen.getByLabelText("Reporting period")).toHaveValue("THIS_MONTH");
    expect(screen.getByLabelText("From")).toHaveValue("2026-08-01");
    expect(screen.getByLabelText("To")).toHaveValue("2026-08-31");
    expect(service.getWorklistRows).toHaveBeenCalledWith(
      expect.objectContaining({
        grain: "ast",
        from: "2026-08-01",
        to: "2026-08-31",
        specimen: ["blood"],
        organism: ["organism-1"],
        origin: ["INPATIENT"],
        significance: ["CLINICALLY_SIGNIFICANT"],
        status: "reviewed",
        q: "LAB-001",
        page: 3,
      }),
    );
    expect(
      screen.getByRole("link", { name: "Export to WHONET" }),
    ).toHaveAttribute(
      "href",
      "/Microbiology/whonet?from=2026-08-01&to=2026-08-31&specimen=blood&organism=organism-1&origin=INPATIENT&significance=CLINICALLY_SIGNIFICANT&includeScreening=false&includeUnspecified=false&includeEnvironmentalIsolates=false&dedup=FIRST_ISOLATE_7_DAY&dedupBasis=COLLECTION_DATE&dedupScope=ANY_SOURCE&excludeContaminants=true&profileSensitivity=INSENSITIVE&source=ast-worklist&step=configure&page=1&pageSize=20",
    );
  });

  it("shows the AST period only for reviewed and all runs and keeps it meanwhile", async () => {
    const user = userEvent.setup();
    const service = {
      getWorklistRows: vi
        .fn()
        .mockResolvedValue({ rows: [], total: 0, page: 1, pageSize: 20 }),
    };

    renderWorklist(
      service,
      "/Microbiology/worklist?grain=ast&from=2026-07-01&to=2026-07-31",
    );

    expect(
      await screen.findByText("Active work shows every unfinished run."),
    ).toBeInTheDocument();
    expect(screen.queryByLabelText("Reporting period")).not.toBeInTheDocument();
    expect(screen.queryByLabelText("From")).not.toBeInTheDocument();

    await user.selectOptions(screen.getByLabelText("AST status"), "reviewed");
    expect(await screen.findByLabelText("From")).toHaveValue("2026-07-01");
    expect(screen.getByLabelText("To")).toHaveValue("2026-07-31");
    expect(
      screen.queryByText("Active work shows every unfinished run."),
    ).not.toBeInTheDocument();
  });

  it("does not advertise WHONET export to validation-only users", async () => {
    const service = {
      getWorklistRows: vi.fn().mockResolvedValue({
        rows: [],
        total: 0,
        page: 1,
        pageSize: 20,
      }),
    };

    renderWorklist(service, "/Microbiology/worklist?grain=ast", {
      roles: ["Validation"],
    });

    expect(
      await screen.findByRole("heading", { name: "Microbiology worklist" }),
    ).toBeVisible();
    expect(
      screen.queryByRole("link", { name: "Export to WHONET" }),
    ).not.toBeInTheDocument();
  });

  it("keeps the search control mounted while filtered rows revalidate", async () => {
    const user = userEvent.setup();
    const pendingResponse = new Promise(() => {});
    const service = {
      getWorklistRows: vi
        .fn()
        .mockResolvedValueOnce({ rows: [], total: 0, page: 1, pageSize: 20 })
        .mockReturnValue(pendingResponse),
    };

    renderWorklist(service);

    const search = await screen.findByPlaceholderText(
      "Search lab number, patient, or specimen",
    );
    await user.type(search, "1");
    await waitFor(() =>
      expect(screen.getByTestId("microbiology-current-url")).toHaveTextContent(
        "/Microbiology/worklist?grain=cultures&q=1",
      ),
    );
    expect(
      screen.getByPlaceholderText("Search lab number, patient, or specimen"),
    ).toBe(search);

    await user.type(search, "2");
    await waitFor(() =>
      expect(screen.getByTestId("microbiology-current-url")).toHaveTextContent(
        "/Microbiology/worklist?grain=cultures&q=12",
      ),
    );
    expect(
      screen.getByPlaceholderText("Search lab number, patient, or specimen"),
    ).toBe(search);
  });

  it("refreshes at 30 seconds without losing URL, focus, or table scroll", async () => {
    vi.useFakeTimers();
    const worklistRow = (caseId, stage = "INCUBATING") => ({
      caseId,
      sampleItemId: caseId,
      accessionNumber: `LAB-${caseId}`,
      stage,
      dueAction: stage === "POSITIVE_SIGNAL" ? "CONFIRM_GROWTH" : "SETUP",
      urgency: "ROUTINE",
    });
    const service = {
      getWorklistRows: vi
        .fn()
        .mockResolvedValueOnce({
          rows: [worklistRow("1001")],
          total: 1,
          page: 1,
          pageSize: 20,
        })
        .mockResolvedValueOnce({
          rows: [worklistRow("1001"), worklistRow("1002", "POSITIVE_SIGNAL")],
          total: 2,
          page: 1,
          pageSize: 20,
        }),
    };

    renderWorklist(
      service,
      "/Microbiology/worklist?grain=cultures&sort=newest",
    );
    await act(async () => {
      await Promise.resolve();
      await Promise.resolve();
    });

    const search = screen.getByPlaceholderText(
      "Search lab number, patient, or specimen",
    );
    const tableScroll = screen.getByTestId(
      "microbiology-worklist-table-scroll",
    );
    search.focus();
    tableScroll.scrollLeft = 144;
    const canonicalUrl = screen.getByTestId(
      "microbiology-current-url",
    ).textContent;

    await act(async () => {
      await vi.advanceTimersByTimeAsync(29_999);
    });
    expect(service.getWorklistRows).toHaveBeenCalledTimes(1);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(1);
    });

    expect(service.getWorklistRows).toHaveBeenCalledTimes(2);
    expect(
      screen.getByTestId("microbiology-worklist-row-1002"),
    ).toBeInTheDocument();
    expect(screen.getByTestId("microbiology-worklist-row-1002")).toHaveClass(
      "microbiology-worklist__row--new-positive",
    );
    expect(screen.getByText("New positive")).toBeVisible();
    expect(screen.getByTestId("microbiology-current-url")).toHaveTextContent(
      canonicalUrl,
    );
    expect(document.activeElement).toBe(search);
    expect(tableScroll.scrollLeft).toBe(144);
    expect(screen.getByText(/Updated 0s ago/)).toBeVisible();

    await act(async () => {
      await vi.advanceTimersByTimeAsync(5_000);
    });
    expect(screen.queryByText("New positive")).not.toBeInTheDocument();
    expect(
      screen.getByTestId("microbiology-worklist-row-1002"),
    ).not.toHaveClass("microbiology-worklist__row--new-positive");
  });

  it("labels the last loaded rows when a filter fails and reloads when the network returns", async () => {
    const user = userEvent.setup();
    const worklistRow = (caseId) => ({
      caseId,
      sampleItemId: caseId,
      accessionNumber: `LAB-${caseId}`,
      stage: "INCUBATING",
      dueAction: "SETUP",
      urgency: "ROUTINE",
    });
    const page = (caseId) => ({
      rows: [worklistRow(caseId)],
      total: 1,
      page: 1,
      pageSize: 20,
    });
    const service = {
      getWorklistRows: vi
        .fn()
        .mockResolvedValueOnce(page("1001"))
        .mockRejectedValueOnce(new Error("Worklist could not be loaded"))
        .mockResolvedValueOnce(page("1002")),
    };
    const lastLoaded =
      "These rows are from the last list that loaded, not this filter.";

    renderWorklist(service);
    await screen.findByTestId("microbiology-worklist-row-1001");
    await user.click(
      screen.getByTestId("microbiology-worklist-summary-growth"),
    );

    expect(await screen.findByText(lastLoaded)).toBeVisible();
    expect(
      screen.getByTestId("microbiology-worklist-row-1001"),
    ).toBeInTheDocument();

    act(() => {
      window.dispatchEvent(new Event("online"));
    });

    expect(
      await screen.findByTestId("microbiology-worklist-row-1002"),
    ).toBeInTheDocument();
    expect(service.getWorklistRows).toHaveBeenCalledTimes(3);
    expect(service.getWorklistRows).toHaveBeenLastCalledWith(
      expect.objectContaining({ status: "growth" }),
    );
    expect(screen.queryByText(lastLoaded)).not.toBeInTheDocument();
    expect(
      screen.queryByText("Unable to load microbiology worklist"),
    ).not.toBeInTheDocument();
  });

  it("opens a culture case when a non-interactive row cell is clicked", async () => {
    const user = userEvent.setup();
    const service = {
      getWorklistRows: vi.fn().mockResolvedValue({
        rows: [
          {
            caseId: "case-1",
            sampleItemId: "1001",
            accessionNumber: "LAB-1001",
            patientDisplay: "Mendez, Olivia",
            stage: "INCUBATING",
            dueAction: "SETUP",
            urgency: "ROUTINE",
          },
        ],
        total: 1,
        page: 1,
        pageSize: 20,
      }),
    };

    renderWorklist(
      service,
      "/Microbiology/worklist?grain=cultures&status=incubating",
    );

    const row = await screen.findByTestId("microbiology-worklist-row-case-1");
    await user.click(within(row).getByText("Mendez, Olivia"));

    expect(screen.getByTestId("microbiology-current-url")).toHaveTextContent(
      "/Microbiology/cases/case-1?grain=cultures&status=incubating",
    );
  });

  it("opens the exact AST context when its row is keyboard-activated", async () => {
    const user = userEvent.setup();
    const service = {
      getWorklistRows: vi.fn().mockResolvedValue({
        rows: [
          {
            rowId: "run-1",
            grain: "ast",
            caseId: "case-1",
            sampleItemId: "1001",
            isolateId: "isolate-1",
            isolateLabel: "Isolate 1",
            astRunId: "run-1",
            astStatus: "RESULTS_IN",
            urgency: "HIGH",
          },
        ],
        total: 1,
        page: 1,
        pageSize: 20,
      }),
    };

    renderWorklist(
      service,
      "/Microbiology/worklist?grain=ast&status=results-in",
    );

    const row = await screen.findByTestId("microbiology-worklist-row-run-1");
    row.focus();
    expect(row).toHaveFocus();
    await user.keyboard("{Enter}");

    expect(screen.getByTestId("microbiology-current-url")).toHaveTextContent(
      "/Microbiology/cases/case-1?grain=ast&status=results-in&from=2026-08-01&to=2026-08-31&section=ast&astIsolateId=isolate-1&astRunId=run-1",
    );
  });

  it("reconciles Carbon rows when a filtered response replaces row IDs", async () => {
    const user = userEvent.setup();
    const worklistRow = (caseId, sampleItemId) => ({
      caseId,
      sampleItemId,
      stage: "RECEIVED",
      dueAction: "SETUP",
      urgency: "ROUTINE",
      needsAstReview: false,
      hasOpenCriticalCommunication: false,
    });
    const service = {
      getWorklistRows: vi.fn().mockImplementation((filters) =>
        Promise.resolve(
          filters.q === "2002"
            ? {
                rows: [worklistRow("case-2", "2002")],
                total: 1,
                page: 1,
                pageSize: 20,
              }
            : {
                rows: [worklistRow("case-1", "1001")],
                total: 1,
                page: 1,
                pageSize: 20,
              },
        ),
      ),
    };

    renderWorklist(service);

    expect(
      await screen.findByTestId("microbiology-worklist-row-case-1"),
    ).toBeInTheDocument();
    await user.type(
      screen.getByPlaceholderText("Search lab number, patient, or specimen"),
      "2002",
    );

    expect(
      await screen.findByTestId("microbiology-worklist-row-case-2"),
    ).toBeInTheDocument();
  });

  it("uses action summary tiles to set canonical worklist state", async () => {
    const user = userEvent.setup();
    const service = {
      getWorklistRows: vi.fn().mockResolvedValue({
        rows: [],
        total: 0,
        page: 1,
        pageSize: 20,
        summary: {
          totalPending: 3,
          incubating: 1,
          growthDetected: 0,
          identification: 0,
          needsAstReview: 1,
          readyForCaseReview: 1,
          openCriticalFollowUps: 0,
        },
      }),
    };

    renderWorklist(service, "/Microbiology/worklist?grain=cultures&q=blood");

    await screen.findByRole("heading", { name: "Microbiology worklist" });
    await user.click(
      screen.getByTestId("microbiology-worklist-summary-growth"),
    );

    await waitFor(() =>
      expect(screen.getByTestId("microbiology-current-url")).toHaveTextContent(
        "/Microbiology/worklist?grain=cultures&status=growth&q=blood",
      ),
    );
  });

  it("switches to the AST grain and opens the exact run with queue state", async () => {
    const user = userEvent.setup();
    const service = {
      getWorklistRows: vi.fn().mockImplementation(({ grain }) =>
        Promise.resolve(
          grain === "ast"
            ? {
                rows: [
                  {
                    rowId: "run-1",
                    grain: "ast",
                    caseId: "case-1",
                    sampleItemId: "1001",
                    accessionNumber: "LAB-1001",
                    patientDisplay: "Mendez, Olivia",
                    priority: "STAT",
                    urgency: "HIGH",
                    isolateId: "isolate-1",
                    isolateLabel: "Isolate 1",
                    organismDisplay: "E. coli",
                    astRunId: "run-1",
                    panelId: "GN-STD",
                    panelName: "Gram-negative standard panel",
                    astStatus: "RESULTS_IN",
                    astStartedAt: "2026-08-06T09:30:00Z",
                    analyzerResultsAvailable: true,
                    analyzerExpertFlags: "ESBL|MDR",
                  },
                ],
                total: 1,
                page: 1,
                pageSize: 20,
                summary: {
                  astInQueue: 1,
                  astPendingSetup: 0,
                  astInProgress: 0,
                  astAwaitingResults: 0,
                  astResultsIn: 1,
                },
              }
            : { rows: [], total: 0, page: 1, pageSize: 20 },
        ),
      ),
    };

    renderWorklist(service);

    await screen.findByRole("heading", { name: "Microbiology worklist" });
    await user.click(screen.getByRole("tab", { name: "AST runs" }));

    await waitFor(() =>
      expect(screen.getByTestId("microbiology-current-url")).toHaveTextContent(
        "/Microbiology/worklist?grain=ast&from=2026-08-01&to=2026-08-31",
      ),
    );
    const row = await screen.findByTestId("microbiology-worklist-row-run-1");
    expect(row).toHaveTextContent("Isolate 1");
    expect(row).toHaveTextContent("E. coli");
    expect(row).toHaveTextContent("LAB-1001");
    expect(row).toHaveTextContent("Mendez, Olivia");
    expect(row).toHaveTextContent("Gram-negative standard panel");
    expect(row).toHaveTextContent("06/08/2026 18:30 GMT+9");
    expect(row).toHaveTextContent("Results In");
    expect(row).toHaveTextContent("ESBL");
    expect(row).toHaveTextContent("MDR");
    expect(screen.getByRole("columnheader", { name: "Flags" })).toBeVisible();
    expect(
      screen.getByRole("columnheader", { name: "Patient or site" }),
    ).toBeVisible();
    expect(
      screen.getByRole("link", { name: "Export to WHONET" }),
    ).toHaveAttribute("href", expect.stringContaining("source=ast-worklist"));

    await user.click(screen.getByRole("button", { name: "Row actions" }));
    await user.click(await screen.findByText("Open case"));
    await waitFor(() =>
      expect(screen.getByTestId("microbiology-current-url")).toHaveTextContent(
        "/Microbiology/cases/case-1?grain=ast&from=2026-08-01&to=2026-08-31&section=ast&astIsolateId=isolate-1&astRunId=run-1",
      ),
    );
  });

  it.each([
    ["Mark positive", "mark-positive"],
    ["Mark no growth", "mark-no-growth"],
  ])(
    "navigates the %s culture row action with the keyboard without mutating the queue",
    async (actionLabel, action) => {
      const user = userEvent.setup();
      const service = {
        recordCaseActivity: vi.fn(),
        getWorklistRows: vi.fn().mockResolvedValue({
          rows: [
            {
              rowId: "case-1",
              caseId: "case-1",
              sampleItemId: "1001",
              stage: "INCUBATING",
              dueAction: "INCUBATING",
              urgency: "ROUTINE",
            },
          ],
          total: 1,
          page: 1,
          pageSize: 20,
        }),
      };

      renderWorklist(
        service,
        "/Microbiology/worklist?grain=cultures&status=incubating",
      );

      const rowActions = await screen.findByRole("button", {
        name: "Row actions",
      });
      rowActions.focus();
      await user.keyboard("{Enter}");
      const actionText = await screen.findByText(actionLabel);
      const actionItem = actionText.closest("button");
      expect(actionItem).not.toBeNull();
      actionItem.focus();
      await user.keyboard("{Enter}");

      expect(service.recordCaseActivity).not.toHaveBeenCalled();
      await waitFor(() =>
        expect(
          screen.getByTestId("microbiology-current-url"),
        ).toHaveTextContent(
          `/Microbiology/cases/case-1?grain=cultures&status=incubating&section=setup&action=${action}`,
        ),
      );
    },
  );

  it("opens reviewed AST work as read-only from its canonical filter", async () => {
    const user = userEvent.setup();
    const reviewedRow = {
      rowId: "run-1",
      grain: "ast",
      caseId: "case-1",
      sampleItemId: "1001",
      stage: "REVIEW_READY",
      dueAction: "VIEW",
      urgency: "ROUTINE",
      isolateId: "isolate-1",
      astRunId: "run-1",
      astStatus: "REVIEWED",
    };
    const service = {
      startRepeatAstRun: vi.fn(),
      getWorklistRows: vi.fn().mockImplementation(({ status }) =>
        Promise.resolve({
          rows: status === "reviewed" ? [reviewedRow] : [],
          total: status === "reviewed" ? 1 : 0,
          page: 1,
          pageSize: 20,
        }),
      ),
    };

    renderWorklist(service, "/Microbiology/worklist?grain=ast");

    const statusFilter = await screen.findByLabelText("AST status");
    await user.selectOptions(statusFilter, "reviewed");
    await waitFor(() =>
      expect(screen.getByTestId("microbiology-current-url")).toHaveTextContent(
        "/Microbiology/worklist?grain=ast&status=reviewed&from=2026-08-01&to=2026-08-31",
      ),
    );
    const row = await screen.findByTestId("microbiology-worklist-row-run-1");
    expect(row).toHaveTextContent("Reviewed");
    await user.click(screen.getByRole("button", { name: "Row actions" }));
    const viewReviewedAst = await screen.findByText("View reviewed AST");
    expect(viewReviewedAst).toBeInTheDocument();
    expect(screen.queryByText("Edit AST")).not.toBeInTheDocument();
    expect(screen.queryByText("Set up new AST run")).not.toBeInTheDocument();
    expect(service.startRepeatAstRun).not.toHaveBeenCalled();
    await user.click(viewReviewedAst);
    await waitFor(() =>
      expect(screen.getByTestId("microbiology-current-url")).toHaveTextContent(
        "/Microbiology/cases/case-1?grain=ast&status=reviewed&from=2026-08-01&to=2026-08-31&section=ast&astIsolateId=isolate-1&astRunId=run-1&astView=reviewed",
      ),
    );
  });

  it("lists every AST run under the All status without phase labels", async () => {
    const user = userEvent.setup();
    const service = {
      getWorklistRows: vi.fn().mockResolvedValue({
        rows: [
          {
            rowId: "run-1",
            grain: "ast",
            caseId: "case-1",
            sampleItemId: "1001",
            isolateId: "isolate-1",
            astRunId: "run-1",
            astStatus: "REVIEWED",
          },
        ],
        total: 1,
        page: 1,
        pageSize: 20,
      }),
    };

    renderWorklist(service, "/Microbiology/worklist?grain=ast");

    await screen.findByTestId("microbiology-worklist-row-run-1");
    expect(screen.queryByText(/1B/)).not.toBeInTheDocument();
    expect(screen.getByText("None reported")).toBeInTheDocument();
    await user.selectOptions(screen.getByLabelText("AST status"), "all");
    await waitFor(() =>
      expect(screen.getByTestId("microbiology-current-url")).toHaveTextContent(
        "/Microbiology/worklist?grain=ast&status=all&from=2026-08-01&to=2026-08-31",
      ),
    );
    expect(screen.getByLabelText("AST status")).toHaveValue("all");
    await waitFor(() =>
      expect(service.getWorklistRows).toHaveBeenLastCalledWith(
        expect.objectContaining({ status: "all" }),
      ),
    );
  });

  it("labels an isolate awaiting AST setup instead of showing its code", async () => {
    const service = {
      getWorklistRows: vi.fn().mockResolvedValue({
        rows: [
          {
            rowId: "setup:isolate-1",
            grain: "ast",
            caseId: "case-1",
            sampleItemId: "1001",
            isolateId: "isolate-1",
            astStatus: "PENDING_SETUP",
          },
        ],
        total: 1,
        page: 1,
        pageSize: 20,
      }),
    };

    renderWorklist(service, "/Microbiology/worklist?grain=ast");

    const row = await screen.findByTestId(
      "microbiology-worklist-row-setup:isolate-1",
    );
    expect(within(row).getByText("Pending Setup")).toBeInTheDocument();
    expect(within(row).queryByText("PENDING_SETUP")).not.toBeInTheDocument();
  });

  it("exposes an AST summary card as a keyboard-operable canonical link", async () => {
    const user = userEvent.setup();
    const service = {
      getWorklistRows: vi.fn().mockResolvedValue({
        rows: [],
        total: 0,
        page: 1,
        pageSize: 20,
        summary: {
          astInQueue: 3,
          astPendingSetup: 1,
          astInProgress: 1,
          astResultsIn: 1,
        },
      }),
    };

    renderWorklist(service, "/Microbiology/worklist?grain=ast");

    const resultsIn = await screen.findByRole("link", {
      name: "Results in - review",
    });
    expect(resultsIn).toHaveAttribute(
      "href",
      "/Microbiology/worklist?grain=ast&status=results-in&from=2026-08-01&to=2026-08-31",
    );
    resultsIn.focus();
    expect(resultsIn).toHaveFocus();
    await user.keyboard("{Enter}");
    await waitFor(() =>
      expect(screen.getByTestId("microbiology-current-url")).toHaveTextContent(
        "/Microbiology/worklist?grain=ast&status=results-in&from=2026-08-01&to=2026-08-31",
      ),
    );
  });
});

test("retains the scope notice through canonicalization and clears a lab-unit-only filter", async () => {
  const service = {
    getWorklistRows: vi.fn().mockResolvedValue({ rows: [], total: 0 }),
  };
  renderWorklist(
    service,
    "/Microbiology/worklist?grain=ast&labUnitIds=lab-1&scopeFiltersReset=true",
  );
  await waitFor(() =>
    expect(service.getWorklistRows).toHaveBeenCalledWith(
      expect.objectContaining({ labUnitIds: ["lab-1"] }),
    ),
  );
  await waitFor(() =>
    expect(screen.getByTestId("microbiology-current-url")).toHaveTextContent(
      "from=2026-08-01",
    ),
  );
  expect(screen.getByTestId("microbiology-current-url")).toHaveTextContent(
    "scopeFiltersReset=true",
  );
  expect(
    screen.getByText(messages["microbiology.worklist.scopeFiltersReset"]),
  ).toBeVisible();
  const clear = screen.getByRole("button", {
    name: messages["microbiology.worklist.clearFilters"],
  });
  expect(clear).toBeEnabled();
  await userEvent.click(clear);
  await waitFor(() =>
    expect(service.getWorklistRows).toHaveBeenLastCalledWith(
      expect.objectContaining({ labUnitIds: [] }),
    ),
  );
  expect(clear).toBeDisabled();
  expect(screen.getByTestId("microbiology-current-url")).not.toHaveTextContent(
    "labUnitIds",
  );
});

test.each([
  ["microbiology.worklist.caseSearch", "cases"],
  ["microbiology.worklist.benchActions", "bench"],
])("clears AST dates when opening %s", async (label, grain) => {
  const service = {
    getWorklistRows: vi.fn().mockResolvedValue({ rows: [], total: 0 }),
  };
  const history = createMemoryHistory({
    initialEntries: [
      "/Microbiology/worklist?grain=ast&from=2026-08-01&to=2026-08-31&labUnitIds=lab-1",
    ],
  });
  const destinations = [];
  history.listen((location, action) => {
    if (action === "PUSH")
      destinations.push(location.pathname + location.search);
  });
  render(
    <Router history={history}>
      <IntlProvider locale="en" messages={messages}>
        <UserSessionDetailsContext.Provider
          value={{ userSessionDetails: { roles: ["Global Administrator"] } }}
        >
          <MicrobiologyWorklist service={service} now={now} />
        </UserSessionDetailsContext.Provider>
      </IntlProvider>
    </Router>,
  );
  await waitFor(() => expect(service.getWorklistRows).toHaveBeenCalled());
  await userEvent.click(
    screen.getByRole("button", { name: messages[label], exact: true }),
  );
  expect(destinations).toHaveLength(1);
  const url = new URL(destinations[0], "https://example.test");
  expect(url.searchParams.get("grain")).toBe(grain);
  expect(url.searchParams.has("from")).toBe(false);
  expect(url.searchParams.has("to")).toBe(false);
  expect(url.searchParams.get("scopeFiltersReset")).toBe("true");
  expect(url.searchParams.get("labUnitIds")).toBe("lab-1");
});
