import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import messages from "../../../languages/en.json";
import BatchTile from "./BatchTile";
import {
  getFromOpenElisServer,
  postToOpenElisServerFullResponse,
  postToOpenElisServerJsonResponse,
  putToOpenElisServerFullResponse,
} from "../../utils/Utils";

vi.mock("../../utils/Utils", () => ({
  convertAlphaNumLabNumForDisplay: vi.fn((value) => value),
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerFullResponse: vi.fn(),
  postToOpenElisServerJsonResponse: vi.fn(),
  putToOpenElisServerFullResponse: vi.fn(),
}));

const lot = (overrides = {}) => ({
  controlLotId: "lot-1",
  lotNumber: "L1-2026",
  controlLevel: "NORMAL",
  testId: "1",
  testName: "Hemoglobin",
  testSectionId: "5",
  bench: true,
  status: "NOT_RUN",
  frequencyType: "DAILY",
  canRecordInline: true,
  ruleCodes: [],
  openViolationIds: [],
  recentRuns: [],
  ...overrides,
});

const qc = (status, overrides = {}) => ({
  status,
  blocking: status === "LOT_EXPIRED" || status === "NO_CONTROL_LOT",
  overridable: !["PASS", "LOT_EXPIRED", "NO_CONTROL_LOT"].includes(status),
  evaluationPending: false,
  instrumentName: null,
  testsWithoutControlLot: [],
  lots: [lot({ status })],
  ...overrides,
});

const draftBatch = (qcStatus) => ({
  id: 7,
  name: "Morning chemistry",
  status: "DRAFT",
  itemCount: 1,
  reagentId: 70,
  reagentName: "Hemoglobin reagent",
  reagentLotId: 80,
  reagentLotNumber: "R-80",
  instrumentId: null,
  items: [{ analysisId: "11", accessionNumber: "DEV-001" }],
  qc: qcStatus ? qc(qcStatus) : undefined,
  releases: [],
});

const setupOptions = {
  reagents: [
    {
      id: 70,
      name: "Hemoglobin reagent",
      testNames: ["Hemoglobin"],
      lots: [
        {
          id: 80,
          lotNumber: "R-80",
          expirationDate: "2027-01-01T00:00:00Z",
          currentQuantity: 5,
          units: "mL",
          suggested: true,
        },
        {
          id: 81,
          lotNumber: "R-81",
          expirationDate: "2027-06-01T00:00:00Z",
          currentQuantity: 9,
          units: "mL",
          suggested: false,
        },
      ],
    },
  ],
  instruments: [{ id: "9", name: "Sysmex" }],
};

const renderTile = (batch, props = {}) => {
  const onChanged = vi.fn();
  const notify = vi.fn();
  render(
    <MemoryRouter>
      <IntlProvider locale="en" messages={messages}>
        <BatchTile
          batch={batch}
          expanded
          onToggle={vi.fn()}
          onChanged={onChanged}
          notify={notify}
          canOverride={false}
          {...props}
        />
      </IntlProvider>
    </MemoryRouter>,
  );
  return { onChanged, notify };
};

const refuseWith = (status, body) =>
  postToOpenElisServerFullResponse.mockImplementation((_url, _body, callback) =>
    callback({ ok: false, status, json: async () => body }),
  );

beforeEach(() => {
  getFromOpenElisServer.mockReset();
  postToOpenElisServerFullResponse.mockReset();
  postToOpenElisServerJsonResponse.mockReset();
  putToOpenElisServerFullResponse.mockReset();
  getFromOpenElisServer.mockImplementation((url, callback) => {
    if (url.includes("setup-options")) {
      callback(setupOptions);
      return;
    }
    callback(null);
  });
});

