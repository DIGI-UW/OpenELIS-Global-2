vi.mock("../../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(actual.getFromOpenElisServer),
  };
});
vi.mock("../../esignature/api", async () => ({
  ...(await vi.importActual("../../esignature/api")),
  isEsigEnabled: vi.fn(() => Promise.resolve({ enabled: false })),
  isUserCertified: vi.fn(() => Promise.resolve({ certified: true })),
  getSessionStatus: vi.fn(() =>
    Promise.resolve({ sessionActive: false, signingCount: 0 }),
  ),
  executeSignature: vi.fn(() => Promise.resolve({ signatureId: 9 })),
}));
vi.mock("../../../UserSessionDetailsContext", async () => {
  const { createContext } = await vi.importActual("react");
  return {
    default: createContext({
      userSessionDetails: { userId: "1", loginName: "admin" },
    }),
  };
});
vi.mock("../../common/textMacro/TextMacroService", () => ({
  getTextMacros: vi.fn(() => Promise.resolve([])),
}));
import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import AmendmentHistoryPanel from "../AmendmentHistoryPanel";
import MicrobiologyService from "../MicrobiologyService";
import { CASE_CURRENT_STEP } from "../returnFocus";
import { getFromOpenElisServer } from "../../utils/Utils";
import { executeSignature, isEsigEnabled } from "../../esignature/api";
import messages from "../../../languages/en.json";
import { getTextMacros } from "../../common/textMacro/TextMacroService";
import {
  expandedPhrase,
  offerOnePhrasePerContext,
  typePhraseCode,
} from "./phraseFields";

const panel = ({
  finalReleaseState = "FINAL_RELEASED",
  service,
  onCaseUpdated = vi.fn(),
  readiness = { finalReleaseReady: true, blockers: [] },
} = {}) => (
  <IntlProvider locale="en" messages={messages}>
    <AmendmentHistoryPanel
      caseId="case-1"
      finalReleaseState={finalReleaseState}
      detail={{
        id: "case-1",
        sampleItemId: "55",
        canValidate: true,
        amendmentOpen: finalReleaseState === "AMENDMENT_IN_PROGRESS",
      }}
      readiness={readiness}
      service={service}
      onCaseUpdated={onCaseUpdated}
    />
  </IntlProvider>
);

const renderPanel = (props) => render(panel(props));

const baseService = () => ({
  getCaseAmendments: vi.fn().mockResolvedValue([]),
  getCaseReportVersions: vi.fn().mockResolvedValue([]),
  openCaseAmendment: vi.fn(),
  cancelCaseAmendment: vi.fn(),
  getReport: vi.fn().mockResolvedValue({ validatedResults: 1 }),
  getReportVersions: vi.fn().mockResolvedValue([{}]),
  getReadiness: vi
    .fn()
    .mockResolvedValue({ finalReleaseReady: true, blockers: [] }),
  releaseReport: vi.fn().mockResolvedValue({}),
});

const refusal = (message) =>
  Object.assign(new Error("request failed"), {
    response: { status: 409, message },
  });

const confirmAmendedRelease = async () => {
  fireEvent.click(
    await screen.findByRole("button", { name: "Release amended report" }),
  );
  const confirm = within(await screen.findByRole("dialog")).getByRole(
    "button",
    { name: "Release amended report" },
  );
  await waitFor(() => expect(confirm).toBeEnabled());
  fireEvent.click(confirm);
  return confirm;
};

