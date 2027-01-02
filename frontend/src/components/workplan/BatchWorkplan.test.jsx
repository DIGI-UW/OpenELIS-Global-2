import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter, Route } from "react-router-dom";
import messages from "../../languages/en.json";
import BatchWorkplan from "./BatchWorkplan";
import {
  getFromOpenElisServer,
  postToOpenElisServerFullResponse,
  putToOpenElisServerFullResponse,
} from "../utils/Utils";

vi.mock("../utils/Utils", () => ({
  convertAlphaNumLabNumForDisplay: vi.fn((value) => value),
  getFromOpenElisServer: vi.fn(),
  hasPermissionOrGlobalAdmin: vi.fn(() => false),
  postToOpenElisServerFullResponse: vi.fn(),
  postToOpenElisServerJsonResponse: vi.fn(),
  putToOpenElisServerFullResponse: vi.fn(),
}));

const renderWithIntl = (entry = "/Workplan") =>
  render(
    <MemoryRouter initialEntries={[entry]}>
      <IntlProvider locale="en" messages={messages}>
        <BatchWorkplan />
        <Route
          path="*"
          render={({ location }) => (
            <output data-testid="location">
              {`${location.pathname}${location.search} ${JSON.stringify(
                location.state ?? null,
              )}`}
            </output>
          )}
        />
      </IntlProvider>
    </MemoryRouter>,
  );

const pendingPageCalls = () =>
  getFromOpenElisServer.mock.calls
    .map(([url]) => url)
    .filter((url) => url.includes("pending-tests/page"));

const pending = [
  {
    analysisId: "11",
    accessionNumber: "DEV-001",
    patientName: "Doe, Jane",
    testId: "1",
    testName: "Hemoglobin",
    testSectionId: "5",
    testSectionName: "Hematology",
    panelId: "9",
    panelName: "CBC",
    priority: "STAT",
    orderDate: "2026-10-27",
    orderDateForDisplay: "10/27/2026",
    sampleType: "Whole blood",
    statusName: "Not started",
    nonconforming: false,
    eqaSample: true,
    eqaPriority: "URGENT",
  },
  {
    analysisId: "12",
    accessionNumber: "DEV-002",
    patientName: "Roe, John",
    testId: "2",
    testName: "Glucose",
    testSectionId: "6",
    testSectionName: "Biochemistry",
    priority: "ROUTINE",
    orderDate: "2026-10-20",
    orderDateForDisplay: "10/20/2026",
    sampleType: "Serum",
    statusName: "Not started",
    nonconforming: false,
  },
];

const overdueQc = {
  status: "OVERDUE",
  blocking: false,
  overridable: true,
  evaluationPending: false,
  instrumentName: null,
  testsWithoutControlLot: [],
  lots: [
    {
      controlLotId: "lot-1",
      lotNumber: "L1-2026",
      controlLevel: "NORMAL",
      testId: "1",
      testName: "Hemoglobin",
      testSectionId: "5",
      bench: true,
      status: "OVERDUE",
      frequencyType: "DAILY",
      canRecordInline: true,
      ruleCodes: [],
      openViolationIds: [],
      lastPassingAt: "2026-10-27T08:00:00Z",
      lastRun: {
        id: "run-1",
        runDateTime: "2026-10-27T08:00:00Z",
        performedBy: "Tech One",
        value: 100,
        resultStatus: "ACCEPTED",
        ruleCodes: [],
      },
      recentRuns: [],
    },
  ],
};

const batches = [
  {
    id: 7,
    name: "Morning chemistry",
    status: "DRAFT",
    itemCount: 1,
    createdAt: "2026-10-28T06:00:00Z",
    reagentId: 70,
    reagentName: "Hemoglobin reagent",
    reagentLotId: 80,
    reagentLotNumber: "R-80",
    items: [{ analysisId: "13", accessionNumber: "DEV-003" }],
    qc: overdueQc,
    releases: [],
  },
  {
    id: 8,
    name: "Released yesterday",
    status: "ACTIVE",
    itemCount: 1,
    createdAt: "2026-10-27T06:00:00Z",
    items: [{ analysisId: "14", accessionNumber: "DEV-004" }],
    releases: [
      {
        controlLotId: "lot-1",
        qcStatus: "NOT_RUN",
        overridden: true,
        nceId: 5,
        nceNumber: "NCE-0005",
      },
    ],
  },
];