describe("BatchTile rows", () => {
  it("marks a test of an EQA order with the EQA badge", () => {
    renderTile({
      ...draftBatch(),
      itemCount: 2,
      items: [
        {
          analysisId: "11",
          accessionNumber: "DEV-001",
          eqaSample: true,
          eqaPriority: "CRITICAL",
        },
        { analysisId: "12", accessionNumber: "DEV-002" },
      ],
    });

    expect(screen.getByText("DEV-001").closest("tr")).toHaveTextContent("EQA");
    expect(screen.getByText("DEV-002").closest("tr")).not.toHaveTextContent(
      "EQA",
    );
  });
});

describe("BatchTile release", () => {
  it("opens the override dialog with the overdue copy and no proceed without the permission", async () => {
    renderTile(draftBatch("OVERDUE"));

    fireEvent.click(screen.getByRole("button", { name: "Generate workplan" }));

    expect(
      await screen.findByText("QC not current for batch"),
    ).toBeInTheDocument();
    expect(
      screen.getByText(
        "You do not have permission to override QC. Contact your lab manager.",
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: /proceed and create nce/i }),
    ).toBeDisabled();
    expect(postToOpenElisServerFullResponse).not.toHaveBeenCalled();
  });

  it("opens the dialog from the server's answer when QC changed after the tile loaded", async () => {
    refuseWith(409, { reason: "OVERRIDE_REQUIRED", qc: qc("FAILED") });
    renderTile(draftBatch("PASS"));

    fireEvent.click(screen.getByRole("button", { name: "Generate workplan" }));

    expect(
      await screen.findByText("Most recent QC failed"),
    ).toBeInTheDocument();
    expect(postToOpenElisServerFullResponse).toHaveBeenCalledWith(
      "/rest/batch-workplans/batches/7/generate",
      JSON.stringify({ override: false, reason: null }),
      expect.any(Function),
    );
  });

  it("proceeds with the override when the user holds the permission", async () => {
    renderTile(draftBatch("VIOLATION"), { canOverride: true });

    fireEvent.click(screen.getByRole("button", { name: "Generate workplan" }));
    const proceed = await screen.findByRole("button", {
      name: /proceed and create nce/i,
    });
    expect(screen.getByText("Active Westgard violation")).toBeInTheDocument();
    postToOpenElisServerFullResponse.mockImplementation(
      (_url, _body, callback) =>
        callback({
          ok: true,
          json: async () => ({ releases: [{ nceNumber: "NCE-0009" }] }),
        }),
    );
    fireEvent.click(proceed);
    expect(
      screen.getByText("Give the reason before releasing the batch."),
      "OGC-1588: an override is not sent without a reason",
    ).toBeInTheDocument();
    expect(postToOpenElisServerFullResponse).not.toHaveBeenCalled();

    fireEvent.change(
      screen.getByLabelText(/Reason for releasing without passing QC/),
      { target: { value: "  Control rerun booked for 14:00  " } },
    );
    fireEvent.click(proceed);

    expect(postToOpenElisServerFullResponse).toHaveBeenLastCalledWith(
      "/rest/batch-workplans/batches/7/generate",
      JSON.stringify({
        override: true,
        reason: "Control rerun booked for 14:00",
      }),
      expect.any(Function),
    );
  });

  it("marks the override reason as required", async () => {
    renderTile(draftBatch("VIOLATION"), { canOverride: true });

    fireEvent.click(screen.getByRole("button", { name: "Generate workplan" }));
    const reason = await screen.findByLabelText(
      /Reason for releasing without passing QC/,
    );

    expect(reason).toHaveAttribute("aria-required", "true");
    expect(
      document.querySelector(`label[for="${reason.id}"] .requiredlabel`),
    ).toHaveTextContent("*");
  });

  it("shows the reason recorded for the latest override", () => {
    const batch = draftBatch("VIOLATION");
    batch.releases = [
      {
        controlLotId: "lot-1",
        qcStatus: "VIOLATION",
        overridden: true,
        overrideReason: "Control rerun booked for 14:00",
        nceNumber: "NCE-0009",
        releasedAt: "2026-11-02T08:00:00Z",
      },
    ];
    renderTile(batch);

    expect(screen.getByTestId("batch-7-override-reason")).toHaveTextContent(
      "Override reason: Control rerun booked for 14:00",
    );
  });

  it("shows QC as due now while it is failing, not at a later time", () => {
    const batch = draftBatch("FAILED");
    batch.qc.lots = [lot({ status: "FAILED", qcRequired: true })];
    renderTile(batch);

    expect(screen.getAllByText("Due now").length).toBeGreaterThan(0);
  });

  it("disables release when no current control lot covers the batch", () => {
    renderTile(draftBatch("LOT_EXPIRED"));

    expect(
      screen.getByRole("button", { name: "Generate workplan" }),
    ).toBeDisabled();
    expect(
      screen.getByText(/so it cannot be released\. Contact your QC officer\./),
    ).toBeInTheDocument();
  });

  it("disables release until a reagent lot is assigned", () => {
    const batch = draftBatch(undefined);
    batch.reagentLotId = null;
    renderTile(batch);

    expect(
      screen.getByRole("button", { name: "Generate workplan" }),
    ).toBeDisabled();
    expect(
      screen.getByText(
        "Assign a reagent and lot before generating a workplan.",
      ),
    ).toBeInTheDocument();
  });
});

