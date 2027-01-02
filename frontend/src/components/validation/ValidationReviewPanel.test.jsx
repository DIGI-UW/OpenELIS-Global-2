/**
 * OGC-1028 (Validation v4 slice V2) — the per-row review panel: read-only
 * summary with Method/Analyzer split, "Before releasing, check:" echo,
 * components in display order, dual-axis note, per-row release and modify.
 */
import React from "react";
import { vi } from "vitest";
import {
  act,
  cleanup,
  fireEvent,
  render,
  screen,
} from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import messages from "../../languages/en.json";
import ValidationReviewPanel from "./ValidationReviewPanel";

vi.mock("../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServerJsonResponse: vi.fn(),
  };
});

vi.mock("../esignature/ESignatureButton", () => ({
  default: ({
    children,
    onSign,
    disabled,
    ariaDescribedBy,
    meaning,
    recordType,
    recordId,
  }) => (
    <button
      type="button"
      disabled={disabled}
      aria-describedby={ariaDescribedBy}
      data-meaning={meaning}
      data-record-type={recordType}
      data-record-id={recordId}
      onClick={() => onSign && onSign(globalThis.__nextSignature)}
    >
      {children}
    </button>
  ),
  SignatureMeaning: {
    VALIDATED_AND_RELEASED: "VALIDATED_AND_RELEASED",
    REVIEWED: "REVIEWED",
  },
}));

vi.mock("../common/textMacro/TextMacroService", () => ({
  getTextMacros: vi.fn(),
}));

vi.mock("../nonconform/common/InlineNceForm", () => ({
  default: ({ onSubmitSuccess, onClose, resultRow }) => (
    <div data-testid="mock-nce-form">
      <span data-testid="mock-nce-specimen">{resultRow?.sampleItemId}</span>
      <button
        type="button"
        data-testid="mock-nce-submit"
        onClick={() => {
          onSubmitSuccess && onSubmitSuccess("NCE-2026-0007");
          onClose && onClose();
        }}
      >
        file nce
      </button>
    </div>
  ),
}));

import {
  getFromOpenElisServer,
  postToOpenElisServerJsonResponse,
} from "../utils/Utils";
import { getTextMacros } from "../common/textMacro/TextMacroService";
import userEvent from "@testing-library/user-event";

const row = (overrides = {}) => ({
  id: 0,
  analysisId: "100",
  accessionNumber: "ACC0",
  testName: "Lead(Serum)",
  normalRange: "10 - 20",
  normal: true,
  qcStatus: "PASS",
  result: "15",
  resultType: "N",
  units: "mg/dL (mass)",
  methodName: "ICP-MS",
  analyzerName: "Leonardo",
  enteredBy: "Tech One",
  enteredDate: "01/06/2025 10:00",
  criticalRange: "< 2 or > 40",
  analysisNotes: [],
  nceOpen: false,
  modified: false,
  ackPending: false,
  nonconforming: false,
  critical: false,
  ...overrides,
});

const renderPanel = (data, props = {}) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <MemoryRouter>
        <ValidationReviewPanel
          data={data}
          rows={props.rows || [data]}
          configurationProperties={props.configurationProperties || {}}
          qcAck={props.qcAck || { required: false, satisfied: true }}
          onActionDone={props.onActionDone || vi.fn()}
          onStale={props.onStale}
          onQcHold={props.onQcHold}
        />
      </MemoryRouter>
    </IntlProvider>,
  );

const lastPost = () =>
  postToOpenElisServerJsonResponse.mock.calls[
    postToOpenElisServerJsonResponse.mock.calls.length - 1
  ];

