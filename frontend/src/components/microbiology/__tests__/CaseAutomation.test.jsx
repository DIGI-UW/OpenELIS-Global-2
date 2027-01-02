import React from "react";
import { render, screen, fireEvent, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { IntlProvider } from "react-intl";
import { Router } from "react-router-dom";
import { createMemoryHistory } from "history";
import messages from "../../../languages/en.json";
import CaseIncomingWorkspace from "../CaseIncomingWorkspace";
import CultureWorklist from "../CultureWorklist";
import useContainerScanner from "../useContainerScanner";
import { getFromOpenElisServer } from "../../utils/Utils";
import { loadLabClock, resetLabClock } from "../../utils/labClock";

vi.mock("../../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(actual.getFromOpenElisServer),
  };
});
const detail = {
  id: "case-1",
  canWrite: true,
  samples: [{ sampleItemId: "tube-1", label: "Tube 1" }],
};
const incoming = {
  id: "incoming-1",
  testName: "Culture assay",
  state: "WAITING",
  rawResultValue: "Growth",
  sampleItemId: "tube-1",
  receivedAt: "2026-01-01T10:00:00Z",
  result: { components: [{ value: "Growth" }] },
};
function renderPage(element, initialEntry = "/Microbiology/worklist") {
  const history = createMemoryHistory({
    initialEntries: [initialEntry],
  });
  render(
    <IntlProvider locale="en" messages={messages}>
      <Router history={history}>{element}</Router>
    </IntlProvider>,
  );
  return history;
}
test("reviewing a queue row does not place it until the user confirms a sample", async () => {
  const service = {
    getIncoming: vi.fn().mockResolvedValue([incoming]),
    placeIncoming: vi.fn().mockResolvedValue({ ...incoming, state: "PLACED" }),
  };
  renderPage(<CaseIncomingWorkspace detail={detail} service={service} />);
  fireEvent.click(
    await screen.findByRole("button", { name: "Review placement" }),
  );
  expect(service.placeIncoming).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole("button", { name: "Place result" }));
  await waitFor(() =>
    expect(service.placeIncoming).toHaveBeenCalledWith("case-1", "incoming-1", {
      sampleItemId: "tube-1",
      targetCaseId: "case-1",
      reason: "",
    }),
  );
});
test("read-only links can inspect incoming evidence but have no placement action", async () => {
  const service = { getIncoming: vi.fn().mockResolvedValue([incoming]) };
  renderPage(
    <CaseIncomingWorkspace
      detail={{ ...detail, canWrite: false }}
      service={service}
    />,
  );
  expect(await screen.findByText("Culture assay")).toBeVisible();
  expect(screen.queryByRole("button", { name: "Review placement" })).toBeNull();
});
function Scanner({ service }) {
  useContainerScanner(service);
  return <input aria-label="Ordinary typing" />;
}
test("a rapid complete container scan resolves before navigating, ordinary input stays put", async () => {
  const caseId = "11111111-1111-4111-8111-111111111111",
    rowId = "22222222-2222-4222-8222-222222222222";
  const service = {
    resolveContainer: vi
      .fn()
      .mockResolvedValue({ caseId, rowId, scope: "CULTURE" }),
  };
  const history = renderPage(<Scanner service={service} />);
  fireEvent.keyDown(window, { key: "a" });
  fireEvent.keyDown(window, { key: "Enter" });
  expect(service.resolveContainer).not.toHaveBeenCalled();
  const code = `PLT-${caseId}-${rowId}`;
  for (const key of code) fireEvent.keyDown(window, { key });
  fireEvent.keyDown(window, { key: "Enter" });
  await waitFor(() =>
    expect(history.location.pathname).toBe(`/Microbiology/cases/${caseId}`),
  );
  expect(history.location.search).toContain(`row=${rowId}`);
  expect(service.resolveContainer).toHaveBeenCalledWith(code);
});
test("culture filters request culture-grain rows and show due reasons", async () => {
  const service = {
    searchBench: vi.fn().mockResolvedValue({
      rows: [
        {
          id: "case-1:row-1",
          caseId: "case-1",
          cultureId: "row-1",
          accessionNumber: "OWNED-001",
          canWrite: true,
          attention: ["CHECK_DUE"],
          culture: { containerIdentifier: "Plate A" },
        },
      ],
      labUnits: [],
      total: 1,
    }),
  };
  renderPage(<CultureWorklist service={service} />);
  expect(await screen.findByText("Plate A")).toBeVisible();
  fireEvent.change(
    screen.getByLabelText(messages["microbiology.culture.title"]),
    { target: { value: "CHECK_DUE" } },
  );
  await waitFor(() =>
    expect(service.searchBench).toHaveBeenLastCalledWith(
      expect.stringContaining("cultureFilter=CHECK_DUE"),
    ),
  );
  expect(await screen.findByText("Culture check due")).toBeVisible();
});