describe("BatchTile NCE tag", () => {
  const released = (releases) => ({
    ...draftBatch(undefined),
    status: "ACTIVE",
    releases,
  });

  it("shows the NCE of the latest release", () => {
    renderTile(
      released([
        { controlLotId: "lot-1", releasedAt: 200, nceNumber: "NCE-0009" },
      ]),
    );
    expect(screen.getByText("NCE: NCE-0009")).toBeInTheDocument();
  });

  it("drops an earlier override's NCE once the batch is released again on Pass", () => {
    renderTile(
      released([
        { controlLotId: "lot-1", releasedAt: 300, qcStatus: "PASS" },
        { controlLotId: "lot-1", releasedAt: 200, nceNumber: "NCE-0009" },
      ]),
    );
    expect(screen.queryByText("NCE: NCE-0009")).not.toBeInTheDocument();
  });
});

describe("BatchTile QC layout", () => {
  it("names the QC layout the batch was created with", () => {
    renderTile({ ...draftBatch("PASS"), qcLayoutName: "Plate 8" });
    expect(screen.getByText("QC layout Plate 8")).toBeInTheDocument();
  });

  it("names no layout for a batch placed by its test's rules", () => {
    renderTile({ ...draftBatch("PASS"), qcLayoutName: null });
    expect(screen.queryByText(/QC layout/)).not.toBeInTheDocument();
  });
});

describe("BatchTile setup", () => {
  it("offers the reagent's usable lots with the first-expiry lot suggested and saves the choice", async () => {
    putToOpenElisServerFullResponse.mockImplementation(
      (_url, _body, callback) => callback({ ok: true }),
    );
    const batch = draftBatch(undefined);
    batch.reagentId = null;
    batch.reagentLotId = null;
    const { onChanged } = renderTile(batch);

    fireEvent.change(screen.getByLabelText("Reagent"), {
      target: { value: "70" },
    });
    expect(screen.getByText("R-80")).toBeInTheDocument();
    expect(screen.getByText("FEFO Suggested")).toBeInTheDocument();
    fireEvent.click(screen.getByText("R-81"));
    fireEvent.change(screen.getByLabelText("Instrument"), {
      target: { value: "9" },
    });
    fireEvent.click(
      screen.getByRole("button", { name: "Save reagent and lot" }),
    );

    expect(putToOpenElisServerFullResponse).toHaveBeenCalledWith(
      "/rest/batch-workplans/batches/7/reagent",
      JSON.stringify({ reagentId: 70, reagentLotId: 81, instrumentId: "9" }),
      expect.any(Function),
    );
    await waitFor(() => expect(onChanged).toHaveBeenCalled());
  });
});