describe("AmendmentHistoryPanel", () => {
  it("expands an amendment-reason phrase and opens the amendment with that text", async () => {
    offerOnePhrasePerContext();
    const service = baseService();
    service.openCaseAmendment.mockResolvedValue({
      id: "amendment-1",
      sequenceNumber: 1,
      status: "OPEN",
      reason: "Seen",
    });
    renderPanel({ service, onCaseUpdated: vi.fn().mockResolvedValue() });

    const field = await screen.findByLabelText("Amendment reason");
    await typePhraseCode(field);

    expect(field).toHaveValue("Seen Phrase for MICROBIOLOGY_AMENDMENT_REASON ");
    expect(getTextMacros).toHaveBeenCalledWith(
      "MICROBIOLOGY_AMENDMENT_REASON",
      expect.any(AbortSignal),
    );
    fireEvent.click(screen.getByRole("button", { name: "Open amendment" }));
    await waitFor(() =>
      expect(service.openCaseAmendment).toHaveBeenCalledWith("case-1", {
        reason: expect.stringMatching(
          expandedPhrase("MICROBIOLOGY_AMENDMENT_REASON"),
        ),
      }),
    );
  });

  it("renders the structured issued snapshot in amendment history", async () => {
    const service = baseService();
    service.getCaseReportVersions.mockResolvedValue([
      {
        id: "version-1",
        versionNumber: 1,
        releaseType: "FINAL",
        content: null,
        report: {
          labUnitName: "Culture unit",
          classification: "NOT_APPLICABLE",
          initial: [],
          cultures: [
            {
              id: "row-1",
              label: "Bottle 1",
              outcome: "NO_GROWTH",
              incubationHours: 48,
            },
          ],
          isolates: [],
          additional: [],
          notes: [],
        },
      },
    ]);
    renderPanel({ service });
    expect(await screen.findByText(/Bottle 1: No growth/)).toBeVisible();
    expect(
      screen.getByRole("heading", { name: "Culture findings" }),
    ).toBeVisible();
    expect(screen.getByText("Version 1")).toBeVisible();
  });

  it("requires a reason, opens an amendment, and restores focus", async () => {
    const user = userEvent.setup();
    const service = baseService();
    const onCaseUpdated = vi.fn().mockResolvedValue();
    service.openCaseAmendment.mockResolvedValue({
      id: "amendment-1",
      sequenceNumber: 1,
      status: "OPEN",
      reason: "Correct organism identification",
    });

    renderPanel({ service, onCaseUpdated });

    const openButton = await screen.findByRole("button", {
      name: "Open amendment",
    });
    expect(openButton).toBeDisabled();

    await user.type(
      screen.getByLabelText("Amendment reason"),
      "Correct organism identification",
    );
    await user.click(openButton);

    await waitFor(() =>
      expect(service.openCaseAmendment).toHaveBeenCalledWith("case-1", {
        reason: "Correct organism identification",
      }),
    );
    await waitFor(() => expect(onCaseUpdated).toHaveBeenCalled());
    expect(screen.getByRole("heading", { name: "Amendments" })).toHaveFocus();
  });

  it("reloads the history and drops its old notice when the case is released elsewhere", async () => {
    const user = userEvent.setup();
    const service = baseService();
    const onCaseUpdated = vi.fn();
    service.openCaseAmendment.mockResolvedValue({
      id: "amendment-1",
      sequenceNumber: 1,
      status: "OPEN",
      reason: "Correct organism identification",
    });
    const { rerender } = renderPanel({ service, onCaseUpdated });

    await user.type(
      await screen.findByLabelText("Amendment reason"),
      "Correct organism identification",
    );
    await user.click(screen.getByRole("button", { name: "Open amendment" }));
    const opened = messages["microbiology.amendment.opened"];
    expect(await screen.findByText(opened)).toBeInTheDocument();

    rerender(
      panel({
        finalReleaseState: "AMENDMENT_IN_PROGRESS",
        service,
        onCaseUpdated,
      }),
    );
    expect(screen.getByText(opened)).toBeInTheDocument();

    service.getCaseReportVersions.mockResolvedValue([
      {
        id: "version-2",
        versionNumber: 2,
        releaseType: "AMENDED_FINAL",
        content: "Klebsiella pneumoniae: Ciprofloxacin R",
      },
    ]);
    rerender(
      panel({ finalReleaseState: "FINAL_RELEASED", service, onCaseUpdated }),
    );

    expect(await screen.findByText("Version 2")).toBeInTheDocument();
    expect(screen.queryByText(opened)).not.toBeInTheDocument();
  });

  it("renders amendment and immutable report-version history", async () => {
    const service = baseService();
    service.getCaseAmendments.mockResolvedValue([
      {
        id: "amendment-1",
        sequenceNumber: 1,
        status: "RELEASED",
        reason: "Correct organism identification",
        openedAt: "2026-08-03T12:00:00Z",
        openedBy: "reviewer",
      },
    ]);
    service.getCaseReportVersions.mockResolvedValue([
      {
        id: "version-1",
        versionNumber: 1,
        releaseType: "FINAL",
        content: "Escherichia coli: Ciprofloxacin S",
      },
      {
        id: "version-2",
        versionNumber: 2,
        releaseType: "AMENDED_FINAL",
        content: "Klebsiella pneumoniae: Ciprofloxacin R",
        correctsVersionId: "version-1",
      },
    ]);

    renderPanel({ service });

    expect(
      await screen.findByText("Correct organism identification"),
    ).toBeInTheDocument();
    expect(
      screen.getByText("Escherichia coli: Ciprofloxacin S"),
    ).toBeInTheDocument();
    expect(
      screen.getByText("Klebsiella pneumoniae: Ciprofloxacin R"),
    ).toBeInTheDocument();
    expect(screen.getByText("Version 1")).toBeInTheDocument();
    expect(screen.getByText("Version 2")).toBeInTheDocument();
  });

  it("names who opened an amendment instead of showing their user id", async () => {
    const service = baseService();
    service.getCaseAmendments.mockResolvedValue([
      {
        id: "amendment-1",
        sequenceNumber: 1,
        status: "RELEASED",
        reason: "Correct organism identification",
        openedBy: "113",
        openedByDisplay: "Amendment Validator",
      },
    ]);
    renderPanel({ service });

    expect(await screen.findByText("Amendment Validator")).toBeInTheDocument();
    expect(screen.queryByText("113")).not.toBeInTheDocument();
  });

  it("requires a cancellation reason before relocking without release", async () => {
    const user = userEvent.setup();
    const service = baseService();
    const onCaseUpdated = vi.fn().mockResolvedValue();
    service.cancelCaseAmendment.mockResolvedValue({
      id: "amendment-1",
      status: "CANCELLED",
      closingReason: "Correction no longer needed",
    });

    renderPanel({
      finalReleaseState: "AMENDMENT_IN_PROGRESS",
      service,
      onCaseUpdated,
    });

    const cancelButton = await screen.findByRole("button", {
      name: /Cancel amendment/,
    });
    expect(cancelButton).toBeDisabled();
    await user.type(
      screen.getByLabelText("Cancellation reason"),
      "Correction no longer needed",
    );
    await user.click(cancelButton);

    await waitFor(() =>
      expect(service.cancelCaseAmendment).toHaveBeenCalledWith("case-1", {
        reason: "Correction no longer needed",
      }),
    );
    await waitFor(() => expect(onCaseUpdated).toHaveBeenCalled());
  });

  it("signs the amended release on the report when e-signatures are on", async () => {
    isEsigEnabled.mockResolvedValueOnce({ enabled: true });
    const service = baseService();
    renderPanel({ finalReleaseState: "AMENDMENT_IN_PROGRESS", service });

    fireEvent.click(
      await screen.findByRole("button", { name: "Release amended report" }),
    );
    const password = await screen.findByLabelText("Password");
    fireEvent.change(password, { target: { value: "adminADMIN!" } });
    fireEvent.keyDown(password, { key: "Enter", code: "Enter" });

    await waitFor(() =>
      expect(executeSignature).toHaveBeenCalledWith(
        expect.objectContaining({ recordType: "REPORT", recordId: 55 }),
      ),
    );
    await waitFor(() =>
      expect(service.releaseReport).toHaveBeenCalledWith(
        "case-1",
        "amended",
        [],
        [],
        [],
        9,
      ),
    );
  });

  it("shows the blockers without claiming a release when the case became blocked before signing", async () => {
    isEsigEnabled.mockResolvedValueOnce({ enabled: true });
    const service = baseService();
    service.getReadiness.mockResolvedValue({
      finalReleaseReady: false,
      blockers: ["CULTURE_OUTCOME_REQUIRED"],
    });
    const onCaseUpdated = vi.fn();
    renderPanel({
      finalReleaseState: "AMENDMENT_IN_PROGRESS",
      service,
      onCaseUpdated,
    });
    fireEvent.change(await screen.findByLabelText("Cancellation reason"), {
      target: { value: "Wrong organism" },
    });

    fireEvent.click(
      screen.getByRole("button", { name: "Release amended report" }),
    );

    expect(
      await screen.findByText(
        messages["microbiology.m6.blocker.CULTURE_OUTCOME_REQUIRED"],
      ),
    ).toBeInTheDocument();
    await waitFor(() => expect(onCaseUpdated).toHaveBeenCalled());
    expect(
      screen.queryByText(messages["microbiology.amendment.released"]),
    ).not.toBeInTheDocument();
    expect(screen.getByLabelText("Cancellation reason")).toHaveValue(
      "Wrong organism",
    );
    expect(service.releaseReport).not.toHaveBeenCalled();
  });

  it("asks to confirm incoming results and a newer attempt before the amended release, then sends both", async () => {
    const service = baseService();
    service.getReadiness.mockResolvedValue({
      finalReleaseReady: true,
      blockers: [],
      pendingIncomingIds: ["in-1"],
      astNewerAttemptReadingIds: ["r-2"],
      astNewerAttemptAgents: ["ISO-1 Ampicillin"],
    });
    const onCaseUpdated = vi.fn();
    renderPanel({
      finalReleaseState: "AMENDMENT_IN_PROGRESS",
      service,
      onCaseUpdated,
    });

    fireEvent.click(
      await screen.findByRole("button", { name: "Release amended report" }),
    );
    const dialog = await screen.findByRole("dialog");
    fireEvent.click(
      await within(dialog).findByLabelText(
        messages["microbiology.incoming.confirmRelease"],
      ),
    );
    fireEvent.click(
      within(dialog).getByLabelText(
        "ISO-1 Ampicillin has a newer validated attempt than the result on the report. Release anyway.",
      ),
    );
    fireEvent.click(
      within(dialog).getByRole("button", { name: "Release amended report" }),
    );

    await waitFor(() =>
      expect(service.releaseReport).toHaveBeenCalledWith(
        "case-1",
        "amended",
        ["in-1"],
        ["r-2"],
        [],
        null,
      ),
    );
    await waitFor(() => expect(onCaseUpdated).toHaveBeenCalled());
  });

  it("says in words why the server refused the release signature", async () => {
    const service = baseService();
    service.releaseReport.mockRejectedValue(
      refusal("MICROBIOLOGY_RELEASE_SIGNATURE_INVALID"),
    );
    renderPanel({ finalReleaseState: "AMENDMENT_IN_PROGRESS", service });

    await confirmAmendedRelease();

    expect(
      await screen.findByText(
        messages["microbiology.release.signatureInvalid"],
      ),
    ).toBeInTheDocument();
    expect(
      screen.queryByText("MICROBIOLOGY_RELEASE_SIGNATURE_INVALID"),
    ).not.toBeInTheDocument();
  });

  it("shows lifecycle errors and only relocks after a successful amended release", async () => {
    const service = baseService();
    const onCaseUpdated = vi.fn().mockResolvedValue();
    service.releaseReport
      .mockRejectedValueOnce(refusal("REPORTABLE_AST_RUN_REQUIRED"))
      .mockResolvedValueOnce({});

    render(<p id={CASE_CURRENT_STEP} tabIndex={-1} />);
    renderPanel({
      finalReleaseState: "AMENDMENT_IN_PROGRESS",
      service,
      onCaseUpdated,
    });

    const confirm = await confirmAmendedRelease();

    expect(
      await screen.findByText(messages["microbiology.release.failed"]),
    ).toBeInTheDocument();
    expect(onCaseUpdated).not.toHaveBeenCalled();

    await waitFor(() => expect(confirm).toBeEnabled());
    fireEvent.click(confirm);
    await waitFor(() => expect(onCaseUpdated).toHaveBeenCalled());
    expect(
      await screen.findByText(messages["microbiology.amendment.released"]),
    ).toBeInTheDocument();
    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(screen.getByRole("heading", { name: "Amendments" })).toHaveFocus();
  });
});