describe("ValidationReviewPanel (OGC-1028)", () => {
  beforeEach(() => {
    postToOpenElisServerJsonResponse.mockReset();
    window.localStorage.clear();
  });

  it("keeps a scientific-notation result on one line", () => {
    renderPanel(row({ result: "1.5 x 10^4" }));

    const value = screen.getByTestId("review-result-value");
    expect(value).toHaveTextContent("1.5 x 10^4");
    expect(value.style.whiteSpace).toBe("nowrap");
  });

  it("leads with a read-only summary: Method and Analyzer as two fields, entered by/when, ranges, QC", () => {
    renderPanel(row());

    expect(screen.getByTestId("review-method")).toHaveTextContent("ICP-MS");
    expect(screen.getByTestId("review-analyzer")).toHaveTextContent("Leonardo");
    expect(screen.getByTestId("review-entered-by")).toHaveTextContent(
      "Tech One",
    );
    expect(screen.getByTestId("review-entered-date")).toHaveTextContent(
      "01/06/2025 10:00",
    );
    expect(screen.getByTestId("review-critical-range")).toHaveTextContent(
      "< 2 or > 40",
    );
    expect(screen.getByTestId("review-result")).toHaveTextContent("15");
    expect(screen.getByTestId("review-result")).toHaveTextContent("mg/dL");
    expect(screen.getByTestId("flag-NORMAL")).toBeInTheDocument();
    expect(screen.getByTestId("review-qc")).toHaveTextContent("QC passed");
    expect(screen.queryByTestId("review-before-release")).toBeNull();
  });

  it("shows a QC verdict only when one exists; a patient result has no QC line at all (OGC-1226 FR-10)", () => {
    renderPanel(row({ qcStatus: "UNKNOWN" }));
    expect(screen.queryByTestId("review-qc")).toBeNull();
    expect(screen.queryByText(/QC not evaluated/)).toBeNull();

    cleanup();
    renderPanel(row({ qcStatus: "FAIL" }));
    expect(screen.getByTestId("review-qc")).toHaveTextContent("QC failed");
  });

  // OGC-1200 FR-G3: the run's verdict and what it recorded about the test.
  const runQc = (overrides = {}) => ({
    runId: 12,
    runLabel: "RUN-12",
    verdict: "FAIL",
    decision: "ACCEPT_DESPITE",
    reason: "Checked against a second run",
    nceNumber: "NCE-2026-00041",
    controls: [
      {
        id: "c1",
        level: "NORMAL",
        lotNumber: "LOT-N",
        observed: "120",
        expected: "100 ± 5",
        verdict: "FAIL",
        verdictSource: "COMPUTED",
        operator: "Ama Kila",
        recordedAt: null,
      },
    ],
    ...overrides,
  });

  const openQcSection = () =>
    fireEvent.click(
      screen
        .getByTestId("ref-section-qc")
        .querySelector(".unifiedRefSectionHeader"),
    );

  it("reads a result's QC from the run it came from: the run, the decision and each control", () => {
    const consoleError = vi.spyOn(console, "error");
    renderPanel(row({ qcStatus: "FAIL", runQc: runQc() }));

    expect(screen.getByTestId("review-qc")).toHaveTextContent("QC failed");
    expect(screen.getByTestId("ref-section-qc")).toHaveTextContent(
      "QC failed · RUN-12",
    );
    openQcSection();
    expect(screen.getByTestId("run-qc-provenance-run")).toHaveTextContent(
      "RUN-12",
    );
    expect(screen.getByTestId("run-qc-provenance-run")).toHaveAttribute(
      "href",
      "/Results?run=12",
    );
    expect(screen.getByTestId("run-qc-provenance-verdict")).toHaveTextContent(
      "Fail",
    );
    expect(screen.getByTestId("run-qc-provenance-decision")).toHaveTextContent(
      "Accept despite QC failure · Reason: Checked against a second run · Non-conformity NCE-2026-00041",
    );
    expect(
      screen.getByTestId("run-qc-provenance-control-c1"),
    ).toHaveTextContent(
      "Fail NORMAL · LOT-N · 120 against 100 ± 5 · Judged against the QC target · Ama Kila",
    );
    expect(
      screen.getByText("No reagent lot is recorded on this run."),
    ).toBeInTheDocument();
    expect(
      screen.queryByText(
        "Reagent and control lots for this analysis are reviewed on the Results Entry page.",
      ),
    ).toBeNull();
    expect(
      consoleError.mock.calls.filter((call) =>
        String(call[0]).includes("validateDOMNesting"),
      ),
    ).toEqual([]);
    consoleError.mockRestore();
  });

  it("names the run with no QC line when the run recorded no control for the test", () => {
    renderPanel(
      row({
        qcStatus: "UNKNOWN",
        runQc: runQc({
          verdict: "NOT_REQUIRED",
          decision: null,
          reason: null,
          nceNumber: null,
          controls: [],
        }),
      }),
    );

    expect(screen.queryByTestId("review-qc")).toBeNull();
    expect(screen.getByTestId("ref-section-qc")).toHaveTextContent("RUN-12");
    openQcSection();
    expect(screen.getByTestId("run-qc-provenance-verdict")).toHaveTextContent(
      "Not required",
    );
    expect(screen.queryByTestId("run-qc-provenance-decision")).toBeNull();
  });

  it("points a result from no run to Results Entry for its lots", () => {
    renderPanel(row({ qcStatus: "UNKNOWN" }));
    openQcSection();
    expect(screen.queryByTestId("run-qc-provenance")).toBeNull();
    expect(
      screen.getByText(
        "Reagent and control lots for this analysis are reviewed on the Results Entry page.",
      ),
    ).toBeInTheDocument();
  });

  it("a missing method or analyzer reads 'Not recorded' instead of blank", () => {
    renderPanel(row({ methodName: null, analyzerName: "" }));
    expect(screen.getByTestId("review-method")).toHaveTextContent(
      "Not recorded",
    );
    expect(screen.getByTestId("review-analyzer")).toHaveTextContent(
      "Not recorded",
    );
  });

  it("echoes the row's signals under 'Before releasing, check:'", () => {
    renderPanel(row({ nceOpen: true, modified: true, normal: false }));
    const checklist = screen.getByTestId("review-before-release");
    expect(checklist).toHaveTextContent("Before releasing, check:");
    expect(checklist).toHaveTextContent("NCE open");
    expect(checklist).toHaveTextContent("Modified");
    expect(screen.getByTestId("flag-ABNORMAL")).toBeInTheDocument();
  });

  it("lists a multi-component analysis in display order, primary first", () => {
    const primary = row({ id: 0 });
    const ctE = row({
      id: 1,
      componentLabel: "Ct E",
      componentDisplayOrder: 2,
      result: "31.2",
    });
    const ctN2 = row({
      id: 2,
      componentLabel: "Ct N2",
      componentDisplayOrder: 1,
      result: "28.7",
    });
    renderPanel(primary, {
      rows: [ctE, primary, ctN2, row({ id: 9, analysisId: "200" })],
    });

    const table = screen.getByTestId("review-components");
    const labels = Array.from(
      table.querySelectorAll("tbody tr td:first-child"),
    ).map((cell) => cell.textContent);
    expect(labels).toEqual(["Primary", "Ct N2", "Ct E"]);
    expect(screen.getByTestId("review-component-2")).toHaveTextContent("28.7");
  });

  it("a single-component row has no components table", () => {
    renderPanel(row());
    expect(screen.queryByTestId("review-components")).toBeNull();
  });

  it("a release note defaults to 'Send with result' so it prints on the patient report; Internal is an opt-out", () => {
    renderPanel(row());
    expect(screen.getByLabelText("Send with result")).toBeChecked();
    expect(
      screen.getByTestId("review-note-external-warning"),
    ).toHaveTextContent("This note will appear on the patient report.");

    fireEvent.click(screen.getByLabelText("Internal"));

    expect(screen.getByLabelText("Internal")).toBeChecked();
    expect(screen.queryByTestId("review-note-external-warning")).toBeNull();
  });

  it("Modify starts from the value as entered, not as rounded for display (OGC-1544)", () => {
    renderPanel(row({ result: "0.9", displayResult: "1" }));
    fireEvent.click(screen.getByTestId("review-modify"));
    expect(screen.getByDisplayValue("0.9")).toBeInTheDocument();

    fireEvent.click(screen.getByTestId("review-cancel-modification"));
    fireEvent.click(screen.getByTestId("review-modify"));
    expect(screen.getByDisplayValue("0.9")).toBeInTheDocument();
  });

  it("release submits the full clinical value while showing its reporting value", () => {
    renderPanel(
      row({ result: "1.176", displayResult: "1", resultFlag: "CRITICAL" }),
    );
    expect(screen.getByTestId("review-result-value")).toHaveTextContent("1");
    expect(
      screen.getByText("Value used for clinical decisions: 1.176"),
    ).toBeInTheDocument();
    fireEvent.click(screen.getByText("Validate & release"));
    const [, body] = lastPost();
    expect(JSON.parse(body).result).toBe("1.176");
  });

  it("a viral load shown as its count starts Modify from that count (OGC-1544)", () => {
    renderPanel(
      row({
        result: "1234 (3.09)",
        displayResult: "1234",
        displayResultAsLog: true,
      }),
    );
    fireEvent.click(screen.getByTestId("review-modify"));
    expect(screen.getByDisplayValue("1234")).toBeInTheDocument();
  });

  it("a modification reason defaults to Internal unless the validator chose a visibility", () => {
    renderPanel(row());
    fireEvent.click(screen.getByTestId("review-modify"));
    expect(screen.getByLabelText("Internal")).toBeChecked();

    fireEvent.click(screen.getByTestId("review-cancel-modification"));
    expect(screen.getByLabelText("Send with result")).toBeChecked();

    fireEvent.click(screen.getByLabelText("Internal"));
    fireEvent.click(screen.getByTestId("review-modify"));
    expect(screen.getByLabelText("Internal")).toBeChecked();
    fireEvent.click(screen.getByTestId("review-cancel-modification"));
    expect(screen.getByLabelText("Internal")).toBeChecked();
  });

  it("Validate & release posts the row with the Validation note context; the note is external by default", () => {
    const onActionDone = vi.fn();
    renderPanel(row(), { onActionDone });

    fireEvent.change(screen.getByLabelText("Validation note"), {
      target: { value: "Reviewed against previous" },
    });
    fireEvent.click(screen.getByText("Validate & release"));

    const [url, body, callback] = lastPost();
    expect(url).toBe("/rest/AccessionValidation/analysis/100/release");
    const payload = JSON.parse(body);
    expect(payload.noteContext).toBe("VALIDATION");
    expect(payload.noteVisibility).toBe("E");
    expect(payload.note).toBe("Reviewed against previous");
    expect(payload.analysisId).toBe("100");

    callback({ outcome: "released", analysisId: "100" });
    expect(onActionDone).toHaveBeenCalledWith("released", expect.anything());
  });

  it("the composer publishes the note, its visibility and the Validation context to the row for the batch release", () => {
    const onNoteChange = vi.fn();
    render(
      <IntlProvider locale="en" messages={messages}>
        <ValidationReviewPanel
          data={row()}
          rows={[row()]}
          configurationProperties={{}}
          qcAck={{ required: false, satisfied: true }}
          onActionDone={vi.fn()}
          onNoteChange={onNoteChange}
        />
      </IntlProvider>,
    );

    fireEvent.change(screen.getByLabelText("Validation note"), {
      target: { value: "For the batch too" },
    });
    expect(onNoteChange).toHaveBeenLastCalledWith(0, "For the batch too", "E");

    fireEvent.click(screen.getByLabelText("Internal"));
    expect(onNoteChange).toHaveBeenLastCalledWith(0, "For the batch too", "I");
  });

  it("re-expanding a row shows the note it already carries", () => {
    renderPanel(row({ note: "Kept across collapse", noteVisibility: "I" }));
    expect(screen.getByLabelText("Validation note")).toHaveValue(
      "Kept across collapse",
    );
    expect(screen.getByLabelText("Internal")).toBeChecked();
  });

  it("a note already carried by the row is kept when releasing from the panel", () => {
    renderPanel(row({ note: "Typed in the row" }));

    fireEvent.click(screen.getByText("Validate & release"));
    expect(JSON.parse(lastPost()[1]).note).toBe("Typed in the row");
    lastPost()[2]({ error: "generic" });

    fireEvent.change(screen.getByLabelText("Validation note"), {
      target: { value: "And in the panel" },
    });
    fireEvent.click(screen.getByText("Validate & release"));
    expect(JSON.parse(lastPost()[1]).note).toBe(
      "Typed in the row\nAnd in the panel",
    );
  });

  it("a stale row surfaces the server's 409 as a reload hint", () => {
    const onActionDone = vi.fn();
    renderPanel(row(), { onActionDone });

    fireEvent.click(screen.getByText("Validate & release"));
    lastPost()[2]({ error: "notAwaitingValidation", status: 409 });

    expect(screen.getByTestId("review-error")).toHaveTextContent(
      "This result changed since the page loaded",
    );
    expect(onActionDone).not.toHaveBeenCalled();
  });

  it.each([
    [
      "FINAL_CASE_LOCKED",
      "This test belongs to a microbiology case whose final report has been released. Amend the case to change it.",
    ],
    [
      "TERMINAL_CASE_LOCKED",
      "This test belongs to a microbiology case that was cancelled or rejected, so it cannot be changed.",
    ],
  ])(
    "a release refused for a %s microbiology case says why",
    (reason, sentence) => {
      renderPanel(row());

      fireEvent.click(screen.getByText("Validate & release"));
      lastPost()[2]({
        status: 409,
        error: "MICROBIOLOGY_CASE_LOCKED",
        message: reason,
      });

      expect(screen.getByTestId("review-error")).toHaveTextContent(sentence);
    },
  );

  it("unacknowledged failed QC blocks per-row release and says why", () => {
    renderPanel(row(), { qcAck: { required: true, satisfied: false } });
    expect(screen.getByText("Validate & release")).toBeDisabled();
    expect(screen.getByTestId("review-qc-ack-hint")).toHaveTextContent(
      "Acknowledge the failed QC below before releasing.",
    );
  });

  it("failed QC of another lab number on the page does not hold this row's release", () => {
    renderPanel(row(), {
      qcAck: { required: true, satisfied: false, labNumbers: ["ACC9"] },
    });
    expect(screen.getByText("Validate & release")).toBeEnabled();
    expect(screen.queryByTestId("review-qc-ack-hint")).toBeNull();
  });

  it("failed QC of this row's own lab number holds its release", () => {
    renderPanel(row(), {
      qcAck: { required: true, satisfied: false, labNumbers: ["ACC9", "ACC0"] },
    });
    expect(screen.getByText("Validate & release")).toBeDisabled();
    expect(screen.getByTestId("review-qc-ack-hint")).toBeInTheDocument();
  });

  it("a result a failed control holds cannot be released while the lab blocks on QC", () => {
    renderPanel(row({ qcHold: true }), {
      configurationProperties: { QC_FAIL_BLOCKS_VALIDATION: "true" },
    });
    expect(screen.getByText("Validate & release")).toBeDisabled();
    expect(screen.getByTestId("review-qc-hold-hint")).toHaveTextContent(
      "Release blocked: failed quality control holds this result, through an open non-conformity or a failed control, blank or duplicate in the run it came from.",
    );
    expect(screen.getByText("Validate & release")).toHaveAttribute(
      "aria-describedby",
      screen.getByTestId("review-qc-hold-hint").id,
    );
  });

  it("a held result that also waits on a QC acknowledgment names both hints", () => {
    renderPanel(row({ qcHold: true }), {
      configurationProperties: { QC_FAIL_BLOCKS_VALIDATION: "true" },
      qcAck: { required: true, satisfied: false },
    });
    expect(screen.getByText("Validate & release")).toHaveAttribute(
      "aria-describedby",
      `${screen.getByTestId("review-qc-ack-hint").id} ${screen.getByTestId("review-qc-hold-hint").id}`,
    );
  });

  it("a release the server refuses for a QC hold goes to the page, not to a success", () => {
    const onActionDone = vi.fn();
    const onQcHold = vi.fn();
    renderPanel(row(), { onActionDone, onQcHold });

    fireEvent.click(screen.getByText("Validate & release"));
    lastPost()[2]({ error: "qcHold", status: 409 });

    expect(onQcHold).toHaveBeenCalledTimes(1);
    expect(onActionDone).not.toHaveBeenCalled();
  });

  it("a warn-only lab can still release a held result", () => {
    renderPanel(row({ qcHold: true }), {
      configurationProperties: { QC_FAIL_BLOCKS_VALIDATION: "false" },
    });
    expect(screen.getByText("Validate & release")).toBeEnabled();
    expect(screen.queryByTestId("review-qc-hold-hint")).toBeNull();
  });

  // OGC-1200 FR-C4: a run's failed control holds its results whatever the site says.
  it("a result its run holds on a failed control cannot be released, even in a warn-only lab", () => {
    renderPanel(row({ qcHold: true, qcHoldBlocksRelease: true }), {
      configurationProperties: { QC_FAIL_BLOCKS_VALIDATION: "false" },
    });
    expect(screen.getByText("Validate & release")).toBeDisabled();
    expect(screen.getByTestId("review-qc-hold-hint")).toHaveTextContent(
      "Release blocked: failed quality control holds this result",
    );
  });

  it("Modify needs a reason when the lab requires one, then posts the new value as a modification", () => {
    renderPanel(row(), {
      configurationProperties: { notesRequiredForModifyResults: "true" },
    });

    fireEvent.click(screen.getByTestId("review-modify"));
    const save = screen.getByTestId("review-save-modification");
    expect(save).toBeDisabled();
    expect(screen.queryByText("Validate & release")).toBeNull();

    fireEvent.change(screen.getByLabelText("New result"), {
      target: { value: "16" },
    });
    expect(save).toBeDisabled();

    fireEvent.change(screen.getByLabelText("Reason for modification"), {
      target: { value: "Transcription error" },
    });
    expect(save).not.toBeDisabled();
    fireEvent.click(save);

    const [url, body] = lastPost();
    expect(url).toBe("/rest/AccessionValidation/analysis/100/modify");
    const payload = JSON.parse(body);
    expect(payload.result).toBe("16");
    expect(payload.note).toBe("Transcription error");
    expect(payload.noteContext).toBe("MODIFICATION");
    expect(payload.noteVisibility).toBe("I");
  });

  it("OGC-1417: a correction the server refuses as critical is acknowledged in the modal and sent again", () => {
    const onActionDone = vi.fn();
    const answers = [
      {
        status: 422,
        code: "ACKNOWLEDGEMENT_REQUIRED",
        customCriticalMessage: "Call the clinician now",
        acknowledgementRequired: [
          {
            kind: "CRITICAL",
            value: "75",
            testName: "Lead(Serum)",
            analysisId: "100",
          },
        ],
      },
      { analysisId: "100", outcome: "modified" },
    ];
    postToOpenElisServerJsonResponse.mockImplementation((url, body, callback) =>
      callback(answers.shift()),
    );
    renderPanel(row(), {
      configurationProperties: { notesRequiredForModifyResults: "false" },
      onActionDone,
    });

    fireEvent.click(screen.getByTestId("review-modify"));
    fireEvent.change(screen.getByLabelText("New result"), {
      target: { value: "75" },
    });
    fireEvent.click(screen.getByTestId("review-save-modification"));

    expect(
      screen.getByTestId("result-alert-critical-message"),
    ).toHaveTextContent("Call the clinician now");
    expect(onActionDone).not.toHaveBeenCalled();
    fireEvent.click(
      screen.getByText("Acknowledge and save", { selector: "button" }),
    );

    const [url, body] = lastPost();
    expect(url).toBe("/rest/AccessionValidation/analysis/100/modify");
    expect(JSON.parse(body).criticalAcknowledged).toBe(true);
    expect(JSON.parse(body).result).toBe("75");
    expect(onActionDone).toHaveBeenCalledWith("modified", expect.anything());
  });

  // OGC-1458 review: the server's choices start with a blank ("0", ""); the list
  // offers one empty choice, not two.
  it("a select-list Modify offers one empty choice and the options", () => {
    renderPanel(
      row({
        resultType: "D",
        dictionaryResults: [
          { id: "0", value: "" },
          { id: "1959", value: "2" },
          { id: "1958", value: "1" },
        ],
      }),
    );
    fireEvent.click(screen.getByTestId("review-modify"));

    const options = Array.from(
      screen.getByLabelText("New result").querySelectorAll("option"),
    ).map((option) => option.textContent);
    expect(options).toEqual(["", "2", "1"]);
  });

  it("multi-select results are not edited here — the panel points to Results Entry", () => {
    renderPanel(row({ resultType: "M", multiSelectResultValues: "{}" }));
    fireEvent.click(screen.getByTestId("review-modify"));
    expect(screen.getByTestId("review-modify-editor")).toHaveTextContent(
      "edited on the Results Entry page",
    );
    expect(screen.getByTestId("review-save-modification")).toBeDisabled();
  });

  it("refer hands off to Results Entry for this accession", () => {
    renderPanel(row());
    expect(screen.getByTestId("review-refer")).toHaveAttribute(
      "href",
      "/Results?accessionNumber=ACC0",
    );
  });

  it("Send for retest needs a note when the lab requires one, then posts the retest with an internal note (OGC-1030)", () => {
    renderPanel(row(), {
      configurationProperties: { RETEST_NOTE_REQUIRED: "true" },
    });

    fireEvent.click(screen.getByTestId("review-retest"));
    const confirm = screen.getByTestId("review-confirm-retest");
    expect(confirm).toBeDisabled();
    expect(screen.getByTestId("review-retest-hint")).toBeInTheDocument();
    expect(screen.getByLabelText("Internal")).toBeChecked();

    fireEvent.change(screen.getByLabelText("Note for the bench"), {
      target: { value: "Repeat with a fresh dilution" },
    });
    expect(confirm).not.toBeDisabled();
    fireEvent.click(confirm);

    const [url, body] = lastPost();
    expect(url).toBe("/rest/AccessionValidation/analysis/100/retest");
    const payload = JSON.parse(body);
    expect(payload.note).toBe("Repeat with a fresh dilution");
    expect(payload.noteVisibility).toBe("I");
    expect(payload.noteContext).toBe("VALIDATION");
  });

  it("Reject is hidden when rejection is turned off, and files the NCE first when it is on (OGC-1030)", () => {
    renderPanel(row());
    expect(screen.queryByTestId("review-reject")).toBeNull();
    expect(screen.getByTestId("review-reject-disabled")).toBeInTheDocument();
  });

  it("Reject opens the inline NCE form and posts the rejection with the NCE number (OGC-1030)", () => {
    renderPanel(row({ sampleItemId: "77" }), {
      configurationProperties: { allowResultRejection: "true" },
    });

    fireEvent.click(screen.getByTestId("review-reject"));
    expect(screen.getByTestId("mock-nce-form")).toBeInTheDocument();
    expect(screen.getByTestId("mock-nce-specimen")).toHaveTextContent("77");
    expect(screen.queryByText("Validate & release")).toBeNull();

    fireEvent.click(screen.getByTestId("mock-nce-submit"));

    const [url, body] = lastPost();
    expect(url).toBe("/rest/AccessionValidation/analysis/100/reject");
    const payload = JSON.parse(body);
    expect(payload.nceNumber).toBe("NCE-2026-0007");
    expect(payload.noteContext).toBe("VALIDATION");
  });

  it("a stale 409 is handed to the page instead of shown inline (OGC-1030)", () => {
    const onStale = vi.fn();
    renderPanel(row({ analysisLastupdated: "1700000000000" }), { onStale });

    fireEvent.click(screen.getByText("Validate & release"));
    expect(JSON.parse(lastPost()[1]).analysisLastupdated).toBe("1700000000000");
    lastPost()[2]({ error: "stale", modifiedBy: "Val Two", modifiedAt: "x" });

    expect(onStale).toHaveBeenCalledWith(
      expect.objectContaining({ error: "stale", modifiedBy: "Val Two" }),
      expect.anything(),
    );
    expect(screen.queryByTestId("review-error")).toBeNull();
  });

  it("existing notes show their context and visibility tags", () => {
    renderPanel(
      row({
        analysisNotes: [
          {
            text: "Repeat requested",
            noteType: "I",
            subject: "Result Note (Validation)",
            author: "Val One",
            date: "01/06/2025 11:00",
          },
        ],
      }),
    );
    const list = screen.getByTestId("review-notes-list");
    expect(list).toHaveTextContent("Repeat requested");
    expect(list).toHaveTextContent("Result Note (Validation)");
    expect(list).toHaveTextContent("Internal");
    expect(list).toHaveTextContent("Val One");
  });
});