test("batch inoculation keeps the test selection outside the culture request", async () => {
  const service = {
    searchBench: vi.fn().mockResolvedValue({
      rows: [
        {
          id: "case-1",
          caseId: "case-1",
          sampleItemId: "tube-1",
          sampleTypeId: "blood",
          accessionNumber: "OWNED-001",
          canWrite: true,
          attention: [],
          cultureTests: [{ id: "culture-test", value: "Blood culture" }],
        },
      ],
      labUnits: [],
      total: 1,
    }),
    getCultureOptions: vi.fn().mockResolvedValue({
      media: [{ id: 1, name: "Agar", lots: [{ id: 2, lotNumber: "LOT-2" }] }],
      atmospheres: [{ id: "air", value: "Air" }],
    }),
    benchAction: vi
      .fn()
      .mockResolvedValue([{ caseId: "case-1", actionId: "action-1" }]),
  };
  renderPage(<CultureWorklist service={service} />);
  await screen.findByText("OWNED-001");
  fireEvent.change(
    screen.getByLabelText(messages["microbiology.culture.title"]),
    { target: { value: "AWAITING_INOCULATION" } },
  );
  await screen.findByText("OWNED-001");
  fireEvent.click(screen.getAllByRole("checkbox").at(-1));
  fireEvent.click(
    screen.getByRole("button", { name: "Inoculate selected cases" }),
  );
  await screen.findByText("Blood culture");
  expect(
    screen.queryByText(messages["microbiology.culture.sourceSampleItemId"]),
  ).toBeNull();
  for (const [id, value] of Object.entries({
    cultureTestId: "culture-test",
    mediumItemId: "1",
    lotId: "2",
    atmosphereId: "air",
    inoculatedAt: "2026-10-10T10:00",
  })) {
    fireEvent.change(document.getElementById(`bench-${id}`), {
      target: { value },
    });
  }
  service.searchBench.mockResolvedValue({ rows: [], labUnits: [], total: 0 });
  fireEvent.click(screen.getByRole("button", { name: "Save", exact: true }));
  await waitFor(() =>
    expect(service.benchAction).toHaveBeenCalledWith({
      action: "INOCULATE",
      cases: [{ caseId: "case-1", sampleItemId: "tube-1", cultureIds: [] }],
      sampleTypeId: "blood",
      cultureTestId: "culture-test",
      culture: {
        mediumItemId: 1,
        lotId: 2,
        atmosphereId: "air",
        duration: "24",
        durationUnit: "HOURS",
        inoculatedAt: new Date("2026-10-10T10:00").toISOString(),
      },
    }),
  );
  expect(await screen.findByText("OWNED-001: Action saved")).toBeVisible();
  await waitFor(() =>
    expect(screen.queryByRole("button", { name: "OWNED-001" })).toBeNull(),
  );
  expect(
    screen.getByRole("button", { name: "Inoculate selected cases" }),
  ).toBeDisabled();
});

