import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { createMemoryHistory } from "history";
import { Router } from "react-router-dom";
import { vi } from "vitest";
import messages from "../../languages/en.json";
import { ConfigurationContext, NotificationContext } from "../layout/Layout";
import AnalyserResults, {
  buildHeldResultResolutionUrl,
  groupBySample,
} from "./AnalyserResults";

const { postResults, getFromServer, formatLabNumber } = vi.hoisted(() => ({
  postResults: vi.fn(),
  getFromServer: vi.fn(),
  formatLabNumber: vi.fn((value) => value),
}));

vi.mock("../utils/Utils", () => ({
  convertAlphaNumLabNumForDisplay: formatLabNumber,
  postToOpenElisServerFullResponse: postResults,
  getFromOpenElisServer: getFromServer,
}));

const heldResult = {
  id: "1004",
  analyzerId: "2001",
  accessionNumber: "ACC654321",
  testName: "QUAL_RESULT",
  result: "POSITIVE",
  rawTestCode: "QUAL_RESULT",
  rawResultValue: "POSITIVE",
  importIssueReason: "unknown_analyzer_result_value",
  sourceProfileId: "genexpert-astm",
  sourceProfileRevision: 3,
  sourceProtocol: "ASTM",
  sourceTransport: "TCP",
  readOnly: true,
  isControl: false,
  sampleGroupingNumber: 1,
};

const mappedQualitativeResult = {
  id: "1005",
  analyzerId: "2001",
  accessionNumber: "ACC654321",
  testName: "MTB-RIF",
  result: "1379",
  testResultType: "D",
  dictionaryResultList: [
    { id: "1378", displayValue: "MTB DETECTED" },
    { id: "1379", displayValue: "NOT DETECTED" },
  ],
  readOnly: false,
  isControl: false,
  sampleGroupingNumber: 1,
};

const renderResults = (
  resultList = [heldResult],
  sampleGroup = [resultList[0]],
  extraProps = {},
  accessionFormat = "",
  paging,
) => {
  const history = createMemoryHistory({
    initialEntries: ["/AnalyzerResults?id=2001"],
  });
  const addNotification = vi.fn();
  const view = render(
    <Router history={history}>
      <IntlProvider locale="en" messages={messages}>
        <ConfigurationContext.Provider
          value={{
            configurationProperties: { AccessionFormat: accessionFormat },
          }}
        >
          <NotificationContext.Provider
            value={{
              setNotificationVisible: vi.fn(),
              addNotification,
            }}
          >
            <AnalyserResults
              results={{
                resultList: resultList.map((row) => ({ ...row })),
                paging,
              }}
              analyzerId="2001"
              {...extraProps}
            />
          </NotificationContext.Provider>
        </ConfigurationContext.Provider>
      </IntlProvider>
    </Router>,
  );
  return { ...view, history, addNotification };
};

/** The decision radio of a result row, by field. */
const decision = (id, field = "isAccepted") =>
  document.getElementById(`resultList${id}.${field}`);

/** Opens the row's details: the instrument's metadata, the components, the note. */
const openDetails = (id) =>
  fireEvent.click(
    within(screen.getByTestId(`result-row-${id}`)).getByRole("button", {
      name: "Details",
    }),
  );

/** Brings a sample into view from the rail. */
const showSample = (key) =>
  fireEvent.click(screen.getByTestId(`sample-tab-${key}`));

/** The sample in view's own bulk decision, from the menu in its header. */
const decideSample = (itemText) => {
  const detail = screen.getByTestId("sample-detail");
  fireEvent.click(
    within(detail).getByRole("button", {
      name: "More decisions for this sample",
    }),
  );
  fireEvent.click(screen.getByText(itemText));
};

const matched = (id, group, extra = {}) => ({
  ...mappedQualitativeResult,
  id,
  accessionNumber: "ACC-" + group,
  sampleGroupingNumber: group,
  placement: {
    state: "RESOLVED",
    match: "ACCESSION",
    tubes: [{ sampleItemId: "10", externalId: "ACC-" + group + "-1" }],
    analyses: [{ analysisId: "50", sampleItemId: "10", awaitingResult: true }],
    proposedSampleItemId: "10",
    proposedAnalysisId: "50",
  },
  ...extra,
});