describe("ValidationReviewPanel attachments (review only)", () => {
  it("attachments stay read-only on validation: the section lists files but offers no upload", () => {
    getFromOpenElisServer.mockImplementation((url, cb) => {
      if (typeof url === "string" && url.endsWith("/attachments") && cb) {
        cb([
          {
            id: 9,
            fileName: "worksheet.pdf",
            fileSizeBytes: 4096,
            analysisId: "",
          },
        ]);
      }
    });
    renderPanel(row());
    fireEvent.click(screen.getByRole("button", { name: /Attachments/ }));
    expect(screen.getByText("worksheet.pdf")).toBeInTheDocument();
    expect(screen.queryByTestId("attachment-upload")).toBeNull();
    expect(screen.queryByText("Add attachment")).toBeNull();
    expect(document.querySelector('input[type="file"]')).toBeNull();
    expect(screen.queryByTestId("attachment-delete-9")).toBeNull();
    expect(
      screen.queryByRole("button", { name: "Delete attachment" }),
    ).toBeNull();
  });
});

test("the entry actor sees why validation is disabled", () => {
  renderPanel(row({ selfValidationBlocked: true }));
  expect(
    screen.getByTestId("review-release").querySelector("button"),
  ).toBeDisabled();
  expect(
    screen.getByText(messages["microbiology.testing.selfValidationBlocked"]),
  ).toBeInTheDocument();
});