describe("BatchTile setup options", () => {
  it("asks again for the reagents once a test is added to the batch", async () => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url.includes("setup-options")) {
        const calls = getFromOpenElisServer.mock.calls.filter(([called]) =>
          called.includes("setup-options"),
        ).length;
        callback(
          calls === 1 ? { reagents: [], instruments: [] } : setupOptions,
        );
        return;
      }
      callback(null);
    });
    const batch = draftBatch(undefined);
    batch.reagentId = null;
    batch.reagentLotId = null;
    batch.items = [
      { analysisId: "11", accessionNumber: "DEV-001", testId: "5" },
    ];
    const tile = (current) => (
      <MemoryRouter>
        <IntlProvider locale="en" messages={messages}>
          <BatchTile
            batch={current}
            expanded
            onToggle={vi.fn()}
            onChanged={vi.fn()}
            notify={vi.fn()}
            canOverride={false}
          />
        </IntlProvider>
      </MemoryRouter>
    );
    const { rerender } = render(tile(batch));
    expect(await screen.findByText("No reagents")).toBeInTheDocument();

    rerender(
      tile({
        ...batch,
        itemCount: 2,
        items: [
          ...batch.items,
          { analysisId: "12", accessionNumber: "DEV-002", testId: "1" },
        ],
      }),
    );

    await waitFor(() =>
      expect(screen.queryByText("No reagents")).not.toBeInTheDocument(),
    );
    expect(screen.getByLabelText("Reagent")).toBeInTheDocument();
  });
});