test("the bench names the specimen a case with several specimens will be inoculated from", async () => {
  const row = (caseId, accessionNumber, specimenLabel) => ({
    id: caseId,
    caseId,
    sampleItemId: `${caseId}-tube`,
    sampleTypeId: "urine",
    specimenType: "Urine",
    specimenLabel,
    accessionNumber,
    canWrite: true,
    attention: [],
    cultureTests: [{ id: "culture-test", value: "Urine culture" }],
  });
  const service = {
    searchBench: vi.fn().mockResolvedValue({
      rows: [
        row("case-1", "OWNED-001", "OWNED-001-1"),
        row("case-2", "OWNED-002"),
      ],
      labUnits: [],
      total: 2,
    }),
    getCultureOptions: vi
      .fn()
      .mockResolvedValue({ media: [], atmospheres: [] }),
  };
  renderPage(<CultureWorklist service={service} />);
  const first = (await screen.findByText("OWNED-001")).closest("tr");
  expect(within(first).getByText("OWNED-001-1")).toBeVisible();
  const second = screen.getByText("OWNED-002").closest("tr");
  expect(within(second).getAllByRole("cell")[3].textContent).toBe("Urine");
  fireEvent.change(
    screen.getByLabelText(messages["microbiology.culture.title"]),
    { target: { value: "AWAITING_INOCULATION" } },
  );
  await screen.findByText("OWNED-001");
  fireEvent.click(screen.getAllByRole("checkbox").at(-2));
  fireEvent.click(screen.getAllByRole("checkbox").at(-1));
  fireEvent.click(
    screen.getByRole("button", { name: "Inoculate selected cases" }),
  );
  const source = await screen.findByText(
    messages["microbiology.culture.sourceSampleItemId"],
  );
  expect(source.parentElement).toHaveTextContent("OWNED-001-1");
  expect(source.parentElement).not.toHaveTextContent("OWNED-002");
});

test("a bench extension with the reason Other cannot be saved without a note", async () => {
  const service = {
    searchBench: vi.fn().mockResolvedValue({
      rows: [
        {
          id: "case-1:row-1",
          caseId: "case-1",
          cultureId: "row-1",
          sampleItemId: "tube-1",
          accessionNumber: "OWNED-001",
          canWrite: true,
          attention: ["CHECK_DUE"],
          culture: { containerIdentifier: "Plate A" },
        },
      ],
      labUnits: [],
      total: 1,
    }),
    getCultureOptions: vi.fn().mockResolvedValue({
      media: [],
      atmospheres: [],
      extensionReasons: [
        { id: "slow", value: "Slow growth" },
        { id: "other", value: "Other" },
      ],
      extendReasonOtherId: "other",
    }),
    benchAction: vi.fn(),
  };
  renderPage(
    <CultureWorklist service={service} />,
    "/Microbiology/worklist?cultureFilter=CHECK_DUE",
  );
  await screen.findByText("Plate A");
  fireEvent.click(screen.getAllByRole("checkbox").at(-1));
  fireEvent.click(
    screen.getByRole("button", { name: "Extend incubation by 24 hours" }),
  );
  await screen.findByRole("option", { name: "Other" });
  const save = screen.getByRole("button", { name: "Save", exact: true });
  const note = document.getElementById("bench-note");

  fireEvent.change(document.getElementById("bench-reasonId"), {
    target: { value: "other" },
  });
  expect(save).toBeDisabled();
  expect(note).toHaveAttribute("aria-required", "true");

  fireEvent.change(note, { target: { value: "Plate cracked" } });
  expect(save).toBeEnabled();

  fireEvent.change(note, { target: { value: "" } });
  fireEvent.change(document.getElementById("bench-reasonId"), {
    target: { value: "slow" },
  });
  expect(save).toBeEnabled();
  expect(note).not.toHaveAttribute("aria-required");
});

