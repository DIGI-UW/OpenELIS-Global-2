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
import { getFromOpenElisServer } from "../../utils/Utils";
import { executeSignature, isEsigEnabled } from "../../esignature/api";
import messages from "../../../languages/en.json";
import { getTextMacros } from "../../common/textMacro/TextMacroService";
import {
  expandedPhrase,
  offerOnePhrasePerContext,
  typePhraseCode,
} from "./phraseFields";

const renderPanel = ({
  finalReleaseState = "FINAL_RELEASED",
  service,
  onCaseUpdated = vi.fn(),
  readiness = { finalReleaseReady: true, blockers: [] },
} = {}) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <AmendmentHistoryPanel
        caseId="case-1"
        sampleItemId="55"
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
    </IntlProvider>,
  );

const baseService = () => ({
  getCaseAmendments: vi.fn().mockResolvedValue([]),
  getCaseReportVersions: vi.fn().mockResolvedValue([]),
  openCaseAmendment: vi.fn(),
  cancelCaseAmendment: vi.fn(),
  releaseAmendedReport: vi.fn(),
});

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
    service.releaseAmendedReport.mockResolvedValue({
      finalReleaseState: "FINAL_RELEASED",
    });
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
      expect(service.releaseAmendedReport).toHaveBeenCalledWith("case-1", 9),
    );
  });

  it("asks to confirm incoming results and a newer attempt before the amended release, then sends both", async () => {
    const service = {
      ...baseService(),
      getReport: vi.fn().mockResolvedValue({ validatedResults: 1 }),
      getReportVersions: vi.fn().mockResolvedValue([{}]),
      getReadiness: vi.fn().mockResolvedValue({
        finalReleaseReady: true,
        blockers: [],
        pendingIncomingIds: ["in-1"],
        astNewerAttemptReadingIds: ["r-2"],
        astNewerAttemptAgents: ["ISO-1 Ampicillin"],
      }),
      releaseReport: vi.fn().mockResolvedValue({}),
    };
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
    expect(service.releaseAmendedReport).not.toHaveBeenCalled();
    await waitFor(() => expect(onCaseUpdated).toHaveBeenCalled());
  });

  it("says in words why the server refused the release signature", async () => {
    const service = baseService();
    service.releaseAmendedReport.mockResolvedValue({
      status: 400,
      message: "MICROBIOLOGY_RELEASE_SIGNATURE_INVALID",
    });
    renderPanel({ finalReleaseState: "AMENDMENT_IN_PROGRESS", service });

    fireEvent.click(
      await screen.findByRole("button", { name: "Release amended report" }),
    );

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
    const user = userEvent.setup();
    const service = baseService();
    const onCaseUpdated = vi.fn().mockResolvedValue();
    service.releaseAmendedReport
      .mockResolvedValueOnce({
        status: 409,
        message: "REPORTABLE_AST_RUN_REQUIRED",
      })
      .mockResolvedValueOnce({ finalReleaseState: "FINAL_RELEASED" });

    renderPanel({
      finalReleaseState: "AMENDMENT_IN_PROGRESS",
      service,
      onCaseUpdated,
    });

    const releaseButton = await screen.findByRole("button", {
      name: "Release amended report",
    });
    await user.click(releaseButton);

    expect(
      await screen.findByText("Reportable AST Run Required"),
    ).toBeInTheDocument();
    expect(onCaseUpdated).not.toHaveBeenCalled();

    await user.click(releaseButton);
    await waitFor(() => expect(onCaseUpdated).toHaveBeenCalled());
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