describe("BatchTile inline QC", () => {
  it("records a bench control through the bench QC capture and polls the batch's QC", async () => {
    postToOpenElisServerJsonResponse.mockImplementation(
      (_url, _body, callback) => callback({ id: "run-9" }),
    );
    const { onChanged } = renderTile(draftBatch("NOT_RUN"));

    fireEvent.click(screen.getByRole("button", { name: "Run QC" }));
    fireEvent.change(screen.getByLabelText("Value"), {
      target: { value: "101.5" },
    });
    fireEvent.click(screen.getByText("Pass"));
    fireEvent.click(screen.getByRole("button", { name: "Save QC result" }));

    expect(postToOpenElisServerJsonResponse).toHaveBeenCalledTimes(1);
    const [url, body] = postToOpenElisServerJsonResponse.mock.calls[0];
    expect(url).toBe("/rest/qc/results");
    expect(JSON.parse(body)).toMatchObject({
      source: "MANUAL",
      qualitativeOutcome: "PASS",
      resultValue: "101.5",
      controlLotId: "lot-1",
      testId: "1",
      testSectionId: "5",
    });
    expect(JSON.parse(body).runDateTime).toBeNull();
    await waitFor(() =>
      expect(getFromOpenElisServer).toHaveBeenCalledWith(
        "/rest/batch-workplans/batches/7/qc-status",
        expect.any(Function),
      ),
    );
    getFromOpenElisServer.mock.calls
      .filter(([pollUrl]) => pollUrl.endsWith("qc-status"))
      .forEach(([, callback]) => callback({ evaluationPending: false }));
    await waitFor(() => expect(onChanged).toHaveBeenCalled());
  });

  it("records the control on the batch's open run through the run's endpoint", async () => {
    postToOpenElisServerJsonResponse.mockImplementation(
      (_url, _body, callback) => callback({ overall: "PASS", tests: [] }),
    );
    const { onChanged } = renderTile({
      ...draftBatch("NOT_RUN"),
      runId: 41,
      runOpen: true,
    });

    fireEvent.click(screen.getByRole("button", { name: "Run QC" }));
    fireEvent.change(screen.getByLabelText("Value"), {
      target: { value: "101.5" },
    });
    fireEvent.click(screen.getByText("Pass"));
    fireEvent.click(screen.getByRole("button", { name: "Save QC result" }));

    const [url, body] = postToOpenElisServerJsonResponse.mock.calls[0];
    expect(url).toBe("/rest/result-runs/41/controls");
    expect(JSON.parse(body)).toMatchObject({
      testId: "1",
      resultValue: "101.5",
    });
    getFromOpenElisServer.mock.calls
      .filter(([pollUrl]) => pollUrl.endsWith("qc-status"))
      .forEach(([, callback]) => callback({ evaluationPending: false }));
    await waitFor(() => expect(onChanged).toHaveBeenCalled());
  });

  it("records a plain bench control once the batch's run is closed", () => {
    postToOpenElisServerJsonResponse.mockImplementation(
      (_url, _body, callback) => callback({ id: "run-9" }),
    );
    renderTile({ ...draftBatch("NOT_RUN"), runId: 41, runOpen: false });

    fireEvent.click(screen.getByRole("button", { name: "Run QC" }));
    fireEvent.change(screen.getByLabelText("Value"), {
      target: { value: "101.5" },
    });
    fireEvent.click(screen.getByText("Pass"));
    fireEvent.click(screen.getByRole("button", { name: "Save QC result" }));

    expect(postToOpenElisServerJsonResponse.mock.calls[0][0]).toBe(
      "/rest/qc/results",
    );
  });

  it("keeps a QC time the technician typed, at the start of that minute", () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date(2026, 10, 25, 9, 30, 15));
    postToOpenElisServerJsonResponse.mockImplementation(
      (_url, _body, callback) => callback({ id: "run-9" }),
    );
    renderTile(draftBatch("NOT_RUN"));

    fireEvent.click(screen.getByRole("button", { name: "Run QC" }));
    fireEvent.change(screen.getByLabelText("QC time"), {
      target: { value: "00:05" },
    });
    fireEvent.change(screen.getByLabelText("Value"), {
      target: { value: "101.5" },
    });
    fireEvent.click(screen.getByText("Pass"));
    fireEvent.click(screen.getByRole("button", { name: "Save QC result" }));

    expect(
      JSON.parse(postToOpenElisServerJsonResponse.mock.calls[0][1]).runDateTime,
    ).toBe("2026-11-25T00:05:00");
    vi.useRealTimers();
  });

  it("lets the server stamp a QC time left at, or typed as, the current minute", () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date(2026, 10, 25, 7, 28, 59));
    postToOpenElisServerJsonResponse.mockImplementation(
      (_url, _body, callback) => callback({ id: "run-9" }),
    );
    renderTile(draftBatch("NOT_RUN"));

    fireEvent.click(screen.getByRole("button", { name: "Run QC" }));
    vi.setSystemTime(new Date(2026, 10, 25, 7, 29, 1));
    fireEvent.change(screen.getByLabelText("QC time"), {
      target: { value: "07:29" },
    });
    fireEvent.change(screen.getByLabelText("Value"), {
      target: { value: "101.5" },
    });
    fireEvent.click(screen.getByText("Pass"));
    fireEvent.click(screen.getByRole("button", { name: "Save QC result" }));

    expect(
      JSON.parse(postToOpenElisServerJsonResponse.mock.calls[0][1]).runDateTime,
    ).toBeNull();
    vi.useRealTimers();
  });

  it("says what is missing and sends nothing when the value or result is empty", () => {
    renderTile(draftBatch("OVERDUE"));

    fireEvent.click(screen.getByRole("button", { name: "Run QC" }));
    fireEvent.click(screen.getByRole("button", { name: "Save QC result" }));

    expect(
      screen.getByText("A numeric QC value is required."),
    ).toBeInTheDocument();
    expect(screen.getByText("Select Pass or Fail.")).toBeInTheDocument();
    expect(postToOpenElisServerJsonResponse).not.toHaveBeenCalled();
  });

  it("offers no inline entry for an analyzer's control lot", () => {
    const batch = draftBatch("NOT_RUN");
    batch.qc = qc("NOT_RUN", {
      instrumentId: "9",
      instrumentName: "Sysmex",
      lots: [lot({ bench: false, canRecordInline: false, instrumentId: "9" })],
    });
    renderTile(batch);

    expect(
      screen.queryByRole("button", { name: "Run QC" }),
    ).not.toBeInTheDocument();
    expect(
      screen.getByText(/QC for Sysmex is recorded from the analyzer/),
    ).toBeInTheDocument();
  });
});
