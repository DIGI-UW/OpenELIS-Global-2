import React from "react";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../../languages/en.json";
import { MemoryRouter } from "react-router-dom";
import {
  ConfigurationContext,
  NotificationContext,
} from "../../../layout/Layout";

const { utilsMock } = vi.hoisted(() => ({
  utilsMock: {
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServerJsonResponse: vi.fn(),
    putToOpenElisServerJsonResponse: vi.fn(),
  },
}));

vi.mock("../../../utils/Utils", () => utilsMock);
vi.mock("../../../common/PageBreadCrumb", () => ({ default: () => <div /> }));
vi.mock("../UnifiedResults", () => ({
  default: ({ runEntry, accessionNumber }: any) => (
    <div
      data-testid="embedded-entry"
      data-accession={accessionNumber}
      data-run-row={runEntry.runRowId}
      data-value={runEntry.value}
      data-reported={runEntry.reported}
      data-test={runEntry.testId}
      data-component={runEntry.componentId}
    >
      <button type="button" onClick={runEntry.onAccepted}>
        accept-stub
      </button>
    </div>
  ),
}));

import RunView, { prettyJson } from "./RunView";

const HEADER = {
  id: 7,
  label: "RUN-7",
  source: "ANALYZER",
  state: "OPEN",
  analyzerId: "3",
  analyzerName: "Mindray BS-200",
  method: "mindray-bs200",
  labUnits: ["Biochemistry"],
  operatorName: "op-7",
  openedAt: "2026-11-04T12:00:00Z",
  lastActivityAt: "2026-11-04T13:00:00Z",
  dispositioned: 3,
  total: 12,
  rawAvailable: true,
};

const ROWS = {
  page: 1,
  pageSize: 50,
  totalRows: 2,
  rows: [
    {
      id: "41",
      accessionNumber: "DEV0126000000000400",
      testName: "HIVVL",
      part: "Log viral load",
      value: "5.4",
      units: "mmol/L",
      control: false,
      duplicate: false,
      testId: "61",
      componentId: "8",
    },
    {
      id: "42",
      accessionNumber: "QC-L1",
      testName: "Glucose",
      value: "4.9",
      control: true,
      duplicate: false,
    },
  ],
};

const wire = (header: unknown, rows: unknown = ROWS) =>
  utilsMock.getFromOpenElisServer.mockImplementation(
    (endPoint: string, callback: (response: unknown) => void) => {
      if (endPoint === "/rest/result-runs/7") return callback(header);
      if (endPoint.startsWith("/rest/result-runs/7/rows"))
        return callback(header ? rows : undefined);
      if (endPoint === "/rest/result-runs/7/raw")
        return callback({ resourceType: "Bundle" });
      if (endPoint.startsWith("/rest/result-runs"))
        return callback({ open: 1, held: 0, runs: [] });
      return callback(undefined);
    },
  );

const renderRun = (filtersReplaced = false, dateLocale = "en-US") => {
  const onBack = vi.fn();
  render(
    <ConfigurationContext.Provider
      value={{ configurationProperties: { DEFAULT_DATE_LOCALE: dateLocale } }}
    >
      <NotificationContext.Provider
        value={{
          notifications: [],
          removeNotification: vi.fn(),
          addNotification: vi.fn(),
          setNotificationVisible: vi.fn(),
        }}
      >
        <IntlProvider locale="en" messages={messages}>
          <RunView
            runId={7}
            filtersReplaced={filtersReplaced}
            onBack={onBack}
            onOpenRun={vi.fn()}
          />
        </IntlProvider>
      </NotificationContext.Provider>
    </ConfigurationContext.Provider>,
  );
  return onBack;
};