test("a pending bench filter cannot select stale rows or run their actions", async () => {
  let finishSearch;
  const firstRow = {
    id: "case-1:row-1",
    caseId: "case-1",
    cultureId: "row-1",
    accessionNumber: "OWNED-001",
    canWrite: true,
    attention: ["CHECK_DUE"],
    culture: { containerIdentifier: "Plate A" },
  };
  const service = {
    searchBench: vi
      .fn()
      .mockResolvedValueOnce({ rows: [firstRow], labUnits: [], total: 1 })
      .mockImplementationOnce(
        () =>
          new Promise((resolve) => {
            finishSearch = resolve;
          }),
      ),
  };
  renderPage(<CultureWorklist service={service} />);
  await screen.findByText("Plate A");
  fireEvent.click(screen.getByRole("checkbox", { name: "Select row" }));
  expect(
    screen.getByRole("button", { name: "Print bench sheet" }),
  ).toBeEnabled();

  fireEvent.change(
    screen.getByLabelText(messages["microbiology.culture.title"]),
    {
      target: { value: "FINAL_READ_DUE" },
    },
  );
  expect(screen.queryByText("Plate A")).toBeNull();
  expect(screen.queryByRole("checkbox", { name: "Select row" })).toBeNull();
  expect(
    screen.getByRole("checkbox", { name: "Select all rows" }),
  ).toBeDisabled();
  expect(
    screen.getByRole("button", { name: "Print bench sheet" }),
  ).toBeDisabled();
  expect(
    screen.getByRole("button", { name: "Record no growth" }),
  ).toBeDisabled();

  finishSearch({
    rows: [
      {
        ...firstRow,
        id: "case-1:row-2",
        cultureId: "row-2",
        culture: { containerIdentifier: "Plate B" },
      },
    ],
    labUnits: [],
    total: 1,
  });
  await screen.findByText("Plate B");
  expect(
    screen.getByRole("checkbox", { name: "Select row" }),
  ).not.toBeChecked();
  fireEvent.click(screen.getByRole("checkbox", { name: "Select row" }));
  expect(
    screen.getByRole("button", { name: "Print bench sheet" }),
  ).toBeEnabled();
  expect(
    screen.getByRole("button", { name: "Record no growth" }),
  ).toBeEnabled();
});

test("a culture worklist deep link preserves its accession search", async () => {
  const service = {
    searchBench: vi
      .fn()
      .mockResolvedValue({ rows: [], labUnits: [], total: 0 }),
  };
  renderPage(
    <CultureWorklist service={service} />,
    "/Microbiology/worklist?grain=bench&q=OWNED-002",
  );
  expect(
    screen.getByLabelText(messages["microbiology.case.search"]),
  ).toHaveValue("OWNED-002");
  await waitFor(() =>
    expect(service.searchBench).toHaveBeenCalledWith(
      expect.stringContaining("q=OWNED-002"),
    ),
  );
});

test.each([
  ["urine", ["common"], false],
  ["blood", ["different"], false],
  ["blood", ["common", "second-only"], true],
])(
  "inoculation selection requires a shared specimen and test: %s %j",
  async (sampleType, tests, allowed) => {
    const row = (id, sampleTypeId, ids) => ({
      id,
      caseId: id,
      sampleItemId: id + "-tube",
      sampleTypeId,
      accessionNumber: id,
      canWrite: true,
      attention: [],
      cultureTests: ids.map((id) => ({ id, value: id })),
    });
    const service = {
      searchBench: vi.fn().mockResolvedValue({
        rows: [
          row("case-one", "blood", ["common", "first-only"]),
          row("case-two", sampleType, tests),
        ],
        labUnits: [],
        total: 2,
      }),
      getCultureOptions: vi
        .fn()
        .mockResolvedValue({ media: [], atmospheres: [] }),
    };
    renderPage(
      <CultureWorklist service={service} />,
      "/Microbiology/worklist?cultureFilter=AWAITING_INOCULATION",
    );
    await screen.findByText("case-two");
    fireEvent.change(document.getElementById("bench-filter"), {
      target: { value: "AWAITING_INOCULATION" },
    });
    await waitFor(() =>
      expect(service.searchBench).toHaveBeenLastCalledWith(
        expect.stringContaining("cultureFilter=AWAITING_INOCULATION"),
      ),
    );
    screen
      .getAllByRole("checkbox")
      .slice(-2)
      .forEach((checkbox) => fireEvent.click(checkbox));
    const action = screen.getByRole("button", {
      name: "Inoculate selected cases",
    });
    if (!allowed) {
      expect(action).toBeDisabled();
      expect(
        screen.getByText(
          messages["microbiology.bench.inoculationPairRequired"],
        ),
      ).toBeVisible();
      expect(service.getCultureOptions).not.toHaveBeenCalled();
    } else {
      expect(action).toBeEnabled();
      fireEvent.click(action);
      await screen.findByRole("option", { name: "common" });
      expect(
        screen.queryByRole("option", { name: "first-only" }),
      ).not.toBeInTheDocument();
      expect(
        screen.queryByRole("option", { name: "second-only" }),
      ).not.toBeInTheDocument();
      expect(
        screen.getByRole("button", { name: "Save", exact: true }),
      ).toBeDisabled();
    }
  },
);