describe("AnalyserResults", () => {
  beforeEach(() => {
    postResults.mockReset();
    getFromServer.mockReset();
    formatLabNumber.mockReset().mockImplementation((value) => value);
  });

  it("accepts a matched sample at once, and asks first for a sample that is not", () => {
    const unordered = matched("2002", 2, {
      placement: {
        state: "UNORDERED_ONE_FITS",
        match: "ACCESSION",
        tubes: [{ sampleItemId: "11", externalId: "ACC-2-1" }],
        analyses: [],
        proposedSampleItemId: "11",
      },
    });
    const first = matched("2001", 1);
    renderResults([first, unordered]);

    // The matched sample is in view first; its Accept all needs no question.
    fireEvent.click(screen.getByRole("button", { name: "Accept all" }));
    expect(
      screen.queryByRole("dialog", { name: /Accept all/ }),
    ).not.toBeInTheDocument();
    expect(decision("2001").checked).toBe(true);

    // The unordered sample asks first, with its placement in view.
    showSample("2");
    fireEvent.click(screen.getByRole("button", { name: "Accept all" }));
    const dialog = screen.getByRole("dialog", {
      name: "Accept all 1 results for ACC-2?",
    });
    expect(dialog).toHaveTextContent("Test not ordered");
    expect(decision("2002").checked).toBe(false);
    fireEvent.click(within(dialog).getByRole("button", { name: "Accept all" }));
    expect(
      screen.queryByRole("dialog", { name: /Accept all/ }),
    ).not.toBeInTheDocument();
    expect(decision("2002").checked).toBe(true);
  });

  it("marks a later reading with another value and asks before accepting its sample", () => {
    const first = matched("2051", 1, { rawTestCode: "MTB" });
    const later = matched("2052", 1, {
      rawTestCode: "MTB",
      // A waiting reading carries its answer's words, not its id.
      result: "MTB DETECTED",
      readOnly: true,
      differentReading: true,
    });
    renderResults([first, later]);

    expect(
      within(screen.getByTestId("result-row-2051")).getByText("NOT DETECTED"),
    ).toBeInTheDocument();
    expect(
      within(screen.getByTestId("result-row-2052")).getByText("MTB DETECTED"),
    ).toBeInTheDocument();

    expect(screen.getByTestId("result-row-2052")).toHaveTextContent(
      "Different value",
    );
    expect(screen.getByTestId("result-row-2051")).not.toHaveTextContent(
      "Different value",
    );

    fireEvent.click(screen.getByRole("button", { name: "Accept all" }));
    const dialog = screen.getByRole("dialog", { name: /Accept all/ });
    expect(dialog).toHaveTextContent("two different values");
    expect(dialog).not.toHaveTextContent("not matched to one order");
    expect(decision("2051").checked).toBe(false);
    fireEvent.click(within(dialog).getByRole("button", { name: "Accept all" }));
    expect(decision("2051").checked).toBe(true);
  });

  it("asks before accepting a sample whose patient cannot be checked against the order", () => {
    const first = matched("2101", 1, {
      placement: {
        ...matched("2101", 1).placement,
        patient: { status: "MATCH", instrumentId: "PAT-1" },
      },
    });
    const unverified = matched("2102", 2, {
      placement: {
        ...matched("2102", 2).placement,
        patient: { status: "NO_ORDER_PATIENT", instrumentId: "PAT-77" },
      },
    });
    renderResults([first, unverified]);

    fireEvent.click(screen.getByRole("button", { name: "Accept all" }));
    expect(decision("2101").checked).toBe(true);

    showSample("2");
    fireEvent.click(screen.getByRole("button", { name: "Accept all" }));
    const dialog = screen.getByRole("dialog", { name: /Accept all/ });
    expect(dialog).toHaveTextContent("PAT-77");
    fireEvent.click(within(dialog).getByRole("button", { name: "Cancel" }));
    expect(decision("2102").checked).toBe(false);
  });

  it("lets the reviewer write the note a mismatch held for placement needs", () => {
    const held = matched("3101", 1, {
      importIssueReason: "awaiting_placement",
      placement: {
        ...matched("3101", 1).placement,
        patient: { status: "MISMATCH", instrumentId: "PAT-9", orderName: "B" },
      },
    });
    renderResults([held]);

    openDetails("3101");
    fireEvent.change(document.getElementById("resultList3101.note"), {
      target: { value: "Relabelled tube, checked with the ward" },
    });
    fireEvent.click(document.getElementById("resultList3101.isAccepted"));
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    const submitted = JSON.parse(postResults.mock.calls[0][1]);
    expect(submitted.resultList[0].note).toBe(
      "Relabelled tube, checked with the ward",
    );
  });

  it("keeps a result held for placement actionable and posts the chosen analysis", () => {
    const held = matched("3001", 1, {
      importIssueReason: "awaiting_placement",
      placement: {
        state: "MULTI_TUBE",
        match: "ACCESSION",
        tubes: [
          { sampleItemId: "10", externalId: "ACC-1-1" },
          { sampleItemId: "11", externalId: "ACC-1-2" },
        ],
        analyses: [
          { analysisId: "50", sampleItemId: "10", awaitingResult: true },
          { analysisId: "51", sampleItemId: "11", awaitingResult: true },
        ],
      },
    });
    renderResults([held]);

    fireEvent.change(screen.getByLabelText("Analysis this result belongs to"), {
      target: { value: "51" },
    });
    fireEvent.click(document.getElementById("resultList3001.isAccepted"));
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    const submitted = JSON.parse(postResults.mock.calls[0][1]);
    expect(submitted.resultList[0].chosenAnalysisId).toBe("51");
    expect(submitted.resultList[0].isAccepted).toBe(true);
  });

  it("posts the order and reason when a result is placed on another order", () => {
    renderResults([matched("6001", 1)]);

    fireEvent.click(
      screen.getByRole("button", { name: "Place on another order" }),
    );
    fireEvent.change(screen.getByLabelText("Order (lab number)"), {
      target: { value: "DEV01260000000000038" },
    });
    fireEvent.change(screen.getByLabelText("Why this belongs to that order"), {
      target: { value: "Label misread" },
    });
    fireEvent.click(document.getElementById("resultList6001.isAccepted"));
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    const submitted = JSON.parse(postResults.mock.calls[0][1]);
    expect(submitted.resultList[0].redirectAccession).toBe(
      "DEV01260000000000038",
    );
    expect(submitted.resultList[0].redirectReason).toBe("Label misread");
  });

  it("offers an empty order field for the next sample after one was placed on another order", () => {
    renderResults([matched("6101", 1), matched("6102", 2)]);

    fireEvent.click(
      screen.getByRole("button", { name: "Place on another order" }),
    );
    fireEvent.change(screen.getByLabelText("Order (lab number)"), {
      target: { value: "DEV01260000000000038" },
    });
    showSample("2");

    expect(
      screen.getByRole("button", { name: "Place on another order" }),
    ).toBeInTheDocument();
    expect(screen.queryByLabelText("Order (lab number)")).toBeNull();

    showSample("1");
    expect(screen.getByLabelText("Order (lab number)")).toHaveValue(
      "DEV01260000000000038",
    );
  });

  it("opens the bundle a result arrived in when the sample's own is another", async () => {
    getFromServer.mockImplementation((url, callback) =>
      callback({ resourceType: "Bundle" }),
    );
    renderResults([
      matched("5101", 1, { deliveryReceiptId: "receipt-1" }),
      matched("5102", 1, {
        testId: "902",
        testName: "Second test",
        deliveryReceiptId: "receipt-2",
      }),
    ]);

    openDetails("5101");
    expect(
      within(screen.getByTestId("result-row-5101")).queryByRole("button", {
        name: "View bundle",
      }),
    ).toBeNull();
    openDetails("5102");
    fireEvent.click(
      within(screen.getByTestId("result-row-5102")).getByRole("button", {
        name: "View bundle",
      }),
    );

    expect(await screen.findByTestId("delivery-bundle")).toBeInTheDocument();
    expect(getFromServer.mock.calls[0][0]).toBe(
      "/rest/analyzer/deliveries/receipt-2/bundle",
    );
  });

  it("names the result whose patient differs when a sample's results disagree on the patient", () => {
    const agrees = matched("2201", 1, {
      placement: {
        ...matched("2201", 1).placement,
        patient: { status: "MATCH", instrumentId: "PAT-1" },
      },
    });
    const differs = matched("2202", 1, {
      testId: "902",
      testName: "Second test",
      placement: {
        ...matched("2202", 1).placement,
        patient: { status: "MISMATCH", instrumentId: "PAT-9", orderName: "B" },
      },
    });
    renderResults([agrees, differs]);

    const row = screen.getByTestId("result-row-2202");
    expect(within(row).getByText("Patient mismatch")).toBeInTheDocument();
    expect(
      within(screen.getByTestId("result-row-2201")).queryByText(
        "Patient mismatch",
      ),
    ).toBeNull();
    openDetails("2202");
    expect(row).toHaveTextContent(
      "The analyzer reported patient PAT-9, but the order's patient is B.",
    );
  });

  it("names each result's own tube when a sample's results go to different tubes", () => {
    const tubes = [
      { sampleItemId: "10", externalId: "ACC-1-1" },
      { sampleItemId: "11", externalId: "ACC-1-2" },
    ];
    const onFirstTube = matched("7201", 1, {
      placement: { ...matched("7201", 1).placement, tubes },
    });
    const onSecondTube = matched("7202", 1, {
      testId: "902",
      testName: "Second test",
      placement: {
        ...matched("7202", 1).placement,
        tubes,
        analyses: [
          { analysisId: "51", sampleItemId: "11", awaitingResult: true },
        ],
        proposedSampleItemId: "11",
        proposedAnalysisId: "51",
      },
    });
    renderResults([onFirstTube, onSecondTube]);

    expect(
      screen.queryByText("One analysis on ACC-1-1 is waiting for this result."),
    ).toBeNull();
    openDetails("7201");
    openDetails("7202");
    expect(screen.getByTestId("result-row-7201")).toHaveTextContent(
      "One analysis on ACC-1-1 is waiting for this result.",
    );
    expect(screen.getByTestId("result-row-7202")).toHaveTextContent(
      "One analysis on ACC-1-2 is waiting for this result.",
    );
  });

  it("posts the order on each of a sample's results, so accepting one alone still places it there", () => {
    renderResults([
      matched("6201", 1),
      matched("6202", 1, { testId: "902", testName: "Second test" }),
    ]);

    fireEvent.click(
      screen.getByRole("button", { name: "Place on another order" }),
    );
    fireEvent.change(screen.getByLabelText("Order (lab number)"), {
      target: { value: "DEV01260000000000038" },
    });
    fireEvent.change(screen.getByLabelText("Why this belongs to that order"), {
      target: { value: "Label misread" },
    });
    fireEvent.click(document.getElementById("resultList6202.isAccepted"));
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    const submitted = JSON.parse(postResults.mock.calls[0][1]);
    const accepted = submitted.resultList.find((row) => row.id === "6202");
    expect(accepted.redirectAccession).toBe("DEV01260000000000038");
    expect(accepted.redirectReason).toBe("Label misread");
  });

  it("shows every warning raised about a sample, whichever result carried it", () => {
    renderResults([
      matched("4201", 1, { instrumentSampleFlags: "Anemia" }),
      matched("4202", 1, {
        testId: "902",
        testName: "Second test",
        instrumentSampleFlags: "Clot detected",
      }),
    ]);

    expect(screen.getByTestId("InstrumentSampleFlags")).toHaveTextContent(
      "Analyzer flags: Anemia; Clot detected",
    );
  });

  it("shows a held test's components beneath it, each with its own way out", () => {
    const failed = {
      ...heldResult,
      testId: "301",
      importIssueReason: "run_failed",
    };
    renderResults([
      { ...failed, id: "7101", rawResultValue: "ERROR" },
      {
        ...failed,
        id: "7102",
        componentId: "comp-1",
        componentLabel: "Target A",
        rawResultValue: "NO RESULT",
      },
    ]);

    const part = within(
      screen.getByTestId("held-analyzer-result-7101"),
    ).getByTestId("held-analyzer-result-7102");
    expect(part).toHaveTextContent("NO RESULT");
    expect(
      within(part).getByRole("button", { name: "Dismiss as failed run" }),
    ).toBeInTheDocument();
  });

  it("shows the specimen ID the instrument sent when it differs from the accession", () => {
    renderResults([matched("4001", 1, { instrumentSpecimenId: "ACC-1-2" })]);
    expect(screen.getByTestId("InstrumentSpecimenId")).toHaveTextContent(
      "Analyzer sent: ACC-1-2",
    );
  });

  it("shows the warnings the instrument raised about a sample once, with its lab number", () => {
    const flags = { instrumentSampleFlags: "Anemia, Hypochromia" };
    renderResults([matched("4101", 1, flags), matched("4102", 1, flags)]);

    const shown = screen.getAllByTestId("InstrumentSampleFlags");
    expect(shown).toHaveLength(1);
    expect(shown[0]).toHaveTextContent("Analyzer flags: Anemia, Hypochromia");
  });

  it("opens the delivery bundle from the row", async () => {
    getFromServer.mockImplementation((url, callback) =>
      callback({ resourceType: "Bundle" }),
    );
    renderResults([matched("5001", 1, { deliveryReceiptId: "receipt-1" })]);

    fireEvent.click(screen.getByRole("button", { name: "View bundle" }));

    expect(await screen.findByTestId("delivery-bundle")).toHaveTextContent(
      '"resourceType": "Bundle"',
    );
    expect(getFromServer.mock.calls[0][0]).toBe(
      "/rest/analyzer/deliveries/receipt-1/bundle",
    );
  });

  it("offers a held result only the decisions a save acts on", () => {
    renderResults([
      matched("3201", 1, { importIssueReason: "awaiting_specimen" }),
      matched("3202", 2, { importIssueReason: "awaiting_placement" }),
    ]);

    showSample("1");
    expect(decision("3201", "isAccepted")).toBeInTheDocument();
    expect(decision("3201", "isRejected")).not.toBeInTheDocument();
    expect(decision("3201", "isDeleted")).not.toBeInTheDocument();

    showSample("2");
    expect(decision("3202", "isAccepted")).toBeInTheDocument();
    expect(decision("3202", "isRejected")).toBeInTheDocument();
    expect(decision("3202", "isDeleted")).not.toBeInTheDocument();
  });

  it("leaves a result held for its specimen undecided when the sample is sent for retest", () => {
    renderResults([
      matched("3301", 1, { importIssueReason: "awaiting_specimen" }),
      matched("3302", 1, { testName: "HIV VL" }),
    ]);

    decideSample("Retest all");
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    const submitted = JSON.parse(postResults.mock.calls[0][1]);
    expect(submitted.resultList[0].isRejected).not.toBe(true);
    expect(submitted.resultList[1].isRejected).toBe(true);
  });

  it("opens the bundle a held result arrived in when the sample's own is another", async () => {
    getFromServer.mockImplementation((url, callback) =>
      callback({ resourceType: "Bundle" }),
    );
    renderResults([
      { ...mappedQualitativeResult, deliveryReceiptId: "receipt-1" },
      { ...heldResult, deliveryReceiptId: "receipt-2" },
    ]);

    fireEvent.click(
      within(screen.getByTestId("held-analyzer-result-1004")).getByRole(
        "button",
        { name: "View bundle" },
      ),
    );

    expect(await screen.findByTestId("delivery-bundle")).toBeInTheDocument();
    expect(getFromServer.mock.calls[0][0]).toBe(
      "/rest/analyzer/deliveries/receipt-2/bundle",
    );
  });

  it("opens a held result's bundle once, from the sample, when they arrived together", () => {
    renderResults([
      { ...mappedQualitativeResult, deliveryReceiptId: "receipt-1" },
      { ...heldResult, deliveryReceiptId: "receipt-1" },
    ]);

    expect(screen.getAllByRole("button", { name: "View bundle" })).toHaveLength(
      1,
    );
  });

  it("keeps the other pages reachable from a page that holds only controls", () => {
    const loadPage = vi.fn();
    renderResults(
      [
        {
          ...mappedQualitativeResult,
          id: "9001",
          accessionNumber: "QC-1",
          isControl: true,
        },
      ],
      undefined,
      { loadPage },
      "",
      { currentPage: 2, totalPages: 3 },
    );

    fireEvent.click(document.getElementById("loadnextresults"));
    expect(loadPage).toHaveBeenCalledWith(3);
    fireEvent.click(screen.getByRole("button", { name: "Previous Page" }));
    expect(loadPage).toHaveBeenCalledWith(1);
  });

  it("keeps a held qualitative result visible and links it to the analyzer's own mapping", async () => {
    renderResults();

    expect(
      await screen.findByText("Result value not in the mapping"),
    ).toBeInTheDocument();
    expect(screen.getByText("POSITIVE")).toBeInTheDocument();
    expect(screen.getByText("QUAL_RESULT")).toBeInTheDocument();

    expect(
      screen.getByRole("link", { name: "Review analyzer mapping" }),
    ).toHaveAttribute(
      "href",
      "/analyzers/2001/mapping?returnTo=%2Fanalyzers%2F2001%2Fresults&focusTest=QUAL_RESULT&focusValue=POSITIVE",
    );

    expect(
      document.getElementById("resultList1004.isAccepted"),
    ).not.toBeInTheDocument();
    expect(
      document.getElementById("resultList1004.isRejected"),
    ).not.toBeInTheDocument();
    expect(
      document.getElementById("resultList1004.isDeleted"),
    ).not.toBeInTheDocument();
  });

  it("accepts a mapped result after a held row in the same group", async () => {
    renderResults([heldResult, mappedQualitativeResult]);

    fireEvent.click(document.getElementById("resultList1005.isAccepted"));
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    const submitted = JSON.parse(postResults.mock.calls[0][1]);
    expect(submitted.resultList[0].isAccepted).not.toBe(true);
    expect(submitted.resultList[1].isAccepted).toBe(true);
  });

  it("carries unsaved review choices to mapping and back", () => {
    const { history } = renderResults([heldResult, mappedQualitativeResult]);

    fireEvent.click(document.getElementById("resultList1005.isAccepted"));
    openDetails("1005");
    fireEvent.change(document.getElementById("resultList1005.note"), {
      target: { value: "Review before release" },
    });
    fireEvent.click(
      screen.getByRole("link", { name: "Review analyzer mapping" }),
    );

    expect(history.location.pathname).toBe("/analyzers/2001/mapping");
    expect(history.location.state.worklistDraft).toEqual({
      analyzerId: "2001",
      page: 1,
      edits: {
        1005: { isAccepted: true, note: "Review before release" },
      },
    });
    history.goBack();
    expect(history.location.state.worklistDraft.edits[1005]).toEqual({
      isAccepted: true,
      note: "Review before release",
    });
  });

  it("offers acceptance after choosing a specimen for a held mapped result", async () => {
    const result = {
      ...mappedQualitativeResult,
      importIssueReason: "awaiting_specimen",
      readOnly: false,
      sampleTypeOptions: [{ id: "40", value: "Vaginal Swab" }],
    };
    renderResults([result]);

    expect(
      screen.getByText(
        /choose a specimen or analysis, place the result on the correct order, or explain a patient mismatch/,
      ),
    ).toBeInTheDocument();
    expect(
      screen.queryByText(/Held results cannot be accepted/),
    ).not.toBeInTheDocument();

    fireEvent.change(screen.getByRole("combobox", { name: "Sample type" }), {
      target: { value: "40" },
    });
    fireEvent.click(document.getElementById("resultList1005.isAccepted"));
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    const submitted = JSON.parse(postResults.mock.calls[0][1]);
    expect(submitted.resultList[0].typeOfSampleId).toBe("40");
    expect(submitted.resultList[0].isAccepted).toBe(true);
  });

  it("explains both kinds of work when specimen and mapping holds share the page", () => {
    renderResults([
      heldResult,
      { ...mappedQualitativeResult, importIssueReason: "awaiting_specimen" },
    ]);
    expect(
      screen.getByText(
        /choose a specimen or analysis, place the result on the correct order, or explain a patient mismatch/,
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("link", { name: /Review.*mapping/i }),
    ).toBeInTheDocument();
  });

  it("explains an unmatched control and offers lot setup and retry", async () => {
    renderResults([
      {
        ...heldResult,
        testId: "301",
        isControl: true,
        importIssueReason: "qc_lot_missing",
      },
    ]);
    fireEvent.click(await screen.findByRole("button", { name: /QC Controls/ }));
    expect(
      await screen.findByText(/No matching control lot was found/),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("link", { name: "Review control lots" }),
    ).toHaveAttribute("href", "/qa/qc/control-lots");
    expect(
      screen.getByRole("link", { name: "Apply mapping to retry control" }),
    ).toHaveAttribute("href", expect.stringContaining("/mapping"));
    expect(
      screen.queryByRole("link", { name: "Review analyzer mapping" }),
    ).not.toBeInTheDocument();
  });

  it("says a value is held by a failed control in its run and opens the run", async () => {
    renderResults([
      {
        ...heldResult,
        testId: "301",
        heldRunId: 12,
        readOnly: true,
        importIssueReason: "run_qc_failed",
      },
    ]);
    expect(
      await screen.findByText(
        "QC for this test failed in this run, so the value is held and cannot be saved here. The run shows which control, blank or duplicate failed.",
      ),
    ).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Open the run" })).toHaveAttribute(
      "href",
      "/Results?run=12",
    );
  });

  it("shows a value held for a missing required control with its own reason and the run (OGC-1200 slice 8)", async () => {
    renderResults([
      {
        ...heldResult,
        testId: "301",
        heldRunId: 12,
        readOnly: true,
        importIssueReason: "run_qc_missing",
      },
    ]);
    expect(
      await screen.findByText(
        "This run lacks QC this test requires on every run, so the value is held and cannot be saved here. The run shows what is missing.",
      ),
    ).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Open the run" })).toHaveAttribute(
      "href",
      "/Results?run=12",
    );
  });

  it("explains why an off-scale control cannot be charted as an exact measurement", async () => {
    renderResults([
      {
        ...heldResult,
        isControl: true,
        importIssueReason: "qc_value_unsupported",
      },
    ]);
    fireEvent.click(await screen.findByRole("button", { name: /QC Controls/ }));
    expect(
      await screen.findByText(
        /an off-scale value cannot be treated as an exact measurement/,
      ),
    ).toBeInTheDocument();
  });

  it("explains a control held for a missing QC target and links to that test's targets", async () => {
    renderResults([
      {
        ...heldResult,
        testId: "301",
        isControl: true,
        importIssueReason: "qc_target_missing",
      },
    ]);
    fireEvent.click(await screen.findByRole("button", { name: /QC Controls/ }));

    expect(
      await screen.findByText(/no QC target to judge it against/),
    ).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Set QC target" })).toHaveAttribute(
      "href",
      "/MasterListsPage/TestCatalogEditor/301/qc-targets",
    );
    expect(
      screen.queryByRole("link", { name: "Review analyzer mapping" }),
    ).not.toBeInTheDocument();
  });

  it("explains a result for an assay this instrument's setup has off and links to turn it on or not receive it", async () => {
    renderResults([
      {
        ...heldResult,
        importIssueReason: "assay_not_enabled",
      },
    ]);

    expect(
      await screen.findByText(
        /This assay is off in the analyzer's setup, so its result was held/,
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("link", { name: "Turn the assay on" }),
    ).toHaveAttribute("href", expect.stringContaining("setup=assays"));
    expect(
      screen.getByRole("link", { name: "Review analyzer mapping" }),
    ).toHaveAttribute(
      "href",
      expect.stringContaining(`focusTest=${heldResult.rawTestCode}`),
    );
  });

  it("links the held value to its own component without changing the assay code", async () => {
    renderResults([{ ...heldResult, rawSubIdentity: "E&Ct" }]);
    const link = await screen.findByRole("link", {
      name: "Review analyzer mapping",
    });
    const query = new URL(link.href).searchParams;
    expect(query.get("focusTest")).toBe(heldResult.rawTestCode);
    expect(query.get("focusSubIdentity")).toBe("E&Ct");
    expect(
      screen.getByTestId(`held-analyzer-result-${heldResult.id}`),
    ).toHaveTextContent("QUAL_RESULT E&Ct");
  });

  it("marks the analyzer's probe and cycle readings apart from the sample's results", () => {
    const held = {
      ...heldResult,
      importIssueReason: "unknown_analyzer_test",
      deliveryReceiptId: "receipt-1",
    };
    renderResults([
      {
        ...held,
        id: "8102",
        rawTestCode: "MTB-RIF_ULTRA",
        rawSubIdentity: "IS1081-IS6110",
        rawResultValue: "POS",
        instrumentReading: true,
      },
      {
        ...held,
        id: "8101",
        rawTestCode: "MTB Trace",
        assayName: "Xpert MTB-RIF Ultra",
        rawResultValue: "NOT DETECTED",
        instrumentReading: false,
      },
      {
        ...held,
        id: "8103",
        rawTestCode: "MTB-RIF_ULTRA",
        rawSubIdentity: "IS1081-IS6110&Ct",
        rawResultValue: "27.1",
        instrumentReading: true,
      },
    ]);

    const call = screen.getByTestId("held-analyzer-result-8101");
    const probe = screen.getByTestId("held-analyzer-result-8102");
    const cycle = screen.getByTestId("held-analyzer-result-8103");
    expect(within(call).queryByText("Instrument reading")).toBeNull();
    expect(within(probe).getByText("Instrument reading")).toBeInTheDocument();
    expect(within(cycle).getByText("Instrument reading")).toBeInTheDocument();
    expect(
      call.compareDocumentPosition(probe) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
    expect(
      screen.getAllByText(
        "An instrument reading is a probe or cycle value the analyzer sends with an assay's result. It is not the patient's result.",
      ),
    ).toHaveLength(1);
  });

  it("marks no row the server did not mark as a reading", () => {
    const held = {
      ...heldResult,
      importIssueReason: "unknown_analyzer_test",
      deliveryReceiptId: "receipt-1",
    };
    renderResults([
      {
        ...held,
        id: "8201",
        rawTestCode: "MTB-RIF_ULTRA",
        rawSubIdentity: "IS1081-IS6110",
        instrumentReading: false,
      },
      {
        ...held,
        id: "8202",
        rawTestCode: "MTB Trace",
        assayName: "Xpert MTB-RIF Ultra",
        instrumentReading: false,
      },
      {
        ...held,
        id: "8203",
        rawTestCode: "HIVVL",
        rawSubIdentity: "HIV-1",
      },
    ]);

    expect(screen.queryByText("Instrument reading")).toBeNull();
    expect(screen.queryByText(/^An instrument reading is a probe/)).toBeNull();
  });

  it("marks a held reading shown beneath its test", () => {
    const failed = {
      ...heldResult,
      testId: "301",
      importIssueReason: "run_failed",
      deliveryReceiptId: "receipt-1",
    };
    renderResults([
      {
        ...failed,
        id: "8301",
        rawTestCode: "HIVVL",
        assayName: "Xpert HIV-1 Viral Load XC",
        rawResultValue: "ERROR",
      },
      {
        ...failed,
        id: "8302",
        rawTestCode: "HIVVL",
        rawSubIdentity: "HIV-1&Ct",
        componentId: "comp-1",
        componentLabel: "HIV-1 Ct",
        rawResultValue: "0.0",
        instrumentReading: true,
      },
    ]);

    const head = screen.getByTestId("held-analyzer-result-8301");
    const part = within(head).getByTestId("held-analyzer-result-8302");
    expect(within(part).getByText("Instrument reading")).toBeInTheDocument();
    expect(head.querySelectorAll(".analyzerResults__readingTag")).toHaveLength(
      1,
    );
  });

  it("marks a reading decided on its own while its assay's result is held, saying once what a reading is", () => {
    const held = {
      ...heldResult,
      importIssueReason: "unknown_analyzer_test",
      deliveryReceiptId: "receipt-1",
    };
    renderResults([
      {
        ...held,
        id: "8401",
        rawTestCode: "HIV-1_VL 2 2 2",
        assayName: "Xpert HIV-1 Viral Load XC",
        rawResultValue: "1250",
        instrumentReading: false,
      },
      {
        ...held,
        id: "8402",
        rawTestCode: "HIV-1_VL 2 2 2",
        rawSubIdentity: "HIV-1",
        rawResultValue: "POS",
        instrumentReading: true,
      },
      matched("8403", 1, {
        testId: "380",
        testName: "HIV-1 Viral Load",
        componentId: "c-dct",
        componentLabel: "HIV-1 Delta Ct",
        result: "2.1",
        testResultType: "N",
        dictionaryResultList: undefined,
        deliveryReceiptId: "receipt-1",
        instrumentReading: true,
      }),
    ]);

    expect(
      within(screen.getByTestId("result-row-8403")).getByText(
        "Instrument reading",
      ),
    ).toBeInTheDocument();
    expect(
      screen.getAllByText(
        "An instrument reading is a probe or cycle value the analyzer sends with an assay's result. It is not the patient's result.",
      ),
    ).toHaveLength(1);
  });

  it("leaves a reading shown with its assay's result as one of its parts", () => {
    renderResults([
      matched("8501", 1, {
        testId: "380",
        testName: "HIV-1 Viral Load",
        result: "1250",
        testResultType: "N",
        dictionaryResultList: undefined,
        deliveryReceiptId: "receipt-2",
      }),
      matched("8502", 1, {
        testId: "380",
        testName: "HIV-1 Viral Load",
        componentId: "c-ct",
        componentLabel: "HIV-1 Ct",
        result: "31.2",
        testResultType: "N",
        dictionaryResultList: undefined,
        deliveryReceiptId: "receipt-2",
        instrumentReading: true,
      }),
    ]);

    expect(screen.queryByTestId("result-row-8502")).toBeNull();
    expect(screen.getByTestId("result-row-8501")).toHaveTextContent("HIV-1 Ct");
    expect(screen.queryByText("Instrument reading")).toBeNull();
    expect(screen.queryByText(/^An instrument reading is a probe/)).toBeNull();
  });

  it("directs conflicting old spelling mappings to the local mapping editor", async () => {
    renderResults([
      { ...heldResult, importIssueReason: "conflicting_answer_mapping" },
    ]);
    expect(
      await screen.findByText(/conflicting local mappings/),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("link", { name: "Review analyzer mapping" }),
    ).toHaveAttribute(
      "href",
      expect.stringContaining("/analyzers/2001/mapping"),
    );
  });

  it.each([
    "reading_changed",
    "type_reading_changed",
    "arrived_under_other_revision",
  ])(
    "keeps an older %s hold recoverable through local mapping without asking for re-interpretation",
    async (reason) => {
      renderResults([{ ...heldResult, importIssueReason: reason }]);
      expect(
        await screen.findByTestId("held-analyzer-result-1004"),
      ).toBeInTheDocument();
      expect(
        screen.getByRole("link", { name: "Review analyzer mapping" }),
      ).toHaveAttribute(
        "href",
        expect.stringContaining("/analyzers/2001/mapping"),
      );
      expect(
        screen.queryByText(/now reads.*differently/),
      ).not.toBeInTheDocument();
    },
  );

  it("shows a failed run's instrument note and dismisses it as a failed run", async () => {
    postResults.mockImplementation((_endpoint, _body, callback) =>
      callback({ status: 200, json: async () => ({ analysisId: "50" }) }),
    );
    renderResults([
      {
        ...heldResult,
        testId: "301",
        rawResultValue: "ERROR",
        importIssueReason: "run_failed",
        instrumentNote: "Error 2008: pressure abort",
      },
    ]);

    expect(
      await screen.findByText(/Error 2008: pressure abort/),
    ).toBeInTheDocument();
    fireEvent.click(
      screen.getByRole("button", { name: "Dismiss as failed run" }),
    );

    expect(postResults.mock.calls[0][0]).toBe(
      "/rest/analyzer/results/1004/failed-run",
    );
    expect(
      screen.queryByRole("link", { name: "Review analyzer mapping" }),
    ).not.toBeInTheDocument();
  });

  it.each(["unknown_analyzer_result_value", "awaiting_specimen"])(
    "cancels removal of %s without sending a request or losing the row",
    async (reason) => {
      renderResults([{ ...heldResult, importIssueReason: reason }]);
      fireEvent.click(
        await screen.findByRole("button", { name: "Remove from review" }),
      );
      const dialog = await screen.findByRole("dialog", {
        name: "Remove result from review?",
      });
      expect(dialog).toHaveTextContent("QUAL_RESULT");
      expect(dialog).toHaveTextContent("POSITIVE");
      expect(dialog).toHaveTextContent("ACC654321");
      expect(dialog).toHaveTextContent("cannot be undone");
      expect(postResults).not.toHaveBeenCalled();
      fireEvent.click(within(dialog).getByRole("button", { name: "Cancel" }));
      expect(dialog.closest(".cds--modal")).not.toHaveClass("is-visible");
      expect(
        screen.getByRole("button", { name: "Remove from review" }),
      ).toBeInTheDocument();
      expect(postResults).not.toHaveBeenCalled();
    },
  );

  it("removes a held result from review", async () => {
    postResults.mockImplementation((_endpoint, _body, callback) =>
      callback({ status: 204 }),
    );
    const { addNotification } = renderResults([
      { ...heldResult, importIssueReason: "reading_changed" },
    ]);

    fireEvent.click(
      await screen.findByRole("button", { name: "Remove from review" }),
    );
    expect(postResults).not.toHaveBeenCalled();
    const dialog = await screen.findByRole("dialog", {
      name: "Remove result from review?",
    });
    fireEvent.click(within(dialog).getByRole("button", { name: /Remove$/ }));

    expect(postResults.mock.calls[0][0]).toBe(
      "/rest/analyzer/results/1004/dismiss",
    );
    await vi.waitFor(() =>
      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          kind: "success",
          message:
            "The held result is removed from review. The audit trail keeps it.",
        }),
      ),
    );
  });

  it("uses the displayed lab number in the removal confirmation", async () => {
    formatLabNumber.mockReturnValue("ACC-654-321");
    renderResults([heldResult], [heldResult], {}, "ALPHANUM");
    fireEvent.click(
      await screen.findByRole("button", { name: "Remove from review" }),
    );
    const dialog = await screen.findByRole("dialog", {
      name: "Remove result from review?",
    });
    expect(within(dialog).getByText(/ACC-654-321/)).toBeInTheDocument();
    expect(screen.getByTestId("LabNo")).toHaveTextContent("ACC-654-321");
    expect(postResults).not.toHaveBeenCalled();
  });

  it("preserves other rows' unsaved choices when removing a held result", async () => {
    const refreshResults = vi.fn();
    postResults.mockImplementation((_endpoint, _body, callback) =>
      callback({ status: 204 }),
    );
    const mapped = matched("1005", 2);
    renderResults([heldResult, mapped], [heldResult, mapped], {
      refreshResults,
    });
    showSample("2");
    fireEvent.click(document.getElementById("resultList1005.isAccepted"));
    openDetails("1005");
    fireEvent.change(document.getElementById("resultList1005.note"), {
      target: { value: "Checked with the ward" },
    });

    showSample("1");
    fireEvent.click(
      await screen.findByRole("button", { name: "Remove from review" }),
    );
    expect(postResults).not.toHaveBeenCalled();
    const dialog = await screen.findByRole("dialog", {
      name: "Remove result from review?",
    });
    fireEvent.click(within(dialog).getByRole("button", { name: /Remove$/ }));

    await vi.waitFor(() =>
      expect(refreshResults).toHaveBeenCalledWith(1, {
        1005: { isAccepted: true, note: "Checked with the ward" },
      }),
    );
  });

  it("removes a result held for placement from review", async () => {
    postResults.mockImplementation((_endpoint, _body, callback) =>
      callback({ status: 204 }),
    );
    renderResults([
      {
        ...mappedQualitativeResult,
        importIssueReason: "awaiting_placement",
        readOnly: false,
      },
    ]);

    fireEvent.click(
      await screen.findByRole("button", { name: "Remove from review" }),
    );
    expect(postResults).not.toHaveBeenCalled();
    const dialog = await screen.findByRole("dialog", {
      name: "Remove result from review?",
    });
    fireEvent.click(within(dialog).getByRole("button", { name: /Remove$/ }));

    expect(postResults.mock.calls[0][0]).toBe(
      `/rest/analyzer/results/${mappedQualitativeResult.id}/dismiss`,
    );
  });

  it("reports a dismissal that never reached the server", async () => {
    postResults.mockImplementation((_endpoint, _body, callback) =>
      callback(undefined),
    );
    const { addNotification } = renderResults([
      { ...heldResult, importIssueReason: "run_failed" },
    ]);

    fireEvent.click(
      await screen.findByRole("button", { name: "Dismiss as failed run" }),
    );

    await vi.waitFor(() =>
      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          kind: "error",
          message: "The failed run could not be dismissed",
        }),
      ),
    );
  });

  it("sends one dismissal while the first is still in flight", async () => {
    postResults.mockImplementation(() => {});
    renderResults([{ ...heldResult, importIssueReason: "run_failed" }]);

    const dismiss = await screen.findByRole("button", {
      name: "Dismiss as failed run",
    });
    fireEvent.click(dismiss);
    fireEvent.click(dismiss);

    expect(postResults).toHaveBeenCalledTimes(1);
    expect(dismiss).toBeDisabled();
  });

  it("offers no failed-run dismissal for a result held for its mapping", async () => {
    renderResults();

    await screen.findByText("Result value not in the mapping");
    expect(
      screen.queryByRole("button", { name: "Dismiss as failed run" }),
    ).not.toBeInTheDocument();
  });

  it("lets a mapped result speak for its sample when a held one comes first", () => {
    const awaiting = matched("8001", 1, {
      importIssueReason: "awaiting_placement",
    });
    const mapped = matched("8002", 1);
    const other = matched("8003", 2);

    const groups = groupBySample([awaiting, mapped, other]);

    expect(groups.map((group) => group.representative.id)).toEqual([
      "8002",
      "8003",
    ]);
    expect(groups[0].uniformState).toBe("RESOLVED");
  });

  it("lets the reading in review speak for its sample when a waiting copy comes first", () => {
    const copy = matched("8051", 1, { readOnly: true });
    const reading = matched("8052", 1);
    const held = { ...heldResult, id: "8053", sampleGroupingNumber: 1 };

    const [group] = groupBySample([copy, reading, held]);

    expect(group.representative.id).toBe("8052");
    expect(group.reviewRows.map((row) => row.id)).toEqual(["8051", "8052"]);
    expect(group.heldRows.map((row) => row.id)).toEqual(["8053"]);
  });

  it("states a placement once for the sample only when its results share it", () => {
    const [group] = groupBySample([
      matched("8101", 1),
      matched("8102", 1, {
        placement: { ...matched("8102", 1).placement, state: "NEW_SAMPLE" },
      }),
    ]);

    expect(group.uniformState).toBeNull();
  });

  it("links an unknown analyzer test to its mapping and named analyzer", () => {
    const url = buildHeldResultResolutionUrl(
      {
        ...heldResult,
        importIssueReason: "unknown_analyzer_test",
        rawResultValue: null,
      },
      "2001",
    );
    expect(url).toContain("/analyzers/2001/mapping");
    expect(url).toContain("focusTest=QUAL_RESULT");
    expect(url).not.toContain("focusValue=");
  });

  it("shows the lab-facing label for a mapped qualitative result", async () => {
    renderResults([mappedQualitativeResult]);

    expect(await screen.findByText("NOT DETECTED")).toBeInTheDocument();
    expect(screen.queryByDisplayValue("1379")).not.toBeInTheDocument();
  });

  it("shows what the instrument reported about a result, labelled as such", async () => {
    renderResults([
      {
        ...mappedQualitativeResult,
        instrumentFlags: "H",
        assayName: "Xpert HIV-1 Viral Load",
        assayVersion: "4",
        instrumentOperator: "Operator 12",
      },
    ]);

    openDetails("1005");
    const reported = await screen.findByTestId("instrument-reported-1005");
    expect(reported).toHaveTextContent("Analyzer reported");
    expect(reported).toHaveTextContent("Flag: H");
    expect(reported).toHaveTextContent(
      "Assay: Xpert HIV-1 Viral Load, version 4",
    );
    expect(reported).toHaveTextContent("Operator: Operator 12");
  });

  it("shows nothing instrument-reported when the instrument sent none of it", async () => {
    renderResults([mappedQualitativeResult]);

    expect(await screen.findByText("NOT DETECTED")).toBeInTheDocument();
    openDetails("1005");
    expect(
      screen.queryByTestId("instrument-reported-1005"),
    ).not.toBeInTheDocument();
  });

  describe("a specimen with several tests and a test with several parts", () => {
    const viralLoad = {
      id: "7001",
      analyzerId: "2001",
      accessionNumber: "ACC-VL",
      testId: "20",
      testName: "HIV-1 viral load",
      result: "1009.64",
      testResultType: "N",
      readOnly: false,
      isControl: false,
      sampleGroupingNumber: 1,
    };
    const part = (id, componentLabel, result, extra = {}) => ({
      ...viralLoad,
      id,
      componentId: "comp-" + id,
      componentLabel,
      result,
      ...extra,
    });

    it("gives each test on one specimen its own decision", async () => {
      const mtb = { ...viralLoad, id: "7101", testId: "10", testName: "MTB" };
      const rif = { ...viralLoad, id: "7102", testId: "11", testName: "RIF" };
      renderResults([mtb, rif]);

      expect(
        await screen.findByText("MTB", {
          selector: "[data-testid=sampleInfo] > span",
        }),
      ).toBeInTheDocument();
      expect(
        document.getElementById("resultList7101.isAccepted"),
      ).not.toBeNull();
      expect(
        document.getElementById("resultList7102.isAccepted"),
      ).not.toBeNull();
      expect(
        document.getElementById("resultList7102.isRejected"),
      ).not.toBeNull();
    });

    it("clearing a test's decision leaves its parts undecided with it", async () => {
      renderResults([
        { ...viralLoad, isAccepted: true },
        part("7002", "Log viral load", "3.00", { isAccepted: true }),
      ]);
      expect(decision("7001").checked).toBe(true);

      decideSample("Clear decisions");
      expect(decision("7001").checked).toBe(false);
      fireEvent.click(screen.getByRole("button", { name: "Save" }));

      const submitted = JSON.parse(postResults.mock.calls[0][1]);
      expect(
        submitted.resultList.map((row) => [row.id, row.isAccepted]),
      ).toEqual([
        ["7001", false],
        ["7002", false],
      ]);
    });

    it("shows a test's parts in its row's details, under its decision", async () => {
      renderResults([viralLoad, part("7002", "Log viral load", "3.00")]);

      // The component reads on the row itself; the details hold it in full.
      const row = screen.getByTestId("result-row-7001");
      expect(within(row).getByText("Log viral load")).toBeInTheDocument();
      expect(within(row).getByText("3.00")).toBeInTheDocument();
      openDetails("7001");
      const parts = await screen.findByTestId("result-parts-7001");
      expect(parts).toHaveTextContent("Log viral load");
      expect(parts).toHaveTextContent("3.00");
      expect(document.getElementById("resultList7002.isAccepted")).toBeNull();
      expect(document.getElementById("resultList7002.result")).toBeNull();
      expect(
        screen.queryAllByText("HIV-1 viral load", {
          selector: "[data-testid=sampleInfo] > span",
        }),
      ).toHaveLength(1);
    });

    it("OGC-1793: names the part that heads a test whose main reading is held", async () => {
      const heldReading = {
        ...viralLoad,
        id: "7010",
        testId: undefined,
        testName: "HIV-1_VL 2 2 2",
        rawTestCode: "HIV-1_VL 2 2 2",
        rawResultValue: "144.66",
        units: "copies/mL",
        importIssueReason: "test_mapping_not_ready",
        readOnly: true,
      };
      renderResults([
        heldReading,
        part("7011", "HIV-1 RNA (log10 copies/mL)", "2.16", {
          testName: "HIV-1_VL 2 2 2",
          units: "copies/mL",
        }),
        part("7012", "HIV-1 Ct", "36.1", { testName: "HIV-1_VL 2 2 2" }),
      ]);

      const row = await screen.findByTestId("result-row-7011");
      expect(
        within(row).getByText("HIV-1 RNA (log10 copies/mL)", {
          selector: "[data-testid=sampleInfo] > span",
        }),
      ).toBeInTheDocument();
      expect(within(row).getByText("HIV-1 Ct")).toBeInTheDocument();
    });

    it("names no part on a test's row that its main reading heads", async () => {
      renderResults([viralLoad, part("7002", "Log viral load", "3.00")]);

      const row = await screen.findByTestId("result-row-7001");
      expect(
        within(row).queryByText("Log viral load", {
          selector: "[data-testid=sampleInfo] > span",
        }),
      ).not.toBeInTheDocument();
    });

    it("keeps a held part beneath its test, marked as held", async () => {
      renderResults([
        viralLoad,
        part("7003", "Call", "NOT DETECTED", {
          importIssueReason: "result_mapping_not_ready",
          readOnly: true,
        }),
      ]);

      openDetails("7001");
      const parts = await screen.findByTestId("result-parts-7001");
      expect(within(parts).getByText("Call")).toBeInTheDocument();
      expect(within(parts).getByText("Held")).toBeInTheDocument();
    });

    it("lets the reviewer open the mapping a held part waits for", async () => {
      renderResults([
        viralLoad,
        part("7004", "Call", "NOT DETECTED", {
          importIssueReason: "unknown_analyzer_result_value",
          rawTestCode: "HIVVL",
          rawResultValue: "NOT DETECTED",
          sourceProfileId: "genexpert-astm",
          sourceProfileRevision: 3,
          readOnly: true,
        }),
      ]);

      openDetails("7001");
      const parts = await screen.findByTestId("result-parts-7001");
      expect(
        within(parts).getByRole("link", { name: "Review analyzer mapping" }),
      ).toBeInTheDocument();
    });

    it("lets the reviewer dismiss a part held as a failed run", async () => {
      postResults.mockImplementation(() => {});
      renderResults([
        viralLoad,
        part("7005", "Log viral load", "ERROR", {
          importIssueReason: "run_failed",
          readOnly: true,
        }),
      ]);

      openDetails("7001");
      const parts = await screen.findByTestId("result-parts-7001");
      fireEvent.click(
        within(parts).getByRole("button", { name: "Dismiss as failed run" }),
      );
      expect(postResults.mock.calls[0][0]).toBe(
        "/rest/analyzer/results/7005/failed-run",
      );
    });
  });

  it("submits the result selected for acceptance", async () => {
    renderResults([mappedQualitativeResult]);

    const resultRow = await screen.findByTestId("result-row-1005");
    expect(resultRow).toHaveTextContent("MTB-RIF");
    expect(resultRow).toHaveTextContent("NOT DETECTED");
    fireEvent.click(within(resultRow).getByRole("radio", { name: "Accept" }));
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    expect(postResults).toHaveBeenCalledTimes(1);
    const submittedResults = JSON.parse(postResults.mock.calls[0][1]);
    expect(submittedResults.resultList[0].isAccepted).toBe(true);
  });

  it("submits the note typed on a result that carried none", async () => {
    renderResults([mappedQualitativeResult]);

    const resultRow = await screen.findByTestId("result-row-1005");
    fireEvent.click(within(resultRow).getByRole("radio", { name: "Accept" }));
    openDetails("1005");
    fireEvent.change(document.getElementById("resultList1005.note"), {
      target: { value: "Instrument keyed a different patient ID" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    const submittedResults = JSON.parse(postResults.mock.calls[0][1]);
    expect(submittedResults.resultList[0].note).toBe(
      "Instrument keyed a different patient ID",
    );
  });

  it("OGC-1417: a retyped value the server refuses as critical is acknowledged and the batch sent again", async () => {
    const glucose = {
      id: "1001",
      analyzerId: "2001",
      accessionNumber: "ACC123456",
      testName: "Glucose",
      result: "5.6",
      testResultType: "N",
      readOnly: false,
      isControl: false,
      sampleGroupingNumber: 1,
    };
    const refusal = {
      code: "ACKNOWLEDGEMENT_REQUIRED",
      customCriticalMessage: "",
      acknowledgementRequired: [
        {
          kind: "CRITICAL",
          value: "25",
          testName: "Glucose",
          accessionNumber: "ACC123456",
          rowId: "1001",
        },
      ],
    };
    const answers = [
      { status: 422, json: () => Promise.resolve(refusal) },
      { status: 200, text: () => Promise.resolve("") },
    ];
    postResults.mockImplementation((url, body, callback) =>
      callback(answers.shift()),
    );
    renderResults([glucose]);

    const resultRow = await screen.findByTestId("result-row-1001");
    expect(resultRow).toHaveTextContent("Glucose");
    expect(within(resultRow).getByText("5.6")).toBeInTheDocument();
    fireEvent.click(
      within(resultRow).getByRole("button", {
        name: "Edit the result for Glucose",
      }),
    );
    fireEvent.change(within(resultRow).getByDisplayValue("5.6"), {
      target: { value: "25" },
    });
    fireEvent.click(within(resultRow).getByRole("radio", { name: "Accept" }));
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    expect(
      await screen.findByTestId("result-alert-critical-message"),
    ).toHaveTextContent(
      messages["label.results.alert.critical.defaultMessage"],
    );
    fireEvent.click(
      screen.getByText("Acknowledge and save", { selector: "button" }),
    );

    expect(postResults).toHaveBeenCalledTimes(2);
    const resent = JSON.parse(postResults.mock.calls[1][1]);
    expect(resent.resultList[0].result).toBe("25");
    expect(resent.resultList[0].criticalAcknowledged).toBe(true);
  });
});

it("keeps identical readings distinguishable by assay and component in setup evidence", () => {
  const readings = [
    ["", "NEGATIVE"],
    ["E", "NEG"],
    ["E&Ct", "0.0"],
    ["E&EndPt", "2.0"],
    ["N2", "NEG"],
    ["N2&Ct", "0.0"],
    ["N2&EndPt", "-5.0"],
  ];
  renderResults(
    readings.map(([rawSubIdentity, rawResultValue], i) => ({
      ...heldResult,
      id: String(8300 + i),
      importIssueReason: "setup_capture",
      rawTestCode: "SARSCOV2",
      testName: "SARSCOV2",
      rawSubIdentity,
      rawResultValue,
    })),
  );
  const section = within(screen.getByTestId("analyzer-setup-evidence"));
  fireEvent.click(
    section.getByRole("button", { name: "Retained setup samples (7)" }),
  );
  for (const [component, value] of readings) {
    const code = component ? `SARSCOV2 ${component}` : "SARSCOV2";
    const row = section.getByRole("cell", { name: code }).closest("tr");
    expect(within(row).getByText(value)).toBeVisible();
  }
});

it("separates retained setup evidence from actionable clinical results", () => {
  renderResults([
    {
      ...heldResult,
      importIssueReason: "setup_capture",
      instrumentSampleFlags: "Sample warning",
      instrumentFlags: "H",
      assayName: "Viral load assay",
      assayVersion: "3",
      instrumentOperator: "Operator 17",
    },
  ]);
  expect(
    screen.queryByText(/analyzer results? need attention/),
  ).not.toBeInTheDocument();
  const section = screen.getByTestId("analyzer-setup-evidence");
  fireEvent.click(
    within(section).getByRole("button", { name: "Retained setup samples (1)" }),
  );
  expect(within(section).getByText("POSITIVE")).toBeVisible();
  expect(
    within(section).getByTestId("InstrumentSampleFlags"),
  ).toHaveTextContent("Sample warning");
  const metadata = within(section).getByTestId(
    `instrument-reported-${heldResult.id}`,
  );
  expect(metadata).toHaveTextContent("Flag: H");
  expect(metadata).toHaveTextContent("Assay: Viral load assay, version 3");
  expect(metadata).toHaveTextContent("Operator: Operator 17");
  expect(within(section).queryByRole("checkbox")).not.toBeInTheDocument();
  expect(screen.queryByTestId("Save-btn")).not.toBeInTheDocument();
  expect(
    screen.queryByText("There are no records to display"),
  ).not.toBeInTheDocument();
});