describe("OGC-1200 run view", () => {
  beforeEach(() => {
    cleanup();
    utilsMock.getFromOpenElisServer.mockReset();
  });

  it("recounts the Runs chip once a held test is decided", () => {
    let held = 1;
    utilsMock.getFromOpenElisServer.mockImplementation(
      (endPoint: string, callback: (response: unknown) => void) => {
        if (endPoint === "/rest/result-runs/7")
          return callback({
            ...HEADER,
            state: held ? "HELD" : "COMPLETE",
            qc: {
              overall: held ? "HELD" : "DECIDED",
              tests: [
                {
                  testId: "11",
                  testName: "Glucose",
                  verdict: "FAIL",
                  controls: [],
                  decision: held ? null : "REJECT",
                  holdCause: held ? "QC_FAILED" : null,
                },
              ],
            },
          });
        if (endPoint.startsWith("/rest/result-runs/7/rows"))
          return callback(ROWS);
        if (endPoint.startsWith("/rest/result-runs"))
          return callback({ open: 2, held, runs: [] });
        return callback(undefined);
      },
    );
    utilsMock.postToOpenElisServerJsonResponse.mockImplementation(
      (url: string, body: string, callback: (response: unknown) => void) => {
        held = 0;
        callback({
          overall: "DECIDED",
          tests: [
            {
              testId: "11",
              testName: "Glucose",
              verdict: "FAIL",
              controls: [],
              decision: "REJECT",
            },
          ],
        });
      },
    );
    renderRun();
    expect(screen.getByTestId("runs-chip")).toHaveTextContent("2 open, 1 held");

    fireEvent.click(screen.getByRole("button", { name: "Reject" }));
    fireEvent.click(screen.getByTestId("run-qc-decide-confirm-11"));

    expect(screen.getByTestId("runs-chip")).toHaveTextContent("2 open, 0 held");
  });

  it("shows the run's settings, progress and values", () => {
    wire(HEADER);
    renderRun();

    expect(screen.getByTestId("run-subtitle")).toHaveTextContent("RUN-7");
    expect(screen.getByTestId("run-settings")).toHaveTextContent(
      "Analyzer message",
    );
    expect(screen.getByTestId("run-settings")).toHaveTextContent(
      "Mindray BS-200",
    );
    expect(screen.getByTestId("run-progress")).toHaveTextContent(
      "3 of 12 rows dispositioned",
    );
    expect(screen.getByTestId("run-row-41")).toHaveTextContent("5.4");
    expect(screen.getByTestId("run-row-41")).toHaveTextContent(
      "HIVVL — Log viral load",
    );
    expect(screen.getByTestId("run-row-42")).toHaveTextContent("Control");
    expect(
      screen.getByRole("link", { name: /analyzer import page/i }),
    ).toHaveAttribute("href", "/AnalyzerResults?id=3");
  });

  const wireStatus = (summary: Record<string, unknown>) => {
    wire(HEADER);
    const inner = utilsMock.getFromOpenElisServer.getMockImplementation()!;
    utilsMock.getFromOpenElisServer.mockImplementation(
      (
        endPoint: string,
        callback: (response: unknown) => void,
        signal?: unknown,
      ) =>
        endPoint === "/rest/analyzer/service-status"
          ? callback([{ analyzerId: "3", ...summary }])
          : inner(endPoint, callback, signal),
    );
  };

  it("names the service status of the run's instrument, and warns with the reason when it is out of service (OGC-1015)", () => {
    wireStatus({
      status: "OUT_OF_SERVICE",
      reasonCount: 1,
      firstReason: {
        code: "checkOverdue",
        eventTypeLabel: "Calibration",
        date: "2027-01-01",
      },
    });
    renderRun();

    expect(screen.getByTestId("run-analyzer-status-tag")).toHaveTextContent(
      "Out of service",
    );
    const warning = screen.getByTestId("run-analyzer-status-warning");
    expect(warning).toHaveTextContent(messages["analyzer.picker.outOfService"]);
    expect(warning).toHaveTextContent("Calibration overdue since 2027-01-01");
  });

  it("shows an instrument in service with its Tag and no warning (OGC-1015)", () => {
    wireStatus({ status: "IN_SERVICE", reasonCount: 0 });
    renderRun();

    expect(screen.getByTestId("run-analyzer-status-tag")).toHaveTextContent(
      "In service",
    );
    expect(
      screen.queryByTestId("run-analyzer-status-warning"),
    ).not.toBeInTheDocument();
  });

  it("shows a superseded run as history, with nothing left to accept on import", () => {
    wire({ ...HEADER, state: "SUPERSEDED" });
    renderRun();

    expect(screen.getByTestId("run-settings")).toHaveTextContent("Superseded");
    expect(
      screen.queryByRole("link", { name: /analyzer import page/i }),
    ).toBeNull();
  });

  it("shows the run's times in the site date format", () => {
    wire(HEADER);
    renderRun(false, "fr-FR");

    expect(screen.getByTestId("run-settings")).toHaveTextContent("04/11/2026");
    expect(screen.getByTestId("run-settings")).not.toHaveTextContent(
      "11/4/2026",
    );
  });

  it("shows the raw message inline, not in a dialog", () => {
    wire(HEADER);
    renderRun();

    fireEvent.click(screen.getByRole("button", { name: "View raw" }));

    expect(screen.getByTestId("run-raw")).toHaveTextContent("Bundle");
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("says when the run cannot be seen", () => {
    wire(undefined);
    renderRun();

    expect(
      screen.getByText(/does not exist, or it holds no results you can see/),
    ).toBeInTheDocument();
    expect(screen.queryByTestId("run-settings")).not.toBeInTheDocument();
  });

  it("tells the user the run replaced their filters, and goes back", () => {
    wire(HEADER);
    const onBack = renderRun(true);

    expect(screen.getByText("The run is the filter")).toBeInTheDocument();
    fireEvent.click(
      screen.getByRole("button", { name: "Back to all results" }),
    );
    expect(onBack).toHaveBeenCalled();
  });

  it("indents a message that arrives as JSON text", () => {
    expect(prettyJson('{"resourceType":"Bundle"}')).toBe(
      '{\n  "resourceType": "Bundle"\n}',
    );
    expect(prettyJson({ resourceType: "Bundle" })).toBe(
      '{\n  "resourceType": "Bundle"\n}',
    );
    expect(prettyJson("not json")).toBe("not json");
  });
});

describe("OGC-1200 slice 2: chips, paging and selection", () => {
  const COUNTED = {
    ...HEADER,
    chipCounts: {
      all: 120,
      needsReview: 9,
      critical: 2,
      abnormal: 4,
      exceptions: 3,
      held: 0,
      normal: 108,
    },
  };
  const pageOf = (ids: string[], category: string, flag?: string) => ({
    page: 1,
    pageSize: 50,
    totalRows: 120,
    rows: ids.map((id) => ({
      id,
      accessionNumber: `LAB-${id}`,
      testName: "Glucose",
      value: "9",
      control: false,
      duplicate: false,
      flag,
      category,
    })),
  });
  const rowRequests: string[] = [];
  const summaries: unknown[] = [];

  beforeEach(() => {
    cleanup();
    rowRequests.length = 0;
    summaries.length = 0;
    utilsMock.getFromOpenElisServer.mockReset();
    utilsMock.postToOpenElisServerJsonResponse.mockReset();
    utilsMock.getFromOpenElisServer.mockImplementation(
      (endPoint: string, callback: (response: unknown) => void) => {
        if (endPoint === "/rest/result-runs/7") return callback(COUNTED);
        if (endPoint.startsWith("/rest/result-runs/7/rows")) {
          rowRequests.push(endPoint);
          if (endPoint.includes("chip=CRITICAL")) {
            return callback(pageOf(["90", "91"], "CRITICAL", "CRITICAL"));
          }
          return callback(
            endPoint.includes("page=2")
              ? pageOf(["60"], "NORMAL")
              : pageOf(["10", "11"], "NORMAL"),
          );
        }
        if (endPoint.startsWith("/rest/result-runs"))
          return callback({ open: 1, held: 0, runs: [] });
        return callback(undefined);
      },
    );
    utilsMock.postToOpenElisServerJsonResponse.mockImplementation(
      (endPoint: string, body: string, callback: (r: unknown) => void) => {
        summaries.push(JSON.parse(body));
        callback({
          selected: 2,
          critical: 0,
          abnormal: 0,
          normal: 1,
          skipped: [
            {
              id: "11",
              accessionNumber: "LAB-11",
              testName: "Glucose",
              reason: "EXCEPTION",
            },
          ],
        });
      },
    );
  });

  it("shows each chip with its count over the whole run and asks the server for the chip's rows", () => {
    renderRun();

    expect(screen.getByTestId("run-chip-ALL")).toHaveTextContent("All (120)");
    expect(screen.getByTestId("run-chip-NEEDS_REVIEW")).toHaveTextContent(
      "Needs review (9)",
    );
    expect(rowRequests.at(-1)).toContain("chip=ALL&page=1&pageSize=50");

    fireEvent.click(screen.getByTestId("run-chip-CRITICAL"));

    expect(rowRequests.at(-1)).toContain("chip=CRITICAL&page=1");
    expect(screen.getByTestId("run-row-90")).toBeInTheDocument();
    expect(screen.getByTestId("run-chip-CRITICAL")).toHaveAttribute(
      "aria-pressed",
      "true",
    );
  });

  it("keeps a selection across pages and summarises it from the server, naming skipped rows", () => {
    renderRun();

    fireEvent.click(screen.getByLabelText("Select the value of LAB-10"));
    fireEvent.click(screen.getByLabelText("Select the value of LAB-11"));
    fireEvent.click(screen.getByRole("button", { name: /next page/i }));
    expect(rowRequests.at(-1)).toContain("page=2");
    fireEvent.click(screen.getByRole("button", { name: /previous page/i }));

    expect(screen.getByLabelText("Select the value of LAB-10")).toBeChecked();
    expect(summaries.at(-1)).toEqual({
      all: false,
      chip: "ALL",
      ids: ["10", "11"],
      excluded: [],
    });
    expect(screen.getByTestId("run-selection")).toHaveTextContent(
      "Selected values: 2 (0 critical, 0 abnormal, 1 normal).",
    );
    expect(screen.getByTestId("run-selection-skipped")).toHaveTextContent(
      "LAB-11, Glucose: exception to resolve first",
    );
  });

  it("selects all in the filter as the chip less exclusions, never as a list of rows", () => {
    renderRun();
    fireEvent.click(screen.getByTestId("run-chip-CRITICAL"));
    fireEvent.click(screen.getByLabelText("Select the value of LAB-90"));

    fireEvent.click(screen.getByTestId("run-select-all"));
    fireEvent.click(screen.getByLabelText("Select the value of LAB-91"));

    expect(summaries.at(-1)).toEqual({
      all: true,
      chip: "CRITICAL",
      ids: [],
      excluded: ["91"],
    });
    expect(screen.getByLabelText("Select the value of LAB-90")).toBeChecked();

    fireEvent.click(screen.getByTestId("run-clear-selection"));
    expect(screen.queryByTestId("run-selection")).not.toBeInTheDocument();
  });

  it("adds a row outside the filter chip to a select-all-in-filter selection", () => {
    renderRun();
    fireEvent.click(screen.getByTestId("run-chip-CRITICAL"));
    fireEvent.click(screen.getByLabelText("Select the value of LAB-90"));
    fireEvent.click(screen.getByTestId("run-select-all"));
    fireEvent.click(screen.getByTestId("run-chip-ALL"));

    const outside = screen.getByLabelText("Select the value of LAB-10");
    expect(outside).not.toBeChecked();
    fireEvent.click(outside);

    expect(screen.getByLabelText("Select the value of LAB-10")).toBeChecked();
    expect(summaries.at(-1)).toEqual({
      all: true,
      chip: "CRITICAL",
      ids: ["10"],
      excluded: [],
    });

    fireEvent.click(screen.getByLabelText("Select the value of LAB-10"));
    expect(
      screen.getByLabelText("Select the value of LAB-10"),
    ).not.toBeChecked();
    expect(summaries.at(-1)).toEqual({
      all: true,
      chip: "CRITICAL",
      ids: [],
      excluded: [],
    });
  });

  it("says when the selection cannot be counted and keeps the run on screen", () => {
    let fail = true;
    utilsMock.postToOpenElisServerJsonResponse.mockImplementation(
      (endPoint: string, body: string, callback: (r: unknown) => void) =>
        callback(
          fail
            ? { error: "Service Unavailable", status: 503 }
            : {
                selected: 1,
                critical: 0,
                abnormal: 0,
                normal: 1,
                skipped: [],
              },
        ),
    );
    renderRun();

    fireEvent.click(screen.getByLabelText("Select the value of LAB-10"));

    expect(screen.getByTestId("run-selection-failed")).toHaveTextContent(
      "The selection could not be counted.",
    );
    expect(screen.getByTestId("run-row-10")).toBeInTheDocument();

    fail = false;
    fireEvent.click(screen.getByRole("button", { name: "Try again" }));
    expect(
      screen.queryByTestId("run-selection-failed"),
    ).not.toBeInTheDocument();
    expect(screen.getByTestId("run-selection")).toHaveTextContent(
      "Selected values: 1 (0 critical, 0 abnormal, 1 normal).",
    );
  });

  it("OGC-1200 FR-I4: a moved place reorders the run's rows at once", () => {
    let moved = false;
    const sample = (position: number, id: string, accession: string) => ({
      id: 200 + position,
      position,
      kind: "SAMPLE",
      testId: "61",
      testName: "HIVVL",
      analysisId: id,
      accession,
      filled: false,
      required: false,
    });
    utilsMock.getFromOpenElisServer.mockImplementation(
      (endPoint: string, callback: (response: unknown) => void) => {
        if (endPoint === "/rest/result-runs/7")
          return callback({ ...HEADER, source: "WORKPLAN" });
        if (endPoint === "/rest/result-runs/7/positions")
          return callback(
            moved
              ? [
                  sample(1, "42", "QC-L1"),
                  sample(2, "41", "DEV0126000000000400"),
                ]
              : [
                  sample(1, "41", "DEV0126000000000400"),
                  sample(2, "42", "QC-L1"),
                ],
          );
        if (endPoint.startsWith("/rest/result-runs/7/rows"))
          return callback(
            moved ? { ...ROWS, rows: [ROWS.rows[1], ROWS.rows[0]] } : ROWS,
          );
        if (endPoint.startsWith("/rest/result-runs"))
          return callback({ open: 1, held: 0, runs: [] });
        return callback(undefined);
      },
    );
    utilsMock.putToOpenElisServerJsonResponse.mockImplementation(
      (_url: string, _body: string, callback: (r: unknown) => void) => {
        moved = true;
        callback([
          sample(1, "42", "QC-L1"),
          sample(2, "41", "DEV0126000000000400"),
        ]);
      },
    );
    const rowOrder = () =>
      screen
        .getAllByTestId(/^run-row-\d+$/)
        .map((row) => row.getAttribute("data-testid"));
    renderRun();
    expect(rowOrder()).toEqual(["run-row-41", "run-row-42"]);

    fireEvent.click(screen.getByTestId("run-position-down-1"));

    expect(rowOrder()).toEqual(["run-row-42", "run-row-41"]);
  });

  describe("slice 3: a row expands into its Results Entry row", () => {
    const rowsRequests = () =>
      utilsMock.getFromOpenElisServer.mock.calls.filter(([endPoint]) =>
        String(endPoint).startsWith("/rest/result-runs/7/rows"),
      ).length;

    it("opens the order's pending row with the analyzer value, under the run's provenance", () => {
      wire(HEADER);
      renderRun();

      fireEvent.click(screen.getByTestId("run-row-expand-41"));

      const entry = screen.getByTestId("embedded-entry");
      expect(entry).toHaveAttribute("data-accession", "DEV0126000000000400");
      expect(entry).toHaveAttribute("data-run-row", "41");
      expect(entry).toHaveAttribute("data-value", "5.4");
      expect(entry).toHaveAttribute("data-test", "61");
      expect(entry).toHaveAttribute("data-component", "8");
      expect(screen.getByTestId("run-row-provenance")).toHaveTextContent(
        "From RUN-7, analyzer Mindray BS-200: HIVVL — Log viral load reported 5.4 mmol/L.",
      );
      expect(screen.getByTestId("run-row-provenance")).toHaveTextContent(
        "No reagent lot is recorded on this run.",
      );
    });

    it("prefills a dictionary value with the choice the import resolved, keeping the instrument's text", () => {
      wire(HEADER, {
        ...ROWS,
        rows: [
          {
            ...ROWS.rows[0],
            testName: "SARS-CoV-2",
            part: null,
            value: "POS",
            units: null,
            stagedResult: "1398",
          },
        ],
      });
      renderRun();

      fireEvent.click(screen.getByTestId("run-row-expand-41"));

      const entry = screen.getByTestId("embedded-entry");
      expect(entry).toHaveAttribute("data-value", "1398");
      expect(entry).toHaveAttribute("data-reported", "POS");
      expect(screen.getByTestId("run-row-provenance")).toHaveTextContent(
        "SARS-CoV-2 reported POS.",
      );
    });

    it("explains a control instead of offering to accept it", () => {
      wire(HEADER);
      renderRun();

      fireEvent.click(screen.getByTestId("run-row-expand-42"));

      expect(screen.getByTestId("run-row-entry-42")).toHaveTextContent(
        "A control is recorded with the run's quality control",
      );
      expect(screen.queryByTestId("embedded-entry")).not.toBeInTheDocument();
    });

    it("holds only the rows of the test a failed control covers", () => {
      const held = { ...ROWS.rows[0], id: "43", category: "HELD" };
      const open = { ...ROWS.rows[0], id: "44", category: "NORMAL" };
      wire({ ...HEADER, state: "HELD" }, { ...ROWS, rows: [held, open] });
      renderRun();

      expect(screen.getAllByText("Held: QC failed")).toHaveLength(1);
      fireEvent.click(screen.getByTestId("run-row-expand-43"));
      expect(screen.getByTestId("run-row-entry-43")).toHaveTextContent(
        "QC for this test failed in this run, so this value is held",
      );
      expect(screen.queryByTestId("embedded-entry")).not.toBeInTheDocument();

      fireEvent.click(screen.getByTestId("run-row-expand-44"));
      expect(screen.getByTestId("embedded-entry")).toBeInTheDocument();
    });

    it("says a row is held for a missing control, and warns on a row whose control is only missing (OGC-1200 FR-D4, FR-A4)", () => {
      const missing = {
        ...ROWS.rows[0],
        id: "45",
        category: "HELD",
        holdCause: "QC_MISSING",
      };
      const warned = {
        ...ROWS.rows[0],
        id: "46",
        category: "NORMAL",
        missingQc: ["BLANK"],
      };
      wire({ ...HEADER, state: "HELD" }, { ...ROWS, rows: [missing, warned] });
      renderRun();

      expect(screen.getByText("Held: QC missing")).toBeInTheDocument();
      expect(screen.queryByText("Held: QC failed")).not.toBeInTheDocument();
      expect(screen.getByTestId("run-row-missing-qc-46")).toHaveTextContent(
        "No blank",
      );
      expect(screen.queryByTestId("run-row-missing-qc-45")).toBeNull();
      fireEvent.click(screen.getByTestId("run-row-expand-45"));
      expect(screen.getByTestId("run-row-entry-45")).toHaveTextContent(
        "This run lacks QC this test requires on every run, so this value is held",
      );
      fireEvent.click(screen.getByTestId("run-row-expand-46"));
      expect(screen.getByTestId("embedded-entry")).toBeInTheDocument();
    });

    it("shows the notifications its actions raise, such as a resolved exception's", () => {
      wire(HEADER);
      render(
        <ConfigurationContext.Provider
          value={{ configurationProperties: { DEFAULT_DATE_LOCALE: "en-US" } }}
        >
          <NotificationContext.Provider
            value={{
              notifications: [
                {
                  id: "n1",
                  kind: "success",
                  title: "Exceptions",
                  message: "Ignored with your reason.",
                },
              ],
              removeNotification: vi.fn(),
              addNotification: vi.fn(),
              setNotificationVisible: vi.fn(),
            }}
          >
            <MemoryRouter>
              <IntlProvider locale="en" messages={messages}>
                <RunView runId={7} onBack={vi.fn()} onOpenRun={vi.fn()} />
              </IntlProvider>
            </MemoryRouter>
          </NotificationContext.Provider>
        </ConfigurationContext.Provider>,
      );

      expect(screen.getByText("Ignored with your reason.")).toBeInTheDocument();
    });

    it("names a value by its test and keeps the analyzer's code beside it", () => {
      wire(HEADER, {
        ...ROWS,
        rows: [{ ...ROWS.rows[0], testName: "Glucose", code: "GLU-A" }],
      });
      renderRun();

      expect(screen.getByTestId("run-row-41")).toHaveTextContent("Glucose");
      expect(screen.getByTestId("run-row-code-41")).toHaveTextContent(
        "Analyzer code GLU-A",
      );
    });

    it("lists the run's exceptions in their block and points an exception row to it", () => {
      const unmatched = {
        ...ROWS.rows[0],
        id: "45",
        accessionNumber: "24-01214",
        category: "EXCEPTION",
        exceptionKind: "UNMATCHED",
      };
      wire(
        {
          ...HEADER,
          exceptions: [
            {
              key: "UNMATCHED|24-01214",
              kind: "UNMATCHED",
              accessionNumber: "24-01214",
              testId: "61",
              rowIds: ["45"],
            },
          ],
        },
        { ...ROWS, rows: [unmatched] },
      );
      render(
        <ConfigurationContext.Provider
          value={{ configurationProperties: { DEFAULT_DATE_LOCALE: "en-US" } }}
        >
          <NotificationContext.Provider
            value={{
              notifications: [],
              removeNotification: vi.fn(),
              addNotification: vi.fn(),
              setNotificationVisible: vi.fn(),
            }}
          >
            <MemoryRouter>
              <IntlProvider locale="en" messages={messages}>
                <RunView runId={7} onBack={vi.fn()} onOpenRun={vi.fn()} />
              </IntlProvider>
            </MemoryRouter>
          </NotificationContext.Provider>
        </ConfigurationContext.Provider>,
      );

      expect(screen.getByTestId("run-exceptions")).toHaveTextContent(
        "Lab number 24-01214 names no order (1 value)",
      );
      expect(
        screen
          .getByTestId("run-rows")
          .querySelector('[data-testid="run-row-45"]'),
      ).toHaveTextContent("Unmatched sample");
      fireEvent.click(screen.getByTestId("run-row-expand-45"));
      expect(screen.getByTestId("run-row-entry-45")).toHaveTextContent(
        "This value is listed under Exceptions above.",
      );
      expect(screen.queryByTestId("embedded-entry")).not.toBeInTheDocument();
    });

    it("reloads the run and closes the row once the value is accepted", () => {
      wire(HEADER);
      renderRun();
      fireEvent.click(screen.getByTestId("run-row-expand-41"));
      const before = rowsRequests();

      fireEvent.click(screen.getByRole("button", { name: "accept-stub" }));

      expect(rowsRequests()).toBe(before + 1);
      expect(screen.queryByTestId("embedded-entry")).not.toBeInTheDocument();
    });
  });

  describe("slice 9a: a workplan batch's run", () => {
    const BATCH = {
      ...HEADER,
      source: "WORKPLAN",
      analyzerId: null,
      analyzerName: null,
      method: null,
      rawAvailable: false,
      reagentLot: "LOT-A1",
      batchWorkplanId: 12,
    };
    const BATCH_ROWS = {
      ...ROWS,
      totalRows: 1,
      rows: [
        {
          id: "A900",
          accessionNumber: "DEV0126000000000900",
          testName: "Amylase",
          value: null,
          control: false,
          duplicate: false,
          testId: "516",
          componentId: null,
        },
      ],
    };

    it("shows the batch's lot and a way back to the batch, and no analyzer import link or bulk selection", () => {
      wire(BATCH, BATCH_ROWS);
      renderRun();

      const settings = screen.getByTestId("run-settings");
      expect(settings).toHaveTextContent("Workplan batch");
      expect(settings).toHaveTextContent("LOT-A1");
      expect(screen.getByTestId("run-batch-link")).toHaveAttribute(
        "href",
        "/Workplan",
      );
      expect(
        screen.queryByText("Accept these results on the analyzer import page"),
      ).not.toBeInTheDocument();
      expect(
        screen.queryByLabelText(/Select the value of/),
      ).not.toBeInTheDocument();
    });

    it("marks an open batch run complete from its header", () => {
      let state = "OPEN";
      utilsMock.getFromOpenElisServer.mockImplementation(
        (endPoint: string, callback: (response: unknown) => void) => {
          if (endPoint === "/rest/result-runs/7")
            return callback({ ...BATCH, state });
          if (endPoint.startsWith("/rest/result-runs/7/rows"))
            return callback(BATCH_ROWS);
          if (endPoint.startsWith("/rest/result-runs"))
            return callback({ open: 1, held: 0, runs: [] });
          return callback(undefined);
        },
      );
      utilsMock.postToOpenElisServerJsonResponse.mockImplementation(
        (_url: string, _body: string, callback: (r: unknown) => void) => {
          state = "COMPLETE";
          callback({ ...BATCH, state });
        },
      );
      renderRun();

      expect(screen.getByTestId("run-lot-none")).toBeInTheDocument();
      fireEvent.click(screen.getByTestId("run-mark-complete"));

      expect(utilsMock.postToOpenElisServerJsonResponse.mock.calls[0][0]).toBe(
        "/rest/result-runs/7/complete",
      );
      expect(screen.getByTestId("run-settings")).toHaveTextContent("Complete");
      expect(screen.queryByTestId("run-mark-complete")).not.toBeInTheDocument();
      expect(screen.queryByTestId("run-lot-none")).not.toBeInTheDocument();
    });

    it("offers no Mark complete on a batch run that holds a test", () => {
      wire({ ...BATCH, state: "HELD" }, BATCH_ROWS);
      renderRun();

      expect(screen.queryByTestId("run-mark-complete")).not.toBeInTheDocument();
      expect(screen.getByTestId("run-lot-none")).toBeInTheDocument();
    });

    it("shows a run of one with its lot and its one row, opened for entry with no staged value", () => {
      wire(
        { ...BATCH, source: "RESULT_ENTRY", batchWorkplanId: null },
        BATCH_ROWS,
      );
      renderRun();

      const settings = screen.getByTestId("run-settings");
      expect(settings).toHaveTextContent("Manual entry");
      expect(settings).toHaveTextContent("LOT-A1");
      expect(settings).not.toHaveTextContent("Method");
      expect(screen.queryByTestId("run-batch-link")).not.toBeInTheDocument();
      expect(screen.queryByTestId("run-mark-complete")).not.toBeInTheDocument();
      expect(
        screen.queryByLabelText(/Select the value of/),
      ).not.toBeInTheDocument();

      fireEvent.click(screen.getByTestId("run-row-expand-A900"));
      expect(screen.getByTestId("embedded-entry")).not.toHaveAttribute(
        "data-run-row",
      );
      expect(screen.getByTestId("run-row-provenance")).toHaveTextContent(
        "From RUN-7, a manual entry: Amylase. Reagent lot LOT-A1.",
      );
    });

    it("offers no lot choice or Mark complete on an analyzer run", () => {
      wire(HEADER);
      renderRun();

      expect(screen.queryByTestId("run-mark-complete")).not.toBeInTheDocument();
      expect(screen.queryByTestId("run-lot-none")).not.toBeInTheDocument();
      expect(screen.queryByTestId("run-lot-picker")).not.toBeInTheDocument();
    });

    it("opens a waiting analysis for entry with no staged value, under the batch and its lot", () => {
      wire(BATCH, BATCH_ROWS);
      renderRun();

      fireEvent.click(screen.getByTestId("run-row-expand-A900"));

      const entry = screen.getByTestId("embedded-entry");
      expect(entry).toHaveAttribute("data-accession", "DEV0126000000000900");
      expect(entry).not.toHaveAttribute("data-run-row");
      expect(entry).toHaveAttribute("data-test", "516");
      const provenance = screen.getByTestId("run-row-provenance");
      expect(provenance).toHaveTextContent(
        "From RUN-7, a workplan batch: Amylase. Reagent lot LOT-A1.",
      );
      expect(provenance).not.toHaveTextContent("analyzer");
    });
  });
});