it("calls a partial report version Partial", async () => {
  const service = baseService();
  service.getCaseReportVersions.mockResolvedValue([
    {
      id: "version-1",
      versionNumber: 1,
      releaseType: "PRELIMINARY",
      content: "Partial content",
      report: null,
    },
  ]);
  renderPanel({ service });
  expect(await screen.findByText("Partial")).toBeInTheDocument();
  expect(screen.queryByText("Preliminary")).not.toBeInTheDocument();
});
it("keeps Open amendment disabled while the browser is offline", async () => {
  const onLine = vi
    .spyOn(window.navigator, "onLine", "get")
    .mockReturnValue(false);
  try {
    renderPanel({ service: baseService() });
    const openButton = await screen.findByRole("button", {
      name: "Open amendment",
    });
    await userEvent.type(
      screen.getByLabelText("Amendment reason"),
      "Correct organism identification",
    );
    expect(openButton).toBeDisabled();
  } finally {
    onLine.mockRestore();
  }
});
it("still updates the case when only the history reload fails after an action", async () => {
  const user = userEvent.setup();
  const service = baseService();
  const onCaseUpdated = vi.fn().mockResolvedValue();
  service.openCaseAmendment.mockResolvedValue({
    id: "amendment-1",
    sequenceNumber: 1,
    status: "OPEN",
    reason: "Seen",
  });
  service.getCaseAmendments
    .mockResolvedValueOnce([])
    .mockRejectedValueOnce(new Error("request failed"));
  renderPanel({ service, onCaseUpdated });

  await user.type(await screen.findByLabelText("Amendment reason"), "Seen");
  await user.click(screen.getByRole("button", { name: "Open amendment" }));

  await waitFor(() => expect(onCaseUpdated).toHaveBeenCalled());
  expect(
    screen.getByText(messages["microbiology.case.loadError"]),
  ).toBeInTheDocument();
  expect(
    screen.queryByText(messages["microbiology.amendment.actionError"]),
  ).not.toBeInTheDocument();
});

it("says the amendment history could not be loaded instead of an action failure", async () => {
  const service = baseService();
  service.getCaseAmendments.mockRejectedValue(new Error("offline"));
  renderPanel({ service });
  expect(
    await screen.findByText("Unable to load microbiology case"),
  ).toBeInTheDocument();
  expect(
    screen.queryByText(messages["microbiology.amendment.actionError"]),
  ).toBeNull();
});

it("says the amendment history could not be loaded when the server gives no answer", async () => {
  getFromOpenElisServer.mockImplementation((url, callback) =>
    callback(undefined),
  );
  try {
    renderPanel({ service: MicrobiologyService });
    expect(
      await screen.findByText(messages["microbiology.case.loadError"]),
    ).toBeInTheDocument();
    for (const id of [
      "microbiology.amendment.none",
      "microbiology.amendment.noReportVersions",
    ])
      expect(screen.queryByText(messages[id])).toBeNull();
  } finally {
    getFromOpenElisServer.mockReset();
  }
});