describe("ValidationReviewPanel sequential sign-off (OGC-1364 v2)", () => {
  beforeEach(() => {
    postToOpenElisServerJsonResponse.mockReset();
    window.localStorage.clear();
    globalThis.__nextSignature = undefined;
  });

  const signOff = (level, name, extra = {}) => ({
    level,
    levels: 2,
    signerName: name,
    roleName: "Validation",
    signedAt: "2026-11-13T09:02:00Z",
    signedWhen: "13/11/2026 12:02",
    ...extra,
  });

  it("an earlier level is signed as a review, not a release, with the e-signature it carries", () => {
    globalThis.__nextSignature = { signatureId: 55 };
    renderPanel(row({ reviewLevels: 2, reviewLevel: 1 }));

    const sign = screen.getByRole("button", { name: "Sign level 1 of 2" });
    expect(sign).toHaveAttribute("data-meaning", "REVIEWED");
    expect(sign).toHaveAttribute("data-record-type", "VALIDATION");
    expect(screen.getByTestId("review-sign-offs")).toHaveTextContent(
      "No levels signed in this pass.",
    );
    fireEvent.click(sign);

    const [url, body] = lastPost();
    expect(url).toBe("/rest/AccessionValidation/analysis/100/release");
    expect(JSON.parse(body).signatureId).toBe(55);
  });

  it("signs a release of one result as a validation of that result, not a batch", () => {
    renderPanel(row());

    const release = screen.getByRole("button", {
      name: "Validate & release",
    });
    expect(release).toHaveAttribute("data-record-type", "VALIDATION");
    expect(release).toHaveAttribute("data-record-id", "100");
  });

  it("the last level validates and releases, and lists who signed before", () => {
    renderPanel(
      row({
        reviewLevels: 2,
        reviewLevel: 2,
        signOffs: [signOff(1, "Ama Kila")],
      }),
    );

    const release = screen.getByRole("button", {
      name: "Validate & release",
    });
    expect(release).toHaveAttribute("data-meaning", "VALIDATED_AND_RELEASED");
    expect(screen.getByTestId("review-sign-off-1")).toHaveTextContent(
      /Level 1 of 2: Ama Kila, Validation/,
    );
  });

  // QA on OGC-1364: the time read the browser's format and zone, unlike History.
  it("shows each signature's time as the server wrote it, in any browser time zone", () => {
    renderPanel(
      row({
        reviewLevels: 2,
        reviewLevel: 2,
        signOffs: [signOff(1, "Ama Kila")],
        supersededSignOffs: [
          signOff(1, "Bo Lin", {
            signedAt: "2026-11-12T22:15:00Z",
            signedWhen: "13/11/2026 01:15",
            supersededReason: "MODIFIED",
          }),
        ],
      }),
    );

    expect(screen.getByTestId("review-sign-off-1")).toHaveTextContent(
      "Level 1 of 2: Ama Kila, Validation, 13/11/2026 12:02",
    );
    expect(screen.getByTestId("review-sign-off-superseded")).toHaveTextContent(
      "Level 1 of 2: Bo Lin, 13/11/2026 01:15 (superseded, value modified)",
    );
  });

  it("a level this person cannot sign is disabled and says why", () => {
    renderPanel(
      row({
        reviewLevels: 2,
        reviewLevel: 2,
        reviewRoleName: "Pathologist",
        reviewBlockedReason: "roleRequired",
      }),
    );

    expect(screen.getByTestId("review-level-blocked")).toHaveTextContent(
      "Level 2 requires Pathologist.",
    );
    expect(
      screen.getByRole("button", { name: "Validate & release" }),
    ).toBeDisabled();
  });

  it("signatures a modification superseded stay listed, struck through", () => {
    renderPanel(
      row({
        reviewLevels: 2,
        reviewLevel: 1,
        supersededSignOffs: [
          signOff(1, "John Doe", { supersededReason: "MODIFIED" }),
        ],
      }),
    );

    const superseded = screen.getByTestId("review-sign-off-superseded");
    expect(superseded).toHaveTextContent(
      /Level 1 of 2: John Doe, .*\(superseded, value modified\)/,
    );
    expect(superseded.querySelector("s")).not.toBeNull();
  });

  it("a single-level row keeps today's release without a sign-off list", () => {
    renderPanel(row());

    expect(
      screen.getByRole("button", { name: "Validate & release" }),
    ).toBeEnabled();
    expect(screen.queryByTestId("review-sign-offs")).not.toBeInTheDocument();
  });
});