test("printing awaiting inoculation retains the pending specimen grain", async () => {
  const service = {
    searchBench: vi.fn().mockResolvedValue({
      rows: [
        {
          id: "case-1",
          caseId: "case-1",
          labUnitId: "unit",
          sampleItemId: "pending-tube",
          accessionNumber: "PENDING-001",
          attention: [],
          cultureTests: [],
        },
      ],
      labUnits: [],
      total: 1,
    }),
    printBench: vi.fn().mockResolvedValue({ id: "sheet", labUnitId: "unit" }),
  };
  renderPage(<CultureWorklist service={service} />);
  await screen.findByText("PENDING-001");
  fireEvent.change(
    screen.getByLabelText(messages["microbiology.culture.title"]),
    {
      target: { value: "AWAITING_INOCULATION" },
    },
  );
  await screen.findByText("PENDING-001");
  fireEvent.click(screen.getAllByRole("checkbox").at(-1));
  fireEvent.click(screen.getByRole("button", { name: "Print bench sheet" }));
  await waitFor(() =>
    expect(service.printBench).toHaveBeenCalledWith({
      labUnitId: "unit",
      caseIds: ["case-1"],
      cultureIds: [],
      awaitingInoculation: true,
    }),
  );
});

describe("bench inoculation on a lab clock in another zone", () => {
  beforeEach(async () => {
    getFromOpenElisServer.mockImplementationOnce((url, callback) =>
      callback({ timezone: "Pacific/Kiritimati" }),
    );
    await loadLabClock();
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date("2026-10-09T20:00:05.123Z"));
  });
  afterEach(() => {
    vi.useRealTimers();
    resetLabClock();
  });

  test("defaults to and saves the lab's wall-clock time", async () => {
    const service = {
      searchBench: vi.fn().mockResolvedValue({
        rows: [
          {
            id: "case-1",
            caseId: "case-1",
            sampleItemId: "tube-1",
            sampleTypeId: "blood",
            accessionNumber: "OWNED-001",
            canWrite: true,
            attention: [],
            cultureTests: [{ id: "culture-test", value: "Blood culture" }],
          },
        ],
        labUnits: [],
        total: 1,
      }),
      getCultureOptions: vi
        .fn()
        .mockResolvedValue({ media: [], atmospheres: [] }),
      benchAction: vi
        .fn()
        .mockResolvedValue([{ caseId: "case-1", actionId: "action-1" }]),
    };
    renderPage(
      <CultureWorklist service={service} />,
      "/Microbiology/worklist?cultureFilter=AWAITING_INOCULATION",
    );
    await screen.findByText("OWNED-001");
    fireEvent.click(screen.getAllByRole("checkbox").at(-1));
    fireEvent.click(
      screen.getByRole("button", { name: "Inoculate selected cases" }),
    );
    await screen.findByRole("option", { name: "Blood culture" });
    const inoculatedAt = document.getElementById("bench-inoculatedAt");
    expect(inoculatedAt).toHaveValue("2026-10-10T10:00:05.123");
    fireEvent.change(document.getElementById("bench-cultureTestId"), {
      target: { value: "culture-test" },
    });
    fireEvent.change(inoculatedAt, { target: { value: "2026-10-10T08:30" } });
    fireEvent.click(screen.getByRole("button", { name: "Save", exact: true }));
    await waitFor(() =>
      expect(service.benchAction).toHaveBeenCalledWith({
        action: "INOCULATE",
        cases: [{ caseId: "case-1", sampleItemId: "tube-1", cultureIds: [] }],
        sampleTypeId: "blood",
        cultureTestId: "culture-test",
        culture: {
          mediumItemId: null,
          lotId: null,
          duration: "24",
          durationUnit: "HOURS",
          inoculatedAt: "2026-10-09T18:30:00.000Z",
        },
      }),
    );
  });
});