beforeEach(() => {
  getFromOpenElisServer.mockReset();
  postToOpenElisServerFullResponse.mockReset();
  putToOpenElisServerFullResponse.mockReset();
  getFromOpenElisServer.mockImplementation((url, callback) => {
    if (url.includes("pending-tests/page")) {
      // The server pages and searches; this mirrors its search for the test.
      const search = (
        new URL(url, "http://localhost").searchParams.get("search") || ""
      ).toLowerCase();
      const items = pending.filter((test) =>
        [test.accessionNumber, test.patientName, test.testName]
          .join(" ")
          .toLowerCase()
          .includes(search),
      );
      callback({
        items,
        total: items.length,
        tests: [],
        panels: [],
        units: [
          { id: "5", name: "Hematology" },
          { id: "6", name: "Biochemistry" },
        ],
        priorities: ["STAT", "ROUTINE"],
      });
      return;
    }
    if (url.includes("setup-options")) {
      callback({ reagents: [], instruments: [] });
      return;
    }
    if (url.endsWith("/batches")) {
      callback(batches);
      return;
    }
    callback([]);
  });
});

describe("BatchWorkplan", () => {
  it("marks a pending test of an EQA order with the EQA badge", async () => {
    renderWithIntl();

    const eqaRow = (await screen.findByText("DEV-001")).closest("tr");
    expect(eqaRow).toHaveTextContent("EQA");
    expect(screen.getByText("DEV-002").closest("tr")).not.toHaveTextContent(
      "EQA",
    );
  });

  it("lists pending tests with patient, panel and priority", async () => {
    renderWithIntl();

    expect(screen.getAllByText("Batch Workplan").length).toBeGreaterThan(0);
    expect(await screen.findByText("DEV-001")).toBeInTheDocument();
    expect(screen.getByText("Doe, Jane")).toBeInTheDocument();
    expect(screen.getByText("CBC")).toBeInTheDocument();
    expect(screen.getByText("STAT (Urgent)")).toBeInTheDocument();
  });

  it("asks the server for the search and shows what it answers", async () => {
    renderWithIntl();
    await screen.findByText("DEV-001");

    fireEvent.change(screen.getByLabelText("Search"), {
      target: { value: "glucose" },
    });

    await waitFor(() =>
      expect(screen.queryByText("DEV-001")).not.toBeInTheDocument(),
    );
    expect(screen.getByText("DEV-002")).toBeInTheDocument();
    expect(
      getFromOpenElisServer.mock.calls.some(([url]) =>
        url.startsWith(
          "/rest/batch-workplans/pending-tests/page?page=1&pageSize=20&search=glucose",
        ),
      ),
    ).toBe(true);
  });

  it("searches from page 2 with one request for the first page", async () => {
    const pageOf = getFromOpenElisServer.getMockImplementation();
    getFromOpenElisServer.mockImplementation((url, callback) =>
      url.includes("pending-tests/page")
        ? pageOf(url, (res) => callback({ ...res, total: 45 }))
        : pageOf(url, callback),
    );
    renderWithIntl();
    await screen.findByText("DEV-001");
    fireEvent.click(screen.getByRole("button", { name: /next page/i }));
    await waitFor(() =>
      expect(
        getFromOpenElisServer.mock.calls.some(([url]) =>
          url.includes("page=2&"),
        ),
      ).toBe(true),
    );
    const before = getFromOpenElisServer.mock.calls.length;

    fireEvent.change(screen.getByLabelText("Search"), {
      target: { value: "glucose" },
    });

    await waitFor(() =>
      expect(screen.queryByText("DEV-001")).not.toBeInTheDocument(),
    );
    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(
      getFromOpenElisServer.mock.calls
        .slice(before)
        .map(([url]) => url)
        .filter((url) => url.includes("pending-tests/page")),
    ).toEqual([
      "/rest/batch-workplans/pending-tests/page?page=1&pageSize=20&search=glucose",
    ]);
  });

  it("asks for each filter change once, from the first page", async () => {
    renderWithIntl();
    await screen.findByText("DEV-001");
    const pageCalls = () =>
      getFromOpenElisServer.mock.calls
        .map(([url]) => url)
        .filter((url) => url.includes("pending-tests/page"));
    await waitFor(() => expect(pageCalls()).toHaveLength(1));

    fireEvent.click(screen.getByRole("combobox", { name: /Lab Unit/ }));
    fireEvent.click(await screen.findByRole("option", { name: "Hematology" }));

    await waitFor(() =>
      expect(
        pageCalls().filter((url) => url.includes("testSectionId=5")),
      ).not.toHaveLength(0),
    );
    await new Promise((resolve) => setTimeout(resolve, 50));
    const filtered = pageCalls().slice(1);
    expect(filtered).toEqual([
      "/rest/batch-workplans/pending-tests/page?page=1&pageSize=20&testSectionId=5",
    ]);
  });

  it("clears the filters with one request that drops the old search", async () => {
    renderWithIntl();
    await screen.findByText("DEV-001");
    fireEvent.change(screen.getByLabelText("Search"), {
      target: { value: "glucose" },
    });
    await waitFor(() =>
      expect(screen.queryByText("DEV-001")).not.toBeInTheDocument(),
    );
    const before = getFromOpenElisServer.mock.calls.length;

    fireEvent.click(screen.getByRole("button", { name: "Clear filters" }));

    expect(await screen.findByText("DEV-001")).toBeInTheDocument();
    await new Promise((resolve) => setTimeout(resolve, 400));
    const after = getFromOpenElisServer.mock.calls
      .slice(before)
      .map(([url]) => url)
      .filter((url) => url.includes("pending-tests/page"));
    expect(after).toEqual([
      "/rest/batch-workplans/pending-tests/page?page=1&pageSize=20",
    ]);
  });

  it("sends the batch name with the selected analyses and opens Batches", async () => {
    postToOpenElisServerFullResponse.mockImplementation(
      (_url, _body, callback) =>
        callback({
          ok: true,
          json: async () => ({ id: 9, name: "AM run" }),
        }),
    );
    renderWithIntl();

    fireEvent.click(await screen.findByLabelText("Select DEV-001"));
    fireEvent.change(screen.getByLabelText("Batch name (optional)"), {
      target: { value: "AM run" },
    });
    fireEvent.click(
      screen.getByRole("button", { name: /create batch \(1\)/i }),
    );

    expect(postToOpenElisServerFullResponse).toHaveBeenCalledWith(
      "/rest/batch-workplans/batches",
      JSON.stringify({ name: "AM run", analysisIds: ["11"] }),
      expect.any(Function),
    );
    expect(
      await screen.findByText(/Batch "AM run" created/),
    ).toBeInTheDocument();
  });

  it("lays a batch of one test out by its default QC layout and names the continuation batches", async () => {
    const pageOf = getFromOpenElisServer.getMockImplementation();
    getFromOpenElisServer.mockImplementation((url, callback) =>
      url.includes("/qc-layouts")
        ? callback([
            {
              id: 4,
              name: "Plate 12",
              capacity: 12,
              samplePlaces: 9,
              isDefault: true,
              missingRequired: [],
            },
          ])
        : pageOf(url, callback),
    );
    postToOpenElisServerFullResponse.mockImplementation(
      (_url, _body, callback) =>
        callback({
          ok: true,
          json: async () => ({
            id: 9,
            name: "AM run",
            continuedIn: [{ id: 10, name: "AM run (2)" }],
          }),
        }),
    );
    renderWithIntl();

    fireEvent.click(await screen.findByLabelText("Select DEV-001"));
    await waitFor(() =>
      expect(screen.getByLabelText("QC layout")).toHaveValue("4"),
    );
    expect(
      getFromOpenElisServer.mock.calls.some(
        ([url]) =>
          url === "/rest/batch-workplans/qc-layouts?testId=1&testSectionId=5",
      ),
    ).toBe(true);
    fireEvent.change(screen.getByLabelText("Batch name (optional)"), {
      target: { value: "AM run" },
    });
    fireEvent.click(
      screen.getByRole("button", { name: /create batch \(1\)/i }),
    );

    expect(postToOpenElisServerFullResponse).toHaveBeenCalledWith(
      "/rest/batch-workplans/batches",
      JSON.stringify({ name: "AM run", analysisIds: ["11"], qcLayoutId: 4 }),
      expect.any(Function),
    );
    expect(
      await screen.findByText(
        "Batch AM run created. Its QC layout holds fewer samples than you chose, so the rest went to AM run (2).",
      ),
    ).toBeInTheDocument();
  });

  it("refuses a batch name over 100 characters before sending it", async () => {
    renderWithIntl();

    fireEvent.click(await screen.findByLabelText("Select DEV-001"));
    fireEvent.change(screen.getByLabelText("Batch name (optional)"), {
      target: { value: "x".repeat(101) },
    });

    expect(
      screen.getByText("Batch name cannot exceed 100 characters."),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: /create batch \(1\)/i }),
    ).toBeDisabled();
  });

  it("says before creating that a batch holds one lab unit", async () => {
    renderWithIntl();
    await screen.findByText("DEV-001");

    expect(
      screen.getByText("A batch holds the tests of one lab unit."),
    ).toBeInTheDocument();
  });

  it("opens a batch whose QC is overdue and shows its tags", () => {
    renderWithIntl();
    fireEvent.click(screen.getByRole("tab", { name: "Batches (2)" }));

    const overdue = screen.getByTestId("batch-tile-7");
    expect(overdue).toHaveTextContent("QC overdue");
    expect(screen.getByRole("button", { name: "Run QC" })).toBeInTheDocument();
    expect(screen.getByTestId("batch-tile-8")).toHaveTextContent(
      "NCE: NCE-0005",
    );
    expect(screen.getByText("NCE: NCE-0005").closest("a")).toHaveAttribute(
      "href",
      "/ViewNonConformingEvent?nceNumber=NCE-0005",
    );
  });

  it("clears every batch only after confirmation", async () => {
    postToOpenElisServerFullResponse.mockImplementation(
      (_url, _body, callback) => callback({ ok: true }),
    );
    renderWithIntl();
    fireEvent.click(screen.getByRole("tab", { name: "Batches (2)" }));

    fireEvent.click(screen.getByRole("button", { name: /clear all batches/i }));
    expect(postToOpenElisServerFullResponse).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: /clear all$/i }));

    await waitFor(() =>
      expect(postToOpenElisServerFullResponse).toHaveBeenCalledWith(
        "/rest/batch-workplans/batches/archive-all",
        "{}",
        expect.any(Function),
      ),
    );
  });

  it("transitions an active batch to COMPLETED and reloads batches on success", async () => {
    putToOpenElisServerFullResponse.mockImplementation(
      (_url, _body, callback) =>
        callback({
          ok: true,
          json: async () => ({ ...batches[1], status: "COMPLETED" }),
        }),
    );
    renderWithIntl();
    fireEvent.click(screen.getByRole("tab", { name: "Batches (2)" }));

    const initialBatchLoads = getFromOpenElisServer.mock.calls.filter(([url]) =>
      url.endsWith("/batches"),
    ).length;

    const tile = screen.getByTestId("batch-tile-8");
    const menuButton = tile.querySelector("button.cds--overflow-menu");
    fireEvent.click(menuButton);
    fireEvent.click(
      await screen.findByText(messages["workplan.batch.action.complete"], {
        selector: ".cds--overflow-menu-options__option-content",
      }),
    );

    await waitFor(() =>
      expect(putToOpenElisServerFullResponse).toHaveBeenCalledWith(
        "/rest/batch-workplans/batches/8/status",
        JSON.stringify({ status: "COMPLETED" }),
        expect.any(Function),
      ),
    );
    await waitFor(() =>
      expect(
        getFromOpenElisServer.mock.calls.filter(([url]) =>
          url.endsWith("/batches"),
        ).length,
      ).toBeGreaterThan(initialBatchLoads),
    );
    expect(
      await screen.findByText(messages["workplan.batch.status.success"]),
    ).toBeInTheDocument();
  });

  it("shows an error and keeps displayed status unchanged when status transition fails", async () => {
    putToOpenElisServerFullResponse.mockImplementation(
      (_url, _body, callback) =>
        callback({
          ok: false,
          status: 409,
          json: async () => ({ message: "Cannot complete batch yet" }),
        }),
    );
    renderWithIntl();
    fireEvent.click(screen.getByRole("tab", { name: "Batches (2)" }));

    const initialBatchLoads = getFromOpenElisServer.mock.calls.filter(([url]) =>
      url.endsWith("/batches"),
    ).length;

    const tile = screen.getByTestId("batch-tile-8");
    const menuButton = tile.querySelector("button.cds--overflow-menu");
    fireEvent.click(menuButton);
    fireEvent.click(
      await screen.findByText(messages["workplan.batch.action.complete"], {
        selector: ".cds--overflow-menu-options__option-content",
      }),
    );

    await waitFor(() =>
      expect(putToOpenElisServerFullResponse).toHaveBeenCalledWith(
        "/rest/batch-workplans/batches/8/status",
        JSON.stringify({ status: "COMPLETED" }),
        expect.any(Function),
      ),
    );
    expect(
      await screen.findByText("Cannot complete batch yet"),
    ).toBeInTheDocument();
    expect(
      getFromOpenElisServer.mock.calls.filter(([url]) =>
        url.endsWith("/batches"),
      ).length,
    ).toBe(initialBatchLoads);
    expect(tile).toHaveTextContent(messages["workplan.batch.status.ACTIVE"]);
  describe("OGC-1807 printed list and address presets", () => {
    it("presets the filters from the address and drops what is not an id", async () => {
      renderWithIntl("/Workplan?testSectionId=5&priority=STAT&testId=abc");
      await screen.findByText("DEV-001");

      expect(pendingPageCalls()[0]).toBe(
        "/rest/batch-workplans/pending-tests/page?page=1&pageSize=20&testSectionId=5&priority=STAT",
      );
      fireEvent.click(screen.getByRole("combobox", { name: /Lab Unit/ }));
      expect(
        await screen.findByRole("option", { name: "Hematology" }),
      ).toHaveAttribute("aria-selected", "true");
    });

    it("presets the search from the address", async () => {
      renderWithIntl("/Workplan?search=glucose");

      expect(await screen.findByText("DEV-002")).toBeInTheDocument();
      expect(screen.queryByText("DEV-001")).not.toBeInTheDocument();
      expect(screen.getByLabelText("Search")).toHaveValue("glucose");
      expect(pendingPageCalls()[0]).toBe(
        "/rest/batch-workplans/pending-tests/page?page=1&pageSize=20&search=glucose",
      );
    });

    it("presets the order dates and the sort from the address", async () => {
      renderWithIntl(
        "/Workplan?fromDate=2026-12-01&toDate=2026-12-29&sort=testName&direction=DESC",
      );
      await screen.findByText("DEV-001");

      expect(pendingPageCalls()[0]).toBe(
        "/rest/batch-workplans/pending-tests/page?page=1&pageSize=20&fromDate=2026-12-01&toDate=2026-12-29&sort=testName&direction=DESC",
      );
      expect(screen.getByLabelText("Order date from")).toHaveValue(
        "12/01/2026",
      );
      expect(screen.getByLabelText("Order date to")).toHaveValue("12/29/2026");
    });

    it("drops a date, sort or priority the list does not know", async () => {
      renderWithIntl(
        "/Workplan?fromDate=2026-13-45&toDate=29/12/2026&sort=bogus&direction=DESC&priority=FOO",
      );
      await screen.findByText("DEV-001");

      expect(pendingPageCalls()[0]).toBe(
        "/rest/batch-workplans/pending-tests/page?page=1&pageSize=20",
      );
    });

    it("says the pending tests could not be loaded when the request fails", async () => {
      const pageOf = getFromOpenElisServer.getMockImplementation();
      getFromOpenElisServer.mockImplementation((url, callback) =>
        url.includes("pending-tests/page")
          ? callback(undefined)
          : pageOf(url, callback),
      );
      renderWithIntl();

      expect(
        await screen.findByText(messages["workplan.batch.pending.loadError"]),
      ).toBeInTheDocument();
      expect(
        screen.queryByText(messages["workplan.batch.pending.empty"]),
      ).not.toBeInTheDocument();
    });

    it("asks for the whole pool when the address presets nothing", async () => {
      renderWithIntl("/Workplan");
      await screen.findByText("DEV-001");

      expect(pendingPageCalls()[0]).toBe(
        "/rest/batch-workplans/pending-tests/page?page=1&pageSize=20",
      );
    });

    it("prints every filtered test when none is selected", async () => {
      renderWithIntl("/Workplan?testSectionId=5");
      await screen.findByText("DEV-001");

      fireEvent.click(screen.getByRole("button", { name: "Print list (2)" }));

      expect(screen.getByTestId("location")).toHaveTextContent(
        "/Workplan/print?testSectionId=5 null",
      );
    });

    it("prints only the selected tests when some are selected", async () => {
      renderWithIntl();
      fireEvent.click(await screen.findByLabelText("Select DEV-002"));

      fireEvent.click(
        screen.getByRole("button", { name: "Print list (1 selected)" }),
      );

      expect(screen.getByTestId("location")).toHaveTextContent(
        '/Workplan/print {"analysisIds":["12"]}',
      );
    });

    it("offers no printed list when nothing is pending", async () => {
      const pageOf = getFromOpenElisServer.getMockImplementation();
      getFromOpenElisServer.mockImplementation((url, callback) =>
        url.includes("pending-tests/page")
          ? pageOf(url, (res) => callback({ ...res, items: [], total: 0 }))
          : pageOf(url, callback),
      );
      renderWithIntl();

      await waitFor(() =>
        expect(
          screen.getByText(messages["workplan.batch.pending.empty"]),
        ).toBeInTheDocument(),
      );
      expect(
        screen.getByRole("button", { name: "Print list (0)" }),
      ).toBeDisabled();
    });
  });
});