describe("ValidationReviewPanel: an order taken without a patient (OGC-1239)", () => {
  it("names an order taken without a patient, with its reason (OGC-1239)", () => {
    renderPanel(
      row({
        noPatientReasonCode: "MANUAL",
        noPatientReason: "Unconscious, unidentified",
      }),
    );

    expect(screen.getByTestId("no-patient-tag")).toHaveTextContent(
      "No patient: Unconscious, unidentified",
    );
  });

  it("an ordinary row carries no no-patient tag", () => {
    renderPanel(row({ patientName: "Doe, Jane" }));

    expect(screen.queryByTestId("no-patient-tag")).not.toBeInTheDocument();
  });
});

describe("ValidationReviewPanel phrases (OGC-1684)", () => {
  const phrasesFor = (context) =>
    ({
      VALIDATION_NOTE: [
        {
          id: "rev",
          code: ".rev",
          expansionText: "Reviewed against the previous result.",
          category: "VALIDATION_NOTES",
        },
      ],
      VALIDATION_RETEST_NOTE: [
        {
          id: "dil",
          code: ".dil",
          expansionText: "Repeat with a fresh dilution.",
          category: "VALIDATION_NOTES",
        },
      ],
      VALIDATION_MODIFY_REASON: [
        {
          id: "tx",
          code: ".tx",
          expansionText: "Transcription error corrected.",
          category: "JUSTIFICATION",
        },
      ],
    })[context] || [];

  beforeEach(() => {
    postToOpenElisServerJsonResponse.mockReset();
    getTextMacros.mockReset();
    getTextMacros.mockImplementation((context) =>
      Promise.resolve(phrasesFor(context)),
    );
  });

  describe("while a code typed in the note waits for the phrases to load", () => {
    let arrive;
    beforeEach(() => {
      getTextMacros.mockImplementation(
        (context) =>
          new Promise((resolve) => {
            arrive = () => resolve(phrasesFor(context));
          }),
      );
    });

    const typeHeldCode = async (user, field, code) => {
      await user.click(field);
      await user.type(field, `${code} `);
      expect(field).toHaveValue(code);
    };

    it("Validate & release waits, then sends the phrase", async () => {
      const user = userEvent.setup();
      renderPanel(row());

      const note = screen.getByLabelText("Validation note");
      await typeHeldCode(user, note, ".rev");
      const release = screen.getByText("Validate & release");
      expect(release).toBeDisabled();

      await act(async () => arrive());

      expect(release).not.toBeDisabled();
      fireEvent.click(release);
      expect(JSON.parse(lastPost()[1]).note).toBe(
        "Reviewed against the previous result.",
      );
    });

    it("Send for retest waits, then sends the phrase", async () => {
      const user = userEvent.setup();
      renderPanel(row());

      fireEvent.click(screen.getByTestId("review-retest"));
      await typeHeldCode(
        user,
        screen.getByLabelText("Note for the bench"),
        ".dil",
      );
      const confirm = screen.getByTestId("review-confirm-retest");
      expect(confirm).toBeDisabled();

      await act(async () => arrive());

      expect(confirm).not.toBeDisabled();
      fireEvent.click(confirm);
      expect(lastPost()[0]).toBe(
        "/rest/AccessionValidation/analysis/100/retest",
      );
      expect(JSON.parse(lastPost()[1]).note).toBe(
        "Repeat with a fresh dilution.",
      );
    });

    it("Save modification waits, then sends the phrase", async () => {
      const user = userEvent.setup();
      renderPanel(row());

      fireEvent.click(screen.getByTestId("review-modify"));
      fireEvent.change(screen.getByLabelText("New result"), {
        target: { value: "16" },
      });
      await typeHeldCode(
        user,
        screen.getByLabelText("Reason for modification"),
        ".tx",
      );
      const save = screen.getByTestId("review-save-modification");
      expect(save).toBeDisabled();

      await act(async () => arrive());

      expect(save).not.toBeDisabled();
      fireEvent.click(save);
      expect(JSON.parse(lastPost()[1]).note).toBe(
        "Transcription error corrected.",
      );
    });

    it("a rejection filed meanwhile is sent once the phrase is in the note", async () => {
      const user = userEvent.setup();
      renderPanel(row(), {
        configurationProperties: { allowResultRejection: "true" },
      });

      fireEvent.click(screen.getByTestId("review-reject"));
      await typeHeldCode(
        user,
        screen.getByLabelText("Validation note"),
        ".rev",
      );
      fireEvent.click(screen.getByTestId("mock-nce-submit"));
      expect(postToOpenElisServerJsonResponse).not.toHaveBeenCalled();

      await act(async () => arrive());

      expect(lastPost()[0]).toBe(
        "/rest/AccessionValidation/analysis/100/reject",
      );
      const payload = JSON.parse(lastPost()[1]);
      expect(payload.note).toBe("Reviewed against the previous result.");
      expect(payload.nceNumber).toBe("NCE-2026-0007");
    });

    it("tells the page which row's note waits, so the batch release can wait too", async () => {
      const onNotePendingChange = vi.fn();
      const user = userEvent.setup();
      render(
        <IntlProvider locale="en" messages={messages}>
          <MemoryRouter>
            <ValidationReviewPanel
              data={row({ id: 3 })}
              rows={[row({ id: 3 })]}
              configurationProperties={{}}
              qcAck={{ required: false, satisfied: true }}
              onActionDone={vi.fn()}
              onNotePendingChange={onNotePendingChange}
            />
          </MemoryRouter>
        </IntlProvider>,
      );

      await typeHeldCode(
        user,
        screen.getByLabelText("Validation note"),
        ".rev",
      );
      expect(onNotePendingChange).toHaveBeenLastCalledWith(3, true);

      await act(async () => arrive());

      expect(onNotePendingChange).toHaveBeenLastCalledWith(3, false);
    });

    it("the buttons that change what the note is for wait too, so the code is never left as text", async () => {
      const user = userEvent.setup();
      renderPanel(row());

      await typeHeldCode(
        user,
        screen.getByLabelText("Validation note"),
        ".rev",
      );
      expect(screen.getByTestId("review-modify")).toBeDisabled();
      expect(screen.getByTestId("review-retest")).toBeDisabled();
      await act(async () => arrive());
      expect(screen.getByTestId("review-modify")).not.toBeDisabled();
      expect(screen.getByLabelText("Validation note")).toHaveValue(
        "Reviewed against the previous result. ",
      );

      await user.click(screen.getByTestId("review-retest"));
      await user.clear(screen.getByLabelText("Note for the bench"));
      await typeHeldCode(
        user,
        screen.getByLabelText("Note for the bench"),
        ".dil",
      );
      expect(screen.getByTestId("review-cancel-retest")).toBeDisabled();
      await act(async () => arrive());
      expect(screen.getByTestId("review-cancel-retest")).not.toBeDisabled();
      await user.click(screen.getByTestId("review-cancel-retest"));

      await user.click(screen.getByTestId("review-modify"));
      await user.clear(screen.getByLabelText("Reason for modification"));
      await typeHeldCode(
        user,
        screen.getByLabelText("Reason for modification"),
        ".tx",
      );
      expect(screen.getByTestId("review-cancel-modification")).toBeDisabled();
      await act(async () => arrive());
      expect(
        screen.getByTestId("review-cancel-modification"),
      ).not.toBeDisabled();
    });

    it("a row collapsed while its note waits gives the page the phrase, then ends the wait", async () => {
      const onNoteChange = vi.fn();
      const onNotePendingChange = vi.fn();
      const consoleError = vi.spyOn(console, "error");
      const user = userEvent.setup();
      const { unmount } = render(
        <IntlProvider locale="en" messages={messages}>
          <MemoryRouter>
            <ValidationReviewPanel
              data={row({ id: 3 })}
              rows={[row({ id: 3 })]}
              configurationProperties={{}}
              qcAck={{ required: false, satisfied: true }}
              onActionDone={vi.fn()}
              onNoteChange={onNoteChange}
              onNotePendingChange={onNotePendingChange}
            />
          </MemoryRouter>
        </IntlProvider>,
      );

      await typeHeldCode(
        user,
        screen.getByLabelText("Validation note"),
        ".rev",
      );
      act(() => unmount());
      expect(onNotePendingChange).toHaveBeenLastCalledWith(3, true);
      expect(onNoteChange).toHaveBeenLastCalledWith(3, ".rev", "E");

      await act(async () => arrive());

      expect(onNoteChange).toHaveBeenLastCalledWith(
        3,
        "Reviewed against the previous result. ",
        "E",
      );
      expect(onNotePendingChange).toHaveBeenLastCalledWith(3, false);
      expect(
        consoleError.mock.calls.filter((call) =>
          String(call[0]).includes("unmounted component"),
        ),
      ).toEqual([]);
      consoleError.mockRestore();
    });
  });

  it("offers validation phrases in the note, bench phrases for a retest and reasons for a change", async () => {
    const user = userEvent.setup();
    renderPanel(row());

    expect(screen.getByText("Type . for phrases")).toBeInTheDocument();
    await user.click(
      screen.getByTestId("review-note-composer").querySelector("textarea"),
    );
    expect(getTextMacros).toHaveBeenLastCalledWith(
      "VALIDATION_NOTE",
      expect.any(AbortSignal),
    );

    await user.click(screen.getByTestId("review-retest"));
    await user.click(screen.getByLabelText("Note for the bench"));
    expect(getTextMacros).toHaveBeenLastCalledWith(
      "VALIDATION_RETEST_NOTE",
      expect.any(AbortSignal),
    );
  });

  it("a required reason for a change is satisfied by an inserted phrase, and the text is what is sent", async () => {
    const user = userEvent.setup();
    renderPanel(row(), {
      configurationProperties: { notesRequiredForModifyResults: "true" },
    });

    fireEvent.click(screen.getByTestId("review-modify"));
    const save = screen.getByTestId("review-save-modification");
    fireEvent.change(screen.getByLabelText("New result"), {
      target: { value: "16" },
    });
    expect(save).toBeDisabled();

    const reason = screen.getByLabelText("Reason for modification");
    await user.click(reason);
    await user.type(reason, ".tx");
    expect(
      await screen.findByRole("group", { name: "Justification" }),
    ).toBeInTheDocument();
    await user.keyboard("{Enter}");

    expect(reason).toHaveValue("Transcription error corrected.");
    expect(save).not.toBeDisabled();
    fireEvent.click(save);
    const payload = JSON.parse(lastPost()[1]);
    expect(payload.note).toBe("Transcription error corrected.");
    expect(getTextMacros).toHaveBeenLastCalledWith(
      "VALIDATION_MODIFY_REASON",
      expect.any(AbortSignal),
    );
  });
});
