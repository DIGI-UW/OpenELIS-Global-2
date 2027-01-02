import React from "react";
import { vi } from "vitest";
vi.mock("../../common/textMacro/TextMacroService", () => ({
  getTextMacros: vi.fn(() => Promise.resolve([])),
}));
import { render, screen, fireEvent, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";
import CaseAstWorkspace from "../CaseAstWorkspace";
import { CASE_CURRENT_STEP } from "../returnFocus";
import MicrobiologyService from "../MicrobiologyService";
import { getFromOpenElisServer } from "../../utils/Utils";
vi.mock("../../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(actual.getFromOpenElisServer),
  };
});
import UserSessionDetailsContext from "../../../UserSessionDetailsContext";
import { getTextMacros } from "../../common/textMacro/TextMacroService";
import {
  expandedPhrase,
  offerOnePhrasePerContext,
  typePhraseCode,
} from "./phraseFields";
const t = (key) => messages[`microbiology.m6.${key}`];
const astActionFormFields = [
  "isolateId",
  "action",
  "runId",
  "readingId",
  "panelId",
  "technique",
  "breakpointStandardId",
  "antibioticId",
  "interpretation",
  "reason",
  "note",
  "analyzerCardId",
  "analyzerInstrumentId",
  "clinicalContext",
  "awaitAnalyzerResults",
  "reported",
  "lotSelections",
  "orderedAntibioticIds",
  "rawValue",
  "performingLabId",
  "referenceLabNumber",
];
const reading = (id, antibioticId, value) => ({
  id,
  antibioticId,
  rawText: String(value),
  units: "ug/mL",
  interpretation: "SUSCEPTIBLE",
  createdAt: "2026-10-01T10:00:00Z",
  matchedBy: "ORGANISM",
  overrideHistory: [],
});
const workspace = (status = "REVIEWED") => ({
  canEnter: true,
  canValidate: true,
  standards: [{ id: "std", label: "CLSI 2026" }],
  dst: { classification: "NOT_APPLICABLE", drugs: [] },
  isolates: [
    {
      id: "i1",
      label: "ISO-1",
      organism: "Escherichia coli",
      protocol: "GENERAL",
      assignments: [],
      panels: [],
      choices: [{ readingId: "r-b" }],
      runs: [
        {
          id: "run",
          status,
          technique: "BROTH_MICRODILUTION",
          startedAt: "2026-10-01T10:00:00Z",
          breakpointVersion: "2026",
          orderedAntibiotics: [
            { antibioticId: "a", antibioticName: "Ampicillin" },
            { antibioticId: "b", antibioticName: "Ceftriaxone" },
          ],
          readings: [reading("r-a", "a", 4), reading("r-b", "b", 2)],
        },
      ],
    },
  ],
});
const show = (data, rights = { canWrite: true, canValidate: true }) => {
  const service = {
    getAstWorkspace: vi.fn().mockResolvedValue(data),
    astAction: vi.fn().mockResolvedValue(data),
    getIsolateOptions: vi.fn().mockResolvedValue({
      referralOrganizations: [{ id: "7", value: "QMRL" }],
    }),
  };
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseAstWorkspace detail={{ id: "c1", ...rights }} service={service} />
    </IntlProvider>,
  );
  return service;
};
it("expands an override-reason phrase and records the expanded reason", async () => {
  offerOnePhrasePerContext();
  const service = show(workspace());
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.select") }),
  );
  const modal = screen.getByRole("dialog");
  const field = within(modal).getByLabelText(t("reason"), { exact: false });
  await typePhraseCode(field);

  expect(field).toHaveValue("Seen Phrase for MICROBIOLOGY_OVERRIDE_REASON ");
  expect(getTextMacros).toHaveBeenCalledWith(
    "MICROBIOLOGY_OVERRIDE_REASON",
    expect.any(AbortSignal),
  );
  fireEvent.click(
    within(modal).getByRole("button", { name: t("save"), exact: true }),
  );
  await waitFor(() =>
    expect(service.astAction).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({
        action: "select",
        reason: expect.stringMatching(
          expandedPhrase("MICROBIOLOGY_OVERRIDE_REASON"),
        ),
      }),
      true,
    ),
  );
});
it("starts a manual override with no interpretation chosen", async () => {
  const service = show(workspace("IN_PROGRESS"));
  fireEvent.click(
    (await screen.findAllByRole("button", { name: t("action.override") }))[0],
  );
  const modal = screen.getByRole("dialog");
  const interpretation = within(modal).getByLabelText(/^Interpretation/);
  const save = within(modal).getByRole("button", {
    name: t("save"),
    exact: true,
  });
  expect(interpretation).toHaveValue("");
  expect(save).toBeDisabled();
  fireEvent.change(
    within(modal).getByLabelText(t("reason"), { exact: false }),
    {
      target: { value: "Repeat confirmed resistance" },
    },
  );
  expect(save).toBeDisabled();
  fireEvent.change(interpretation, { target: { value: "RESISTANT" } });
  expect(save).toBeEnabled();
  fireEvent.click(save);
  await waitFor(() =>
    expect(service.astAction).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({
        action: "override",
        interpretation: "RESISTANT",
      }),
      true,
    ),
  );
});
it.each(["IN_PROGRESS", "REVIEWED"])(
  "does not offer a panel that already has a %s run on the isolate",
  async (status) => {
    const data = workspace(status);
    data.isolates[0].defaultPanelId = "p1";
    data.isolates[0].panels = [
      { id: "p1", label: "Gram-negative v1" },
      { id: "p2", label: "Urine v1" },
    ];
    data.isolates[0].runs[0].panelId = "p1";
    show(data);
    fireEvent.click(
      await screen.findByRole("button", { name: t("action.start") }),
    );
    const panel = within(screen.getByRole("dialog")).getByLabelText(
      new RegExp(`^${t("panel")}`),
    );
    expect(panel).toHaveValue("");
    expect(
      within(panel).getByRole("option", { name: /Gram-negative/ }),
    ).toBeDisabled();
    expect(
      within(panel).getByRole("option", { name: "Urine v1" }),
    ).toBeEnabled();
  },
);
it("does not offer to add a panel the isolate already has", async () => {
  const data = workspace();
  data.isolates[0].panels = [
    { id: "p1", label: "Gram-negative v1" },
    { id: "p2", label: "Urine v1" },
  ];
  data.isolates[0].assignments = [
    { panelId: "p1", provenance: "ORGANISM_DEFAULT" },
  ];
  show(data);
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.assign") }),
  );
  const panel = within(screen.getByRole("dialog")).getByLabelText(
    new RegExp(`^${t("panel")}`),
  );
  expect(
    within(panel).getByRole("option", { name: /Gram-negative/ }),
  ).toBeDisabled();
  expect(within(panel).getByRole("option", { name: "Urine v1" })).toBeEnabled();
  expect(panel).toHaveValue("");
  expect(
    within(screen.getByRole("dialog")).getByRole("button", {
      name: t("save"),
      exact: true,
    }),
  ).toBeDisabled();
});
it("starts a run with no technique chosen and keeps Save off until one is", async () => {
  const { modal, indication, save } = await startDialog(
    "ORGANISM_DEFAULT",
    undefined,
    "",
  );
  fireEvent.change(indication, { target: { value: "NON_MENINGITIS" } });
  const technique = within(modal).getByLabelText(t("technique"), {
    exact: false,
  });
  expect(technique).toHaveValue("");
  expect(technique).toHaveAttribute("aria-required", "true");
  expect(save).toBeDisabled();
  fireEvent.change(technique, { target: { value: "DISK_DIFFUSION" } });
  expect(save).toBeEnabled();
});
it("offers the MGIT and proportion techniques on Start AST run", async () => {
  const { modal } = await startDialog("ORGANISM_DEFAULT", undefined, "");
  const technique = within(modal).getByLabelText(t("technique"), {
    exact: false,
  });
  const tb = ["MGIT", "LJ", "AGAR_PROPORTION"];
  const offered = [...technique.options].filter((o) => tb.includes(o.value));
  expect(offered.map((o) => o.textContent)).toEqual(
    tb.map((value) => t(`technique.${value}`)),
  );
});
it("asks for no panel adjustment reason before a panel is chosen", async () => {
  const data = workspace("IN_PROGRESS");
  data.isolates[0].defaultPanelId = "p1";
  data.isolates[0].panels = [
    { id: "p1", label: "Gram-negative v1" },
    { id: "p2", label: "Urine v1" },
  ];
  data.isolates[0].runs[0].panelId = "p1";
  show(data);
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.start") }),
  );
  const modal = screen.getByRole("dialog");
  const reason = messages["microbiology.ast.panelAdjustmentReason"];
  expect(
    within(modal).queryByLabelText(reason, { exact: false }),
  ).not.toBeInTheDocument();
  fireEvent.change(within(modal).getByLabelText(new RegExp(`^${t("panel")}`)), {
    target: { value: "p2" },
  });
  expect(
    within(modal).getByLabelText(reason, { exact: false }),
  ).toBeInTheDocument();
});
it("marks an override's reason as required", async () => {
  show(workspace("IN_PROGRESS"));
  fireEvent.click(
    (await screen.findAllByRole("button", { name: t("action.override") }))[0],
  );
  const modal = screen.getByRole("dialog");
  const reason = modal.querySelector("#ast-reason");
  expect(reason).toHaveAttribute("aria-required", "true");
  expect(
    modal.querySelector('label[for="ast-reason"] .requiredlabel'),
  ).not.toBeNull();
});
it("each AST run shows its Run QC", async () => {
  const service = {
    getAstWorkspace: vi.fn().mockResolvedValue(workspace()),
    astAction: vi.fn(),
    getAstQc: vi.fn().mockResolvedValue({
      configured: true,
      canRecord: false,
      antibiotics: [],
      controlLots: [],
      lots: [],
      candidateLots: [],
      controls: [],
    }),
  };
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseAstWorkspace
        detail={{ id: "c1", canWrite: true, canValidate: true }}
        service={service}
      />
    </IntlProvider>,
  );
  expect(
    await screen.findByRole("region", { name: "Run QC" }),
  ).toBeInTheDocument();
  expect(service.getAstQc).toHaveBeenCalledWith("c1", "run");
});
it("selects only the requested validated drug with a recorded reason", async () => {
  const service = show(workspace());
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.select") }),
  );
  const modal = screen.getByRole("dialog");
  const save = within(modal).getByRole("button", {
    name: t("save"),
    exact: true,
  });
  expect(save).toBeDisabled();
  fireEvent.change(
    within(modal).getByLabelText(t("reason"), { exact: false }),
    {
      target: { value: "Confirmed on repeat" },
    },
  );
  fireEvent.click(save);
  await waitFor(() =>
    expect(service.astAction).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({
        action: "select",
        isolateId: "i1",
        runId: "run",
        readingId: "r-a",
        antibioticId: "a",
        reason: "Confirmed on repeat",
      }),
      true,
    ),
  );
  expect(
    Object.keys(service.astAction.mock.calls[0][1]).filter(
      (field) => !astActionFormFields.includes(field),
    ),
  ).toEqual([]);
});
it("outside readers see readings and history without mutation controls", async () => {
  show(workspace(), { canWrite: false, canValidate: false });
  expect(await screen.findByText("Ampicillin")).toBeInTheDocument();
  for (const action of [
    "assign",
    "start",
    "select",
    "repeat",
    "reading",
    "review",
  ])
    expect(
      screen.queryByRole("button", { name: t(`action.${action}`) }),
    ).not.toBeInTheDocument();
});
it("names the breakpoint standard's authority beside its version on each reading", async () => {
  const data = workspace();
  data.isolates[0].runs[0].breakpointAuthority = "EUCAST";
  show(data);
  expect((await screen.findAllByText(/EUCAST 2026/)).length).toBeGreaterThan(0);
});
it("keeps raw input after rejection and rejects negative values before submission", async () => {
  const service = show(workspace("IN_PROGRESS"));
  service.astAction.mockRejectedValue(new Error("Conflict"));
  fireEvent.click(
    (await screen.findAllByRole("button", { name: t("action.reading") }))[0],
  );
  const modal = screen.getByRole("dialog");
  const field = within(modal).getByLabelText(t("raw"));
  const save = within(modal).getByRole("button", {
    name: t("save"),
    exact: true,
  });
  fireEvent.change(field, { target: { value: "-1" } });
  expect(save).toBeDisabled();
  expect(service.astAction).not.toHaveBeenCalled();
  fireEvent.change(field, { target: { value: "4" } });
  fireEvent.click(save);
  await within(modal).findByText(t("saveError"));
  expect(service.astAction).toHaveBeenCalledTimes(1);
  expect(field).toHaveValue(4);
});
it("requires and submits a replacement card when invalidating an instrument run", async () => {
  const data = workspace("QC_FAILED");
  data.isolates[0].runs[0].analyzerInstrumentId = "instrument";
  const service = show(data);
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.invalidate") }),
  );
  const modal = screen.getByRole("dialog");
  fireEvent.change(
    within(modal).getByLabelText(t("reason"), { exact: false }),
    {
      target: { value: "Failed QC" },
    },
  );
  const save = within(modal).getByRole("button", {
    name: t("save"),
    exact: true,
  });
  expect(save).toBeDisabled();
  fireEvent.change(within(modal).getByLabelText(t("replacementCard")), {
    target: { value: "CARD-REPEAT" },
  });
  fireEvent.click(save);
  await waitFor(() =>
    expect(service.astAction).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({
        action: "invalidate",
        analyzerCardId: "CARD-REPEAT",
      }),
      false,
    ),
  );
});

it("reloads the reagent lots after a control is recorded so a released lot can be picked", async () => {
  const qcView = {
    configured: true,
    canRecord: true,
    antibiotics: [{ id: "a", name: "Ampicillin" }],
    controlLots: [
      {
        id: "ecoli",
        label: "E. coli ATCC 25922",
        ranges: { a: { low: 1, high: 4 } },
      },
    ],
    lots: [],
    candidateLots: [],
    controls: [],
  };
  const service = {
    getAstWorkspace: vi.fn(() => Promise.resolve(workspace())),
    astAction: vi.fn(),
    getReagentLotOverview: vi
      .fn()
      .mockResolvedValue({ requirements: [], usages: [] }),
    getAstQc: vi.fn().mockResolvedValue(qcView),
    recordAstQc: vi.fn().mockResolvedValue(qcView),
  };
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseAstWorkspace
        detail={{ id: "c1", canWrite: true, canValidate: true }}
        service={service}
      />
    </IntlProvider>,
  );
  fireEvent.click(
    await screen.findByRole("button", { name: "Record control result" }),
  );
  const dialog = await screen.findByRole("dialog", {
    name: "Record control result",
  });
  fireEvent.change(within(dialog).getByLabelText("Control lot"), {
    target: { value: "ecoli" },
  });
  fireEvent.change(within(dialog).getByLabelText("Measured value Ampicillin"), {
    target: { value: "2" },
  });
  const lotLoads = service.getReagentLotOverview.mock.calls.length;
  fireEvent.click(within(dialog).getByRole("button", { name: "Record" }));
  await waitFor(() => expect(service.recordAstQc).toHaveBeenCalled());
  await waitFor(() =>
    expect(service.getReagentLotOverview.mock.calls.length).toBeGreaterThan(
      lotLoads,
    ),
  );
});

it("reloads every run's QC after a control is recorded so a shared lot shows its new status", async () => {
  const twoRuns = () => {
    const data = workspace();
    data.isolates[0].runs.push({ ...data.isolates[0].runs[0], id: "run2" });
    return data;
  };
  let released = false;
  const qcView = (runId) => ({
    configured: true,
    canRecord: runId === "run",
    antibiotics: [{ id: "a", name: "Ampicillin" }],
    controlLots: [
      {
        id: "ecoli",
        label: "E. coli ATCC 25922",
        ranges: { a: { low: 1, high: 4 } },
      },
    ],
    lots: [
      {
        id: 7,
        lotNumber: "LOT-7",
        itemName: "AST cards",
        qcStatus: released ? "PASSED" : "PENDING",
      },
    ],
    candidateLots: [],
    controls: [],
  });
  const service = {
    getAstWorkspace: vi.fn(() => Promise.resolve(twoRuns())),
    astAction: vi.fn(),
    getReagentLotOverview: vi
      .fn()
      .mockResolvedValue({ requirements: [], usages: [] }),
    getAstQc: vi.fn((caseId, runId) => Promise.resolve(qcView(runId))),
    recordAstQc: vi.fn(() => {
      released = true;
      return Promise.resolve(qcView("run"));
    }),
  };
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseAstWorkspace
        detail={{ id: "c1", canWrite: true, canValidate: true }}
        service={service}
      />
    </IntlProvider>,
  );
  fireEvent.click(
    await screen.findByRole("button", { name: "Record control result" }),
  );
  const dialog = await screen.findByRole("dialog", {
    name: "Record control result",
  });
  fireEvent.change(within(dialog).getByLabelText("Control lot"), {
    target: { value: "ecoli" },
  });
  fireEvent.change(within(dialog).getByLabelText("Measured value Ampicillin"), {
    target: { value: "2" },
  });
  fireEvent.click(within(dialog).getByRole("button", { name: "Record" }));
  const otherRun = screen.getAllByRole("region", { name: "Run QC" })[1];
  expect(await within(otherRun).findByText("QC passed")).toBeInTheDocument();
});

it("says a failing QC control holds validation until its NCE is closed", async () => {
  const service = show(workspace("IN_PROGRESS"));
  service.astAction.mockRejectedValue({ response: { message: "AST_QC_HOLD" } });
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.review") }),
  );
  fireEvent.click(
    within(screen.getByRole("dialog")).getByRole("button", {
      name: t("save"),
      exact: true,
    }),
  );
  expect(
    await within(screen.getByRole("dialog")).findByText(
      "A failing AST control covers this run. Close its nonconformity before validating.",
    ),
  ).toBeInTheDocument();
});
it("explains a validation blocker and clears it when another action opens", async () => {
  const service = show(workspace("IN_PROGRESS"));
  service.astAction.mockRejectedValue({
    response: { message: "AST_NO_BREAKPOINT_UNRESOLVED" },
  });
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.review") }),
  );
  fireEvent.click(
    within(screen.getByRole("dialog")).getByRole("button", {
      name: t("save"),
      exact: true,
    }),
  );
  const message =
    messages["microbiology.m6.error.AST_NO_BREAKPOINT_UNRESOLVED"];
  expect(
    await within(screen.getByRole("dialog")).findByText(message),
  ).toBeInTheDocument();
  fireEvent.click(
    within(screen.getByRole("dialog")).getByRole("button", {
      name: t("cancel"),
      exact: true,
    }),
  );
  const run = screen.getByTestId("ast-run-run");
  const drug = within(run).getByRole("row", { name: /Ampicillin/ });
  fireEvent.click(
    within(drug).getByRole("button", { name: t("action.reading") }),
  );
  expect(screen.queryByText(message)).not.toBeInTheDocument();
});
it("returns focus to Enter reading after the reading is saved", async () => {
  show(workspace("IN_PROGRESS"));
  const run = await screen.findByTestId("ast-run-run");
  const drug = within(run).getByRole("row", { name: /Ampicillin/ });
  const opener = within(drug).getByRole("button", {
    name: t("action.reading"),
  });
  opener.focus();
  fireEvent.click(opener);
  const dialog = screen.getByRole("dialog");
  fireEvent.change(within(dialog).getByLabelText(t("raw")), {
    target: { value: "4" },
  });
  const save = within(dialog).getByRole("button", {
    name: t("save"),
    exact: true,
  });
  save.focus();
  fireEvent.click(save);
  await waitFor(() =>
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument(),
  );
  await waitFor(() => expect(opener).toHaveFocus());
});
it("lands focus on the case's current step without scrolling when Validate run is gone after the save", async () => {
  const step = document.createElement("p");
  step.id = CASE_CURRENT_STEP;
  step.tabIndex = -1;
  document.body.append(step);
  const focus = vi.spyOn(step, "focus");
  const service = show(workspace("IN_PROGRESS"));
  service.astAction.mockResolvedValue(workspace("REVIEWED"));
  const opener = await screen.findByRole("button", {
    name: t("action.review"),
  });
  opener.focus();
  fireEvent.click(opener);
  const save = within(screen.getByRole("dialog")).getByRole("button", {
    name: t("save"),
    exact: true,
  });
  save.focus();
  fireEvent.click(save);
  await waitFor(() => expect(step).toHaveFocus());
  expect(focus).toHaveBeenCalledWith({ preventScroll: true });
  step.remove();
});
it("keeps focus inside the dialog when validation is refused", async () => {
  const service = show(workspace("IN_PROGRESS"));
  service.astAction.mockRejectedValue({
    response: { message: "AST_ORDERED_RESULTS_INCOMPLETE" },
  });
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.review") }),
  );
  const dialog = screen.getByRole("dialog");
  fireEvent.click(
    within(dialog).getByRole("button", { name: t("save"), exact: true }),
  );
  await within(dialog).findByText(
    messages["microbiology.m6.error.AST_ORDERED_RESULTS_INCOMPLETE"],
  );
  await waitFor(() =>
    expect(
      within(dialog).getByRole("button", { name: t("cancel"), exact: true }),
    ).toHaveFocus(),
  );
});

it("keeps Save off on a retest of a run with a legacy unspecified technique until one is chosen", async () => {
  const data = workspace();
  data.isolates[0].runs[0].technique = "LEGACY_UNSPECIFIED_MIC";
  show(data);
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.retest") }),
  );
  const modal = screen.getByRole("dialog");
  fireEvent.change(
    within(modal).getByLabelText(t("reason"), { exact: false }),
    { target: { value: "Fresh inoculum" } },
  );
  const save = within(modal).getByRole("button", {
    name: t("save"),
    exact: true,
  });
  expect(save).toBeDisabled();
  fireEvent.change(
    within(modal).getByLabelText(t("technique"), { exact: false }),
    { target: { value: "DISK_DIFFUSION" } },
  );
  expect(save).toBeEnabled();
});

it("repeats a chosen antibiotic without silently ordering the whole panel", async () => {
  const service = show(workspace());
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.retest") }),
  );
  const modal = screen.getByRole("dialog");
  fireEvent.change(
    within(modal).getByLabelText(messages["microbiology.ast.attemptScope"]),
    { target: { value: "b" } },
  );
  fireEvent.change(
    within(modal).getByLabelText(t("reason"), { exact: false }),
    {
      target: { value: "Confirm the discordant agent" },
    },
  );
  fireEvent.click(
    within(modal).getByRole("button", { name: t("save"), exact: true }),
  );
  await waitFor(() =>
    expect(service.astAction).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({
        action: "retest",
        orderedAntibioticIds: ["b"],
        reason: "Confirm the discordant agent",
      }),
      false,
    ),
  );
});

it("lets Results users save a manual reading without requesting the analyzer list", async () => {
  const data = workspace("IN_PROGRESS");
  const service = {
    getAstWorkspace: vi.fn().mockResolvedValue(data),
    astAction: vi.fn().mockResolvedValue(data),
    getReagentLotOverview: vi
      .fn()
      .mockResolvedValue({ requirements: [], usages: [] }),
    getAnalyzers: vi.fn().mockRejectedValue(new Error("Forbidden")),
    getIsolateOptions: vi.fn().mockResolvedValue({ referralOrganizations: [] }),
  };
  render(
    <IntlProvider locale="en" messages={messages}>
      <UserSessionDetailsContext.Provider
        value={{ userSessionDetails: { roles: ["Results"] } }}
      >
        <CaseAstWorkspace
          detail={{ id: "c1", canWrite: true, canValidate: false }}
          service={service}
        />
      </UserSessionDetailsContext.Provider>
    </IntlProvider>,
  );
  fireEvent.click(
    (await screen.findAllByRole("button", { name: t("action.reading") }))[0],
  );
  const dialog = screen.getByRole("dialog");
  fireEvent.change(within(dialog).getByLabelText(t("raw")), {
    target: { value: "4" },
  });
  fireEvent.click(
    within(dialog).getByRole("button", { name: t("save"), exact: true }),
  );
  await waitFor(() =>
    expect(service.astAction).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({ action: "reading" }),
      false,
    ),
  );
  expect(service.getAnalyzers).not.toHaveBeenCalled();
  expect(screen.queryByText(t("saveError"))).not.toBeInTheDocument();
  await waitFor(() =>
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument(),
  );
  fireEvent.click(
    screen.getByRole("button", { name: t("action.start"), exact: true }),
  );
  expect(
    within(screen.getByRole("dialog")).queryByRole("option", {
      name: messages["microbiology.ast.entryMode.analyzer"],
    }),
  ).not.toBeInTheDocument();
  expect(
    within(screen.getByRole("dialog")).getByRole("option", {
      name: messages["microbiology.ast.entryMode.manual"],
    }),
  ).toBeInTheDocument();
});

it("an instrument run replaced at another laboratory asks for no replacement card", async () => {
  const data = workspace("QC_FAILED");
  data.isolates[0].runs[0].analyzerInstrumentId = "instrument";
  const service = show(data);
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.invalidate") }),
  );
  const modal = screen.getByRole("dialog");
  fireEvent.change(
    within(modal).getByLabelText(t("reason"), { exact: false }),
    { target: { value: "Failed QC" } },
  );
  await within(modal).findByRole("option", { name: "QMRL" });
  fireEvent.change(
    within(modal).getByLabelText(messages["order.tests.testedElsewhere.lab"]),
    { target: { value: "7" } },
  );
  expect(within(modal).queryByLabelText(t("replacementCard"))).toBeNull();
  fireEvent.click(
    within(modal).getByRole("button", { name: t("save"), exact: true }),
  );
  await waitFor(() =>
    expect(service.astAction).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({ action: "invalidate", performingLabId: "7" }),
      false,
    ),
  );
});

it("a run started at another laboratory offers no analyzer entry", async () => {
  const data = workspace("IN_PROGRESS");
  data.isolates[0].defaultPanelId = "panel";
  data.isolates[0].panels = [{ id: "panel", label: "Routine panel" }];
  data.isolates[0].assignments = [
    { panelId: "panel", provenance: "ORGANISM_DEFAULT" },
  ];
  const service = {
    getAstWorkspace: vi.fn().mockResolvedValue(data),
    astAction: vi.fn().mockResolvedValue(data),
    getAnalyzers: vi
      .fn()
      .mockResolvedValue([{ id: "instrument", name: "Instrument" }]),
    getIsolateOptions: vi.fn().mockResolvedValue({
      referralOrganizations: [{ id: "7", value: "QMRL" }],
    }),
  };
  render(
    <IntlProvider locale="en" messages={messages}>
      <UserSessionDetailsContext.Provider
        value={{ userSessionDetails: { roles: ["Analyser Import"] } }}
      >
        <CaseAstWorkspace
          detail={{ id: "c1", canWrite: true }}
          service={service}
        />
      </UserSessionDetailsContext.Provider>
    </IntlProvider>,
  );
  await waitFor(() => expect(service.getAnalyzers).toHaveBeenCalled());
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.start"), exact: true }),
  );
  const modal = screen.getByRole("dialog");
  fireEvent.change(
    within(modal).getByLabelText(t("technique"), { exact: false }),
    { target: { value: "BROTH_MICRODILUTION" } },
  );
  fireEvent.change(
    within(modal).getByLabelText(t("clinicalContext"), { exact: false }),
    { target: { value: "MENINGITIS" } },
  );
  fireEvent.change(
    within(modal).getByLabelText(messages["microbiology.ast.entryMode"]),
    { target: { value: "ANALYZER" } },
  );
  fireEvent.change(
    within(modal).getByLabelText(messages["microbiology.ast.analyzer"]),
    { target: { value: "instrument" } },
  );
  await within(modal).findByRole("option", { name: "QMRL" });
  fireEvent.change(
    within(modal).getByLabelText(messages["order.tests.testedElsewhere.lab"]),
    { target: { value: "7" } },
  );
  expect(
    within(modal).queryByLabelText(messages["microbiology.ast.cardId"]),
  ).toBeNull();
  expect(
    within(modal).queryByRole("option", {
      name: messages["microbiology.ast.entryMode.analyzer"],
    }),
  ).toBeNull();
  fireEvent.click(
    within(modal).getByRole("button", { name: t("save"), exact: true }),
  );
  await waitFor(() =>
    expect(service.astAction).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({
        action: "start",
        performingLabId: "7",
        awaitAnalyzerResults: false,
        analyzerInstrumentId: "",
      }),
      false,
    ),
  );
});

it("loads analyzer choices when the session has analyzer import rights", async () => {
  const service = {
    getAstWorkspace: vi.fn().mockResolvedValue(workspace()),
    getAnalyzers: vi
      .fn()
      .mockResolvedValue([{ id: "instrument", name: "Instrument" }]),
    getIsolateOptions: vi.fn().mockResolvedValue({ referralOrganizations: [] }),
  };
  render(
    <IntlProvider locale="en" messages={messages}>
      <UserSessionDetailsContext.Provider
        value={{ userSessionDetails: { roles: ["Analyser Import"] } }}
      >
        <CaseAstWorkspace
          detail={{ id: "c1", canWrite: true }}
          service={service}
        />
      </UserSessionDetailsContext.Provider>
    </IntlProvider>,
  );
  await waitFor(() => expect(service.getAnalyzers).toHaveBeenCalled());
  fireEvent.click(
    screen.getByRole("button", { name: t("action.start"), exact: true }),
  );
  expect(
    within(screen.getByRole("dialog")).getByRole("option", {
      name: messages["microbiology.ast.entryMode.analyzer"],
    }),
  ).toBeInTheDocument();
});

it("closes an editor and disables mutations when entering reviewed mode", async () => {
  const data = workspace();
  const service = {
    getAstWorkspace: vi.fn().mockResolvedValue(data),
    astAction: vi.fn(),
  };
  const view = (readOnly) => (
    <IntlProvider locale="en" messages={messages}>
      <CaseAstWorkspace
        detail={{ id: "c1", canWrite: true, canValidate: true }}
        service={service}
        readOnly={readOnly}
      />
    </IntlProvider>
  );
  const { rerender } = render(view(false));
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.select") }),
  );
  expect(screen.getByRole("dialog")).toBeInTheDocument();
  rerender(view(true));
  expect(await screen.findByText("Ampicillin")).toBeInTheDocument();
  expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  for (const action of [
    "assign",
    "start",
    "select",
    "repeat",
    "retest",
    "reading",
    "review",
  ])
    expect(
      screen.queryByRole("button", { name: t(`action.${action}`) }),
    ).not.toBeInTheDocument();
  expect(service.astAction).not.toHaveBeenCalled();
  rerender(view(false));
  expect(
    await screen.findByRole("button", { name: t("action.select") }),
  ).toBeEnabled();
});

it.each([
  [true, false, "REVIEWED", true],
  [false, false, "REVIEWED", false],
  [true, true, "REVIEWED", false],
  [true, false, "IN_PROGRESS", false],
])(
  "consumes a routed new attempt with write=%s readOnly=%s status=%s",
  async (canWrite, readOnly, status, opens) => {
    const consumed = vi.fn();
    const service = {
      getAstWorkspace: vi.fn().mockResolvedValue(workspace(status)),
      astAction: vi.fn().mockResolvedValue(workspace()),
      getIsolateOptions: vi.fn().mockResolvedValue({}),
    };
    render(
      <IntlProvider locale="en" messages={messages}>
        <CaseAstWorkspace
          detail={{ id: "c1", canWrite, canValidate: true }}
          service={service}
          readOnly={readOnly}
          entryAction="new-ast-attempt"
          selectedRunId="run"
          onEntryActionConsumed={consumed}
        />
      </IntlProvider>,
    );
    await waitFor(() => expect(consumed).toHaveBeenCalledTimes(1));
    if (!opens) {
      expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
      return;
    }
    const dialog = screen.getByRole("dialog");
    fireEvent.change(
      within(dialog).getByLabelText(messages["microbiology.ast.attemptType"]),
      { target: { value: "retest" } },
    );
    fireEvent.change(
      within(dialog).getByLabelText(t("reason"), { exact: false }),
      {
        target: { value: "Confirm susceptibility" },
      },
    );
    fireEvent.click(
      within(dialog).getByRole("button", { name: t("save"), exact: true }),
    );
    await waitFor(() =>
      expect(service.astAction).toHaveBeenCalledWith(
        "c1",
        expect.objectContaining({
          action: "retest",
          runId: "run",
          isolateId: "i1",
        }),
        false,
      ),
    );
    expect(consumed).toHaveBeenCalledTimes(1);
  },
);
it("shows analyzer evidence and blocks validation until a QC hold is resolved", async () => {
  const data = workspace("QC_FAILED");
  const run = data.isolates[0].runs[0];
  Object.assign(run, {
    analyzerInstrumentId: "instrument-42",
    analyzerCardId: "card-42",
    analyzerSoftwareVersion: "2.1",
    instrumentQcReference: "qc-42",
  });
  run.readings[0].instrumentInterpretation = "RESISTANT";
  show(data);
  expect(await screen.findByText("Analyzer QC failed")).toBeInTheDocument();
  expect(screen.getByText("instrument-42")).toBeInTheDocument();
  expect(screen.getByText(/Card or panel card-42/)).toBeInTheDocument();
  expect(screen.getByText(/QC reference qc-42/)).toBeInTheDocument();
  expect(screen.getByText("Analyzer: Resistant")).toBeInTheDocument();
  expect(
    screen.queryByRole("button", { name: t("action.review") }),
  ).not.toBeInTheDocument();
  fireEvent.click(
    screen.getByRole("button", { name: t("action.qc-override") }),
  );
  expect(
    within(screen.getByRole("dialog")).getByRole("button", {
      name: t("save"),
      exact: true,
    }),
  ).toBeDisabled();
});

it.each([
  [{ configured: true, available: true, standardId: "eucast" }, "eucast"],
  [{ configured: false, available: false }, ""],
  [{ configured: true, available: false, standardId: "old" }, ""],
])(
  "uses the configured default and never guesses from a multi-standard list (%j)",
  async (defaultStandard, expected) => {
    const data = workspace();
    data.standards = [
      { id: "clsi", label: "CLSI 2026" },
      { id: "eucast", label: "EUCAST 2026-2026.1" },
    ];
    data.defaultStandard = defaultStandard;
    show(data);
    fireEvent.click(
      await screen.findByRole("button", { name: t("action.start") }),
    );
    expect(
      within(screen.getByRole("dialog")).getByLabelText(t("breakpoint"), {
        exact: false,
      }),
    ).toHaveValue(expected);
  },
);

const startDialog = async (
  provenance = "ORGANISM_DEFAULT",
  runs,
  technique = "BROTH_MICRODILUTION",
) => {
  const data = workspace("IN_PROGRESS");
  if (provenance === "ORGANISM_DEFAULT")
    data.isolates[0].defaultPanelId = "panel";
  data.isolates[0].panels = [{ id: "panel", label: "Routine panel" }];
  data.isolates[0].assignments = [{ panelId: "panel", provenance }];
  if (runs) data.isolates[0].runs = runs(data.isolates[0].runs[0]);
  const service = show(data);
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.start") }),
  );
  const modal = screen.getByRole("dialog");
  fireEvent.change(
    within(modal).getByLabelText(t("technique"), { exact: false }),
    { target: { value: technique } },
  );
  return {
    service,
    modal,
    indication: within(modal).getByLabelText(t("clinicalContext"), {
      exact: false,
    }),
    save: within(modal).getByRole("button", { name: t("save"), exact: true }),
  };
};

it("marks the panel, breakpoint standard and indication as required to start a run", async () => {
  const { modal } = await startDialog();
  const required = [
    "ast-clinical-context",
    "ast-panel",
    "ast-technique",
    "ast-standard",
  ];
  expect(
    Array.from(modal.querySelectorAll(".requiredlabel"), (marker) =>
      marker.closest("label").getAttribute("for"),
    ),
  ).toEqual(required);
  expect(
    Array.from(
      modal.querySelectorAll('[aria-required="true"]'),
      (field) => field.id,
    ),
  ).toEqual(required);
});

it("starts a run only after the technician picks a clinical indication", async () => {
  const { service, modal, indication, save } = await startDialog();
  expect(indication).toHaveValue("");
  expect(
    within(indication)
      .getAllByRole("option")
      .map((option) => option.textContent),
  ).toEqual([
    t("choose"),
    "Meningitis",
    "Endocarditis",
    "General breakpoints",
    "Not stated",
  ]);
  expect(save).toBeDisabled();
  fireEvent.change(indication, { target: { value: "MENINGITIS" } });
  expect(within(modal).queryByLabelText(t("reason"))).toBeNull();
  expect(save).toBeEnabled();
  fireEvent.click(save);
  await waitFor(() =>
    expect(service.astAction).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({
        action: "start",
        clinicalContext: "MENINGITIS",
      }),
      false,
    ),
  );
});

it("sends no indication when the technician picks Not stated", async () => {
  const { service, indication, save } = await startDialog();
  fireEvent.change(indication, { target: { value: "NOT_STATED" } });
  fireEvent.click(save);
  await waitFor(() =>
    expect(service.astAction).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({ action: "start", clinicalContext: "" }),
      false,
    ),
  );
});

it("shows each run's clinical indication", async () => {
  await startDialog("ORGANISM_DEFAULT", (run) => [
    { ...run, id: "r1", clinicalContext: "MENINGITIS" },
    { ...run, id: "r2", clinicalContext: "ENDOCARDITIS" },
    { ...run, id: "r3", clinicalContext: "NON_MENINGITIS" },
    { ...run, id: "r4" },
  ]);
  const indication = (run) =>
    within(screen.getByTestId(`ast-run-${run}`)).getByText(
      new RegExp(`^${t("clinicalContext")}:`),
    );
  expect(indication("r1")).toHaveTextContent(/: Meningitis$/);
  expect(indication("r2")).toHaveTextContent(/: Endocarditis$/);
  expect(indication("r3")).toHaveTextContent(/: General breakpoints$/);
  expect(indication("r4")).toHaveTextContent(/: Not stated$/);
});

it("asks for a panel adjustment reason only when the run does not use the organism default panel", async () => {
  const { modal, indication, save } = await startDialog("MANUAL");
  fireEvent.change(indication, { target: { value: "NON_MENINGITIS" } });
  expect(save).toBeDisabled();
  fireEvent.change(
    within(modal).getByLabelText(
      messages["microbiology.ast.panelAdjustmentReason"],
      { exact: false },
    ),
    { target: { value: "No default panel configured for this organism" } },
  );
  expect(save).toBeEnabled();
});

const adjustToAgents = async (names) => {
  const started = await startDialog();
  started.service.getAntibiotics = vi.fn().mockResolvedValue([
    { id: "a", name: "Amikacin" },
    { id: "g", name: "Gentamicin" },
  ]);
  started.service.getAstPanelAntibiotics = vi
    .fn()
    .mockResolvedValue([{ antibioticId: "g" }, { antibioticId: "a" }]);
  fireEvent.change(started.indication, { target: { value: "NON_MENINGITIS" } });
  fireEvent.click(
    within(started.modal).getByLabelText(
      messages["microbiology.ast.adjustPanel"],
    ),
  );
  await waitFor(() =>
    expect(
      started.modal.querySelector("#ast-ordered-agents-input"),
    ).not.toBeNull(),
  );
  fireEvent.click(started.modal.querySelector("#ast-ordered-agents-input"));
  for (const name of names)
    fireEvent.click(await screen.findByRole("option", { name }));
  return started;
};

it("asks no adjustment reason when the agents picked are the panel's own, and starts the panel unadjusted", async () => {
  const { service, modal, save } = await adjustToAgents([
    "Amikacin",
    "Gentamicin",
  ]);
  await waitFor(() =>
    expect(service.getAstPanelAntibiotics).toHaveBeenCalled(),
  );
  await waitFor(() => expect(save).toBeEnabled());
  expect(
    within(modal).queryByLabelText(
      messages["microbiology.ast.panelAdjustmentReason"],
      { exact: false },
    ),
  ).not.toBeInTheDocument();
  fireEvent.click(save);
  await waitFor(() =>
    expect(service.astAction).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({
        action: "start",
        orderedAntibioticIds: null,
      }),
      false,
    ),
  );
});

it("asks for an adjustment reason when the agents picked differ from the panel", async () => {
  const { modal, save } = await adjustToAgents(["Amikacin"]);
  await waitFor(() =>
    expect(
      within(modal).getByLabelText(
        messages["microbiology.ast.panelAdjustmentReason"],
        { exact: false },
      ),
    ).toBeInTheDocument(),
  );
  expect(save).toBeDisabled();
});

const defaultChanged = () => {
  const data = workspace("IN_PROGRESS");
  data.isolates[0].defaultPanelId = "current";
  data.isolates[0].panels = [
    { id: "older", label: "Older default v1" },
    { id: "current", label: "Current default v2" },
  ];
  data.isolates[0].assignments = [
    { panelId: "older", provenance: "ORGANISM_DEFAULT" },
  ];
  return data;
};

it("starts from the organism's current default panel, not an older default assignment", async () => {
  show(defaultChanged());
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.start") }),
  );
  const modal = screen.getByRole("dialog");
  const reason = messages["microbiology.ast.panelAdjustmentReason"];
  const panel = within(modal).getByLabelText(new RegExp(`^${t("panel")}`));
  expect(panel).toHaveValue("current");
  expect(
    within(modal).queryByLabelText(reason, { exact: false }),
  ).not.toBeInTheDocument();
  fireEvent.change(panel, {
    target: { value: "older" },
  });
  expect(
    within(modal).getByLabelText(reason, { exact: false }),
  ).toBeInTheDocument();
});

it.each([
  [
    "AST_PANEL_ADJUSTMENT_REASON_REQUIRED",
    "Give a reason for using a panel other than the organism's default panel.",
  ],
  [
    "AST_PANEL_ALREADY_ACTIVE",
    "This isolate already has a run on this panel. Repeat or cancel that run instead of starting another.",
  ],
  [
    "MICROBIOLOGY_PERFORMING_LAB",
    "Choose an active reference laboratory from the list.",
  ],
  [
    "MICROBIOLOGY_PERFORMING_LAB_REQUIRED",
    "Choose the reference laboratory this lab number belongs to.",
  ],
  [
    "MICROBIOLOGY_REFERENCE_LAB_NUMBER",
    "Keep the reference laboratory number to 80 characters or fewer.",
  ],
])("explains a run refused with %s", async (code, text) => {
  const service = show(defaultChanged());
  service.astAction.mockRejectedValue({ response: { message: code } });
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.start") }),
  );
  const modal = screen.getByRole("dialog");
  fireEvent.change(
    within(modal).getByLabelText(t("clinicalContext"), { exact: false }),
    { target: { value: "NON_MENINGITIS" } },
  );
  fireEvent.change(
    within(modal).getByLabelText(t("technique"), { exact: false }),
    { target: { value: "BROTH_MICRODILUTION" } },
  );
  fireEvent.click(
    within(modal).getByRole("button", { name: t("save"), exact: true }),
  );
  expect(await within(modal).findByText(text)).toBeInTheDocument();
});

const discordantRifampicin = () => {
  const data = workspace();
  data.dst = {
    classification: "DISCORDANT",
    drugs: [
      {
        antibioticId: "rif",
        label: "Rifampicin",
        interpretation: "DISCORDANT",
        discordant: true,
        evidenceFingerprint: "fp",
        evidence: [
          {
            source: "MOLECULAR",
            sourceId: "m1",
            interpretation: "RESISTANT",
          },
          {
            source: "PHENOTYPIC",
            sourceId: "p1",
            interpretation: "SUSCEPTIBLE",
          },
        ],
      },
    ],
  };
  return data;
};
const resolveDiscordance = async (service) => {
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.resolve") }),
  );
  const modal = screen.getByRole("dialog");
  fireEvent.change(
    within(modal).getByLabelText(t("reason"), { exact: false }),
    {
      target: { value: "Reference laboratory confirmed resistance" },
    },
  );
  const save = within(modal).getByRole("button", {
    name: t("save"),
    exact: true,
  });
  expect(within(modal).getByLabelText(/^Interpretation/)).toHaveValue("");
  expect(save).toBeDisabled();
  fireEvent.change(within(modal).getByLabelText(/^Interpretation/), {
    target: { value: "RESISTANT" },
  });
  fireEvent.click(save);
  await waitFor(() => expect(service.resolveDst).toHaveBeenCalledTimes(1));
  return modal;
};

it("resolves a discordant drug with only the resolution fields", async () => {
  const service = show(discordantRifampicin());
  service.resolveDst = vi.fn().mockResolvedValue({});
  await resolveDiscordance(service);
  expect(service.resolveDst).toHaveBeenCalledWith("c1", {
    antibioticId: "rif",
    evidenceFingerprint: "fp",
    interpretation: "RESISTANT",
    reason: "Reference laboratory confirmed resistance",
  });
});

it("explains a resolution rejected because the DST evidence changed", async () => {
  const service = show(discordantRifampicin());
  service.resolveDst = vi.fn().mockRejectedValue({
    response: {
      error: "MICROBIOLOGY_AST_CONFLICT",
      message: "DST_EVIDENCE_CHANGED",
    },
  });
  const modal = await resolveDiscordance(service);
  const message = messages["microbiology.m6.error.DST_EVIDENCE_CHANGED"];
  expect(message).toBeDefined();
  expect(await within(modal).findByText(message)).toBeInTheDocument();
});

it("cancels a run started by mistake with a recorded reason", async () => {
  const data = workspace("AWAITING_RESULTS");
  data.isolates[0].runs[0].readings = [];
  const service = show(data);
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.cancel") }),
  );
  const modal = screen.getByRole("dialog");
  const cancelRun = within(modal).getByRole("button", {
    name: t("action.cancel"),
  });
  expect(cancelRun).toBeDisabled();
  fireEvent.change(
    within(modal).getByLabelText(t("reason"), { exact: false }),
    {
      target: { value: "Started on the wrong isolate" },
    },
  );
  fireEvent.click(cancelRun);
  await waitFor(() =>
    expect(service.astAction).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({
        action: "cancel",
        isolateId: "i1",
        runId: "run",
        reason: "Started on the wrong isolate",
      }),
      false,
    ),
  );
});

it("explains a run that can no longer be cancelled", async () => {
  const data = workspace("AWAITING_RESULTS");
  data.isolates[0].runs[0].readings = [];
  const service = show(data);
  service.astAction.mockRejectedValue({
    response: { message: "AST_RUN_CANNOT_BE_CANCELLED" },
  });
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.cancel") }),
  );
  const modal = screen.getByRole("dialog");
  fireEvent.change(
    within(modal).getByLabelText(t("reason"), { exact: false }),
    {
      target: { value: "Started on the wrong isolate" },
    },
  );
  fireEvent.click(
    within(modal).getByRole("button", { name: t("action.cancel") }),
  );
  const message = messages["microbiology.m6.error.AST_RUN_CANNOT_BE_CANCELLED"];
  expect(message).toBeDefined();
  expect(await within(modal).findByText(message)).toBeInTheDocument();
  expect(screen.getAllByText(message)).toHaveLength(1);
});

it("the cancel-run dialog keeps the run unless Cancel run is chosen", async () => {
  const data = workspace("AWAITING_RESULTS");
  data.isolates[0].runs[0].readings = [];
  const service = show(data);
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.cancel") }),
  );
  const modal = screen.getByRole("dialog");
  expect(
    within(modal).queryByRole("button", { name: t("save"), exact: true }),
  ).not.toBeInTheDocument();
  fireEvent.click(within(modal).getByRole("button", { name: t("keepRun") }));
  await waitFor(() =>
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument(),
  );
  expect(service.astAction).not.toHaveBeenCalled();
});

it("a reading request does not carry the isolate's panel", async () => {
  const data = workspace("IN_PROGRESS");
  data.isolates[0].assignments = [
    { id: "as", panelId: "p1", label: "Panel v2", provenance: "MANUAL" },
  ];
  const service = show(data);
  fireEvent.click(
    (await screen.findAllByRole("button", { name: t("action.reading") }))[0],
  );
  const modal = screen.getByRole("dialog");
  fireEvent.change(within(modal).getByLabelText(t("raw")), {
    target: { value: "4" },
  });
  fireEvent.click(
    within(modal).getByRole("button", { name: t("save"), exact: true }),
  );
  await waitFor(() => expect(service.astAction).toHaveBeenCalledTimes(1));
  expect(service.astAction.mock.calls[0][1]).toEqual(
    expect.objectContaining({ action: "reading", runId: "run" }),
  );
  expect(service.astAction.mock.calls[0][1]).not.toHaveProperty("panelId");
});

it("names the panel version each run used", async () => {
  const data = workspace();
  data.isolates[0].runs[0].panelLabel = "Enterobacterales v3";
  show(data);
  expect(
    await screen.findByText(`${t("panel")}: Enterobacterales v3`),
  ).toBeInTheDocument();
});

it("a cancelled run's report ticks cannot be changed", async () => {
  const data = ticks();
  data.isolates[0].runs[0].status = "CANCELLED";
  show(data);
  expect(
    await screen.findByRole("checkbox", { name: "Report Ampicillin" }),
  ).toBeDisabled();
});

it("explains a report tick refused because the run closed meanwhile", async () => {
  const service = show(ticks());
  service.astAction.mockRejectedValue({
    response: { message: "AST_RUN_NOT_EDITABLE" },
  });
  fireEvent.click(
    await screen.findByRole("checkbox", { name: "Report Ampicillin" }),
  );
  expect(
    await screen.findByText(
      "This run is cancelled, invalidated, or needs repeating, so it can no longer be changed. Reload the case to see its current state.",
    ),
  ).toBeInTheDocument();
});

it("explains a resolution the server rejects as invalid", async () => {
  const service = show(discordantRifampicin());
  service.resolveDst = vi.fn().mockRejectedValue({
    response: { message: "DST_RESOLUTION_INVALID" },
  });
  const modal = await resolveDiscordance(service);
  const message = messages["microbiology.m6.error.DST_RESOLUTION_INVALID"];
  expect(message).toBeDefined();
  expect(await within(modal).findByText(message)).toBeInTheDocument();
});

it("offers to discard an attempt in progress that already has readings", async () => {
  show(workspace("IN_PROGRESS"));
  expect(
    await screen.findByRole("button", { name: t("action.cancel") }),
  ).toBeInTheDocument();
});
const ticks = () => {
  const data = workspace("IN_PROGRESS");
  data.isolates[0].runs[0].orderedAntibiotics = [
    {
      antibioticId: "a",
      antibioticName: "Ampicillin",
      reportBehavior: "ALWAYS",
      reported: true,
      reportManual: false,
    },
    {
      antibioticId: "b",
      antibioticName: "Ceftriaxone",
      reportBehavior: "SUPPRESS_UNLESS_RESISTANT",
      reported: false,
      reportManual: false,
    },
  ];
  return data;
};
it("shows each drug's report tick with its reason only when the reason is not routine", async () => {
  show(ticks());
  expect(
    await screen.findByRole("checkbox", { name: "Report Ampicillin" }),
  ).toBeChecked();
  expect(
    screen.getByRole("checkbox", { name: "Report Ceftriaxone" }),
  ).not.toBeChecked();
  expect(screen.getByText("Reported only if resistant")).toBeInTheDocument();
  expect(screen.queryByText("Changed by staff")).not.toBeInTheDocument();
});
it("unticking a drug saves the report choice for that run", async () => {
  const service = show(ticks());
  fireEvent.click(
    await screen.findByRole("checkbox", { name: "Report Ampicillin" }),
  );
  await waitFor(() =>
    expect(service.astAction).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({
        action: "report",
        isolateId: "i1",
        runId: "run",
        antibioticId: "a",
        reported: false,
      }),
      false,
    ),
  );
});
it("a tick changed by hand says so and can be reset to the defaults", async () => {
  const data = ticks();
  const drugs = data.isolates[0].runs[0].orderedAntibiotics;
  drugs[1] = { ...drugs[1], reported: true, reportManual: true };
  const service = show(data);
  expect(await screen.findByText("Changed by staff")).toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: "Reset report choices" }));
  await waitFor(() =>
    expect(service.astAction).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({ action: "report-reset", isolateId: "i1" }),
      false,
    ),
  );
});
it("readers see report ticks they cannot change", async () => {
  const data = ticks();
  const drugs = data.isolates[0].runs[0].orderedAntibiotics;
  drugs[0] = { ...drugs[0], reportManual: true };
  show(data, { canWrite: false, canValidate: false });
  expect(
    await screen.findByRole("checkbox", { name: "Report Ampicillin" }),
  ).toBeDisabled();
  expect(
    screen.queryByRole("button", { name: "Reset report choices" }),
  ).not.toBeInTheDocument();
});
it("shows a drug's report tick only on the run whose reading is chosen for the report", async () => {
  const data = ticks();
  const first = data.isolates[0].runs[0];
  data.isolates[0].choices = [{ antibioticId: "b", readingId: "r-b" }];
  data.isolates[0].runs.push({
    ...first,
    id: "retest",
    orderedAntibiotics: first.orderedAntibiotics.map((agent) => ({
      ...agent,
    })),
    readings: [reading("r-a2", "a", 4), reading("r-b2", "b", 4)],
  });
  show(data);
  const name = (agent) => ({ name: `Report ${agent}`, hidden: true });
  await screen.findAllByRole("checkbox", name("Ampicillin"));
  expect(screen.getAllByRole("checkbox", name("Ceftriaxone"))).toHaveLength(1);
  expect(screen.getAllByRole("checkbox", name("Ampicillin"))).toHaveLength(2);
});
it("says when a reporting rule leaves a drug off the report", async () => {
  const data = ticks();
  const drugs = data.isolates[0].runs[0].orderedAntibiotics;
  drugs[0] = { ...drugs[0], reportBehavior: "DONT_REPORT", reported: false };
  show(data);
  expect(
    await screen.findByText("Not reported by a reporting rule"),
  ).toBeInTheDocument();
});
it("shows a reporting rule's note under its drug, tagged as coming from the rule", async () => {
  const data = ticks();
  const drugs = data.isolates[0].runs[0].orderedAntibiotics;
  drugs[0] = { ...drugs[0], ruleNote: "Consider meropenem" };
  show(data);
  expect(await screen.findByText("Consider meropenem")).toBeInTheDocument();
  expect(screen.getByText("From rule")).toBeInTheDocument();
});

it("marks an expert rule override and asks for the identification to be checked", async () => {
  const data = ticks();
  const run = data.isolates[0].runs[0];
  run.intrinsicContradiction = true;
  run.readings[0] = {
    ...run.readings[0],
    interpretation: "SUSCEPTIBLE",
    overrideInterpretation: "RESISTANT",
    overrideRuleId: "rule-1",
    overrideReason: "Expert rule: Klebsiella, Ampicillin always R",
  };
  show(data);
  expect(await screen.findByText("Expert rule")).toBeInTheDocument();
  expect(
    screen.getByText(
      "A measured result contradicts an expected resistance. Check the identification, then confirm it before review.",
    ),
  ).toBeInTheDocument();
  fireEvent.click(
    screen.getByRole("button", { name: "Confirm identification" }),
  );
  expect(
    await screen.findByRole("dialog", { name: "Confirm identification" }),
  ).toBeInTheDocument();
});

it("words an expert rule override from the rule, not from the stored audit reason", async () => {
  const data = ticks();
  const run = data.isolates[0].runs[0];
  run.readings[0] = {
    ...run.readings[0],
    interpretation: "SUSCEPTIBLE",
    overrideInterpretation: "RESISTANT",
    overrideRuleId: "rule-1",
    overrideRuleVersion: 2,
    overrideReason: "Expert rule: Klebsiella, Ampicillin always R",
  };
  show(data);
  expect(
    await screen.findByText(
      "Escherichia coli is always resistant to Ampicillin",
    ),
  ).toBeInTheDocument();
  expect(screen.getByText("Expert rule (v2)")).toBeInTheDocument();
  expect(
    screen.queryByText("Expert rule: Klebsiella, Ampicillin always R"),
  ).not.toBeInTheDocument();
});
it("keeps the AST action Save disabled while the browser is offline", async () => {
  const onLine = vi
    .spyOn(window.navigator, "onLine", "get")
    .mockReturnValue(false);
  try {
    const { indication, save } = await startDialog();
    fireEvent.change(indication, { target: { value: "MENINGITIS" } });
    expect(save).toBeDisabled();
  } finally {
    onLine.mockRestore();
  }
});
it("keeps the report ticks and the reset disabled while the browser is offline", async () => {
  const onLine = vi
    .spyOn(window.navigator, "onLine", "get")
    .mockReturnValue(false);
  try {
    const data = ticks();
    data.isolates[0].runs[0].orderedAntibiotics[0].reportManual = true;
    show(data);
    expect(
      await screen.findByRole("checkbox", { name: "Report Ampicillin" }),
    ).toBeDisabled();
    expect(
      screen.getByRole("button", { name: t("action.report-reset") }),
    ).toBeDisabled();
  } finally {
    onLine.mockRestore();
  }
});
it("says the AST section could not be loaded instead of a save failure", async () => {
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseAstWorkspace
        detail={{ id: "c1", canWrite: true, canValidate: true }}
        service={{
          getAstWorkspace: vi.fn().mockRejectedValue(new Error("offline")),
        }}
      />
    </IntlProvider>,
  );
  expect(
    await screen.findByText("Unable to load microbiology case"),
  ).toBeInTheDocument();
  expect(screen.queryByText(t("saveError"))).toBeNull();
});
it("says the reagent lots could not be loaded instead of offering none", async () => {
  getFromOpenElisServer.mockImplementation((url, callback) =>
    callback(undefined),
  );
  try {
    const data = workspace("IN_PROGRESS");
    data.isolates[0].defaultPanelId = "panel";
    data.isolates[0].panels = [{ id: "panel", label: "Routine panel" }];
    render(
      <IntlProvider locale="en" messages={messages}>
        <CaseAstWorkspace
          detail={{ id: "c1", canWrite: true, canValidate: true }}
          service={{
            ...MicrobiologyService,
            getAstWorkspace: vi.fn().mockResolvedValue(data),
            getIsolateOptions: vi.fn().mockResolvedValue({}),
          }}
        />
      </IntlProvider>,
    );
    fireEvent.click(
      await screen.findByRole("button", { name: t("action.start") }),
    );
    const dialog = screen.getByRole("dialog");
    expect(
      await within(dialog).findByText(messages["microbiology.case.loadError"]),
    ).toBeInTheDocument();
    expect(
      within(dialog).queryByText(messages["microbiology.reagentLots.empty"]),
    ).toBeNull();
  } finally {
    getFromOpenElisServer.mockReset();
  }
});
it("names a susceptible-dose dependent reading and keeps the override choices to S, I and R", async () => {
  const data = workspace("IN_PROGRESS");
  data.isolates[0].runs[0].readings[0].interpretation =
    "SUSCEPTIBLE_DOSE_DEPENDENT";
  data.isolates[0].runs[0].readings[0].instrumentInterpretation =
    "SUSCEPTIBLE_DOSE_DEPENDENT";
  show(data);
  expect(
    (await screen.findAllByText(/Susceptible-dose dependent/)).length,
  ).toBeGreaterThan(0);
  expect(document.body).not.toHaveTextContent(/SUSCEPTIBLE_DOSE_DEPENDENT/);
  fireEvent.click(
    (await screen.findAllByRole("button", { name: t("action.override") }))[0],
  );
  expect(
    within(within(screen.getByRole("dialog")).getByLabelText(/^Interpretation/))
      .getAllByRole("option")
      .map((option) => option.value),
  ).toEqual(["", "SUSCEPTIBLE", "INTERMEDIATE", "RESISTANT"]);
});

it("marks a manual reading entered in error with a required reason", async () => {
  const data = workspace("IN_PROGRESS");
  data.isolates[0].runs[0].readings = [
    { ...reading("r-a", "a", 44), source: "MANUAL_ENTRY" },
    { ...reading("r-b", "b", 2), source: "ANALYZER_AUTO" },
  ];
  const service = show(data);
  const actions = await screen.findAllByRole("button", {
    name: t("action.entered-in-error"),
  });
  expect(actions).toHaveLength(1);
  fireEvent.click(actions[0]);
  const modal = screen.getByRole("dialog");
  const reason = within(modal).getByLabelText(/^Reason/);
  expect(reason).toHaveAttribute("aria-required", "true");
  const save = within(modal).getByRole("button", {
    name: t("save"),
    exact: true,
  });
  expect(save).toBeDisabled();
  fireEvent.change(reason, { target: { value: "Typed 44 instead of 4" } });
  fireEvent.click(save);
  await waitFor(() =>
    expect(service.astAction).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({
        action: "entered-in-error",
        readingId: "r-a",
        reason: "Typed 44 instead of 4",
      }),
      false,
    ),
  );
});

it("keeps a reading entered in error in the run history, struck through with its reason", async () => {
  const data = workspace("IN_PROGRESS");
  data.isolates[0].runs[0].history = [
    {
      ...reading("r-x", "a", 44),
      enteredInErrorReason: "Typed 44 instead of 4",
      enteredInErrorByDisplay: "Lab Tech",
      enteredInErrorAt: "2026-10-01T11:00:00Z",
    },
  ];
  show(data);
  fireEvent.click(await screen.findByText(t("history")));
  const entry = await screen.findByText(/Typed 44 instead of 4/);
  expect(entry).toHaveTextContent("Lab Tech");
  expect(entry).toHaveTextContent(/2026 \d\d:\d\d/);
  expect(entry.querySelector("s")).toHaveTextContent("Ampicillin: 44 ug/mL");
});

it("offers to mark a replaced manual reading entered in error from the run history", async () => {
  const data = workspace("IN_PROGRESS");
  const replaced = { ...reading("r-old", "a", 64), source: "MANUAL_ENTRY" };
  const current = { ...reading("r-new", "a", 4), source: "MANUAL_ENTRY" };
  data.isolates[0].runs[0].readings = [replaced, current];
  data.isolates[0].runs[0].history = [replaced, current];
  const service = show(data);
  fireEvent.click(await screen.findByText(t("history")));
  const row = screen.getByText(/Ampicillin: 64 ug\/mL/).parentElement;
  fireEvent.click(
    within(row).getByRole("button", { name: t("action.entered-in-error") }),
  );
  const modal = screen.getByRole("dialog");
  fireEvent.change(within(modal).getByLabelText(/^Reason/), {
    target: { value: "Typed 64 instead of 4" },
  });
  fireEvent.click(
    within(modal).getByRole("button", { name: t("save"), exact: true }),
  );
  await waitFor(() =>
    expect(service.astAction).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({
        action: "entered-in-error",
        readingId: "r-old",
      }),
      false,
    ),
  );
});

it("labels each run history reading the run no longer uses and keeps its interpretation secondary", async () => {
  const data = workspace("IN_PROGRESS");
  data.isolates[0].runs[0].history = [
    { ...reading("r-64", "a", 64), historyStatus: "VOIDED" },
    {
      ...reading("r-4", "a", 4),
      historyStatus: "ENTERED_IN_ERROR",
      enteredInErrorReason: "Wrong agent row",
      enteredInErrorByDisplay: "Lab Tech",
      enteredInErrorAt: "2026-10-01T11:00:00Z",
    },
    { ...reading("r-16", "b", 16), historyStatus: "REPLACED" },
    { ...reading("r-2", "b", 2), historyStatus: "CURRENT" },
  ];
  show(data);
  fireEvent.click(await screen.findByText(t("history")));
  const row = (text) => screen.getByText(text).closest("p");
  const susceptible = messages["microbiology.m6.interpretation.SUSCEPTIBLE"];

  expect(row(/Ampicillin: 64 ug\/mL/)).toHaveTextContent(
    t("historyStatus.VOIDED"),
  );
  expect(
    within(row(/Ampicillin: 64 ug\/mL/)).getByText(susceptible).tagName,
  ).toBe("SMALL");
  expect(row(/Ceftriaxone: 16 ug\/mL/)).toHaveTextContent(
    t("historyStatus.REPLACED"),
  );
  expect(
    within(row(/Ceftriaxone: 16 ug\/mL/)).getByText(susceptible).tagName,
  ).toBe("SMALL");
  const current = row(/Ceftriaxone: 2 ug\/mL/);
  expect(current).not.toHaveTextContent(t("historyStatus.VOIDED"));
  expect(current).not.toHaveTextContent(t("historyStatus.REPLACED"));
  expect(within(current).getByText(susceptible).tagName).not.toBe("SMALL");
  expect(row(/Wrong agent row/).querySelector("s")).toHaveTextContent(
    "Ampicillin: 4 ug/mL",
  );
});

it("shows a reading entered in error at its entry time before the time it was marked", async () => {
  const data = workspace("IN_PROGRESS");
  data.isolates[0].runs[0].history = [
    {
      ...reading("r-x", "a", 64),
      historyStatus: "ENTERED_IN_ERROR",
      enteredInErrorReason: "Wrong agent row",
      enteredInErrorByDisplay: "Lab Tech",
      enteredInErrorAt: "2026-10-01T11:00:00Z",
    },
  ];
  show(data);
  fireEvent.click(await screen.findByText(t("history")));
  const entry = (await screen.findByText(/Wrong agent row/)).textContent;
  const times = entry.match(/\d\d:\d\d/g);

  expect(times).toHaveLength(2);
  expect(entry.indexOf(times[0])).toBeLessThan(
    entry.indexOf(t("enteredInError")),
  );
  expect(times[0] < times[1]).toBe(true);
});

it("names the attempt that is reported on a validated repeat's row", async () => {
  const data = workspace();
  const isolate = data.isolates[0];
  isolate.choices = [{ antibioticId: "a", readingId: "r-a" }];
  isolate.runs.push({
    ...isolate.runs[0],
    id: "repeat",
    attemptType: "REPEAT",
    orderedAntibiotics: [{ antibioticId: "a", antibioticName: "Ampicillin" }],
    readings: [reading("r-a2", "a", 64)],
  });
  show(data);

  const repeat = await screen.findByTestId("ast-run-repeat");
  expect(
    within(repeat).getByRole("row", { name: /Ampicillin/ }),
  ).toHaveTextContent("Attempt 1");
});

const runHeading = (id) =>
  within(screen.getByTestId(`ast-run-${id}`)).getAllByRole("button")[0];

it("keeps a single run's header free of an attempt number", async () => {
  show(workspace());
  await screen.findByTestId("ast-run-run");
  expect(runHeading("run")).not.toHaveTextContent("Attempt");
});

it("names the attempt in each run's header when the isolate has a repeat", async () => {
  const data = workspace();
  data.isolates[0].runs.push({
    ...data.isolates[0].runs[0],
    id: "repeat",
    attemptType: "REPEAT",
  });
  show(data);
  await screen.findByTestId("ast-run-repeat");
  expect(runHeading("run")).toHaveTextContent(/^Attempt 1 · /);
  expect(runHeading("repeat")).toHaveTextContent(/^Attempt 2 · /);
});

const withCycloserine = (agent = {}) => {
  const data = workspace("IN_PROGRESS");
  const run = data.isolates[0].runs[0];
  run.readings[0].source = "MANUAL_ENTRY";
  run.orderedAntibiotics.push({
    antibioticId: "c",
    antibioticName: "Cycloserine",
    ...agent,
  });
  return data;
};
const row = async (name) => (await screen.findByText(name)).closest("tr");
it("shows which indication each interpretation's breakpoint is for", async () => {
  const data = workspace();
  data.isolates[0].runs[0].readings[0].breakpointSiteOfInfection =
    "Intravenous";
  show(data);

  expect(await row("Ampicillin")).toHaveTextContent(
    "Susceptible (Intravenous)",
  );
  expect(await row("Ceftriaxone")).not.toHaveTextContent("(");
});
it("names no breakpoint indication for an overridden interpretation", async () => {
  const data = workspace();
  Object.assign(data.isolates[0].runs[0].readings[0], {
    breakpointSiteOfInfection: "Intravenous",
    overrideInterpretation: "RESISTANT",
  });
  show(data);

  expect(await row("Ampicillin")).not.toHaveTextContent("(Intravenous)");
});
it("marks an agent with no reading as not tested, and Other needs a note", async () => {
  const service = show(withCycloserine());
  fireEvent.click(
    within(await row("Cycloserine")).getByRole("button", {
      name: t("action.not-tested"),
    }),
  );
  const modal = screen.getByRole("dialog");
  const save = within(modal).getByRole("button", {
    name: t("save"),
    exact: true,
  });
  expect(save).toBeDisabled();
  fireEvent.change(
    within(modal).getByLabelText(t("reason"), { exact: false }),
    {
      target: { value: "OTHER" },
    },
  );
  expect(save).toBeDisabled();
  fireEvent.change(
    within(modal).getByLabelText(t("notTestedNote"), { exact: false }),
    { target: { value: "Drug out of stock" } },
  );
  fireEvent.click(save);
  await waitFor(() =>
    expect(service.astAction).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({
        action: "not-tested",
        runId: "run",
        antibioticId: "c",
        reason: "OTHER",
        note: "Drug out of stock",
      }),
      false,
    ),
  );
});
it("says why an agent with a reading cannot be marked not tested and offers entered in error", async () => {
  const service = show(withCycloserine());
  fireEvent.click(
    within(await row("Ampicillin")).getByRole("button", {
      name: t("action.not-tested"),
    }),
  );
  const modal = screen.getByRole("dialog");
  expect(within(modal).getByText(t("notTestedHasReading"))).toBeVisible();
  expect(
    within(modal).getByRole("button", { name: t("save"), exact: true }),
  ).toBeDisabled();

  fireEvent.click(
    within(modal).getByRole("button", { name: t("action.entered-in-error") }),
  );

  expect(
    screen.getByRole("heading", { name: t("action.entered-in-error") }),
  ).toBeVisible();
  expect(service.astAction).not.toHaveBeenCalled();
});
it("shows a not-tested agent with its reason on the run and the DST list", async () => {
  const data = withCycloserine({
    notTestedReason: "CONTAMINATED",
    notTestedNote: "Mixed growth",
  });
  data.dst = {
    classification: "INCOMPLETE",
    drugs: [
      {
        antibioticId: "c",
        label: "Cycloserine",
        interpretation: "INDETERMINATE",
        notTestedReason: "CONTAMINATED",
        notTestedNote: "Mixed growth",
        evidence: [],
      },
    ],
  };
  show(data);
  const cycloserine = await row("Cycloserine");

  expect(within(cycloserine).getByText(t("notTested"))).toBeVisible();
  expect(
    within(cycloserine).getByText(
      `${t("notTestedReason.CONTAMINATED")}: Mixed growth`,
    ),
  ).toBeVisible();
  expect(
    within(cycloserine).queryByRole("button", {
      name: t("action.not-tested"),
    }),
  ).toBeNull();
  expect(
    screen.getByText(
      `Cycloserine: ${t("notTested")} (${t("notTestedReason.CONTAMINATED")}: Mixed growth)`,
    ),
  ).toBeVisible();
});
it("a run on an isolate identified at a reference laboratory starts at that laboratory by default", async () => {
  const data = workspace("IN_PROGRESS");
  data.isolates[0].defaultPanelId = "panel";
  data.isolates[0].panels = [{ id: "panel", label: "Routine panel" }];
  data.isolates[0].assignments = [
    { panelId: "panel", provenance: "ORGANISM_DEFAULT" },
  ];
  data.isolates[0].performingLab = {
    performingLabId: "7",
    referenceLabNumber: "QM-1",
  };
  const service = show(data);
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.start") }),
  );
  const modal = within(screen.getByRole("dialog"));
  await waitFor(() =>
    expect(
      modal.getByLabelText(messages["order.tests.testedElsewhere.lab"]),
    ).toHaveValue("7"),
  );
  expect(
    modal.getByLabelText(messages["microbiology.performingLab.number"]),
  ).toHaveValue("QM-1");
  fireEvent.change(modal.getByLabelText(t("technique"), { exact: false }), {
    target: { value: "BROTH_MICRODILUTION" },
  });
  fireEvent.change(
    modal.getByLabelText(t("clinicalContext"), { exact: false }),
    {
      target: { value: "NOT_STATED" },
    },
  );
  fireEvent.click(modal.getByRole("button", { name: t("save"), exact: true }));
  await waitFor(() =>
    expect(service.astAction).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({
        action: "start",
        performingLabId: "7",
        referenceLabNumber: "QM-1",
      }),
      false,
    ),
  );
});
it("a repeat starts at the laboratory its source run was done at and can be moved to this laboratory", async () => {
  const data = workspace();
  data.isolates[0].runs[0].performingLabId = "7";
  data.isolates[0].runs[0].referenceLabNumber = "QM-1";
  const service = show(data);
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.repeat") }),
  );
  const modal = within(screen.getByRole("dialog"));
  const lab = modal.getByLabelText(messages["order.tests.testedElsewhere.lab"]);
  await waitFor(() => expect(lab).toHaveValue("7"));
  expect(
    modal.getByLabelText(messages["microbiology.performingLab.number"]),
  ).toHaveValue("QM-1");
  fireEvent.change(lab, { target: { value: "" } });
  fireEvent.change(modal.getByLabelText(t("reason"), { exact: false }), {
    target: { value: "Subculture grew" },
  });
  fireEvent.click(modal.getByRole("button", { name: t("save"), exact: true }));
  await waitFor(() =>
    expect(service.astAction).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({
        action: "repeat",
        performingLabId: "",
        referenceLabNumber: "",
      }),
      false,
    ),
  );
});
it("an invalidated run's replacement starts at the laboratory the run was done at", async () => {
  const data = workspace("RESULTS_IN");
  data.isolates[0].runs[0].performingLabId = "7";
  data.isolates[0].runs[0].referenceLabNumber = "QM-1";
  const service = show(data);
  fireEvent.click(
    await screen.findByRole("button", { name: t("action.invalidate") }),
  );
  const modal = within(screen.getByRole("dialog"));
  const lab = modal.getByLabelText(messages["order.tests.testedElsewhere.lab"]);
  await waitFor(() => expect(lab).toHaveValue("7"));
  fireEvent.change(
    modal.getByLabelText(messages["microbiology.performingLab.number"]),
    { target: { value: "QM-2" } },
  );
  fireEvent.change(modal.getByLabelText(t("reason"), { exact: false }), {
    target: { value: "Purity plate mixed" },
  });
  fireEvent.click(modal.getByRole("button", { name: t("save"), exact: true }));
  await waitFor(() =>
    expect(service.astAction).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({
        action: "invalidate",
        performingLabId: "7",
        referenceLabNumber: "QM-2",
      }),
      false,
    ),
  );
});

const withNotTestedRepeat = (choices) => {
  const data = workspace();
  const isolate = data.isolates[0];
  isolate.runs[0].orderedAntibiotics.push({
    antibioticId: "c",
    antibioticName: "Cycloserine",
  });
  isolate.runs[0].readings.push(reading("r-c", "c", 4));
  isolate.choices = choices;
  isolate.runs.push({
    ...isolate.runs[0],
    id: "repeat",
    attemptType: "REPEAT",
    orderedAntibiotics: [
      ...isolate.runs[0].orderedAntibiotics.slice(0, 2),
      {
        antibioticId: "c",
        antibioticName: "Cycloserine",
        notTestedReason: "CONTAMINATED",
        reported: true,
      },
    ],
    readings: [reading("r-a2", "a", 4), reading("r-b2", "b", 2)],
  });
  return data;
};
const repeatRow = async (name) =>
  within(await screen.findByTestId("ast-run-repeat"))
    .getByText(name)
    .closest("tr");
it("uses a validated repeat's not-tested agent for the report in place of the earlier attempt's result", async () => {
  const service = show(
    withNotTestedRepeat([
      { antibioticId: "a", readingId: "r-a2" },
      { antibioticId: "b", readingId: "r-b2" },
      { antibioticId: "c", readingId: "r-c" },
    ]),
  );
  const cycloserine = await repeatRow("Cycloserine");
  expect(within(cycloserine).queryByRole("checkbox")).toBeNull();
  fireEvent.click(
    within(cycloserine).getByRole("button", { name: t("action.select") }),
  );
  const modal = screen.getByRole("dialog");
  fireEvent.change(
    within(modal).getByLabelText(t("reason"), { exact: false }),
    { target: { value: "Repeat is reliable" } },
  );
  fireEvent.click(
    within(modal).getByRole("button", { name: t("save"), exact: true }),
  );

  await waitFor(() =>
    expect(service.astAction).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({
        action: "select",
        runId: "repeat",
        antibioticId: "c",
        readingId: undefined,
        reason: "Repeat is reliable",
      }),
      true,
    ),
  );
});
it("leaves a not-tested agent unticked and offers nothing once no result of it is on the report", async () => {
  show(
    withNotTestedRepeat([
      { antibioticId: "a", readingId: "r-a2" },
      { antibioticId: "b", readingId: "r-b2" },
    ]),
  );
  const cycloserine = await repeatRow("Cycloserine");
  const earlier = within(screen.getByTestId("ast-run-run"))
    .getByText("Cycloserine")
    .closest("tr");

  expect(within(cycloserine).queryByRole("checkbox")).toBeNull();
  expect(
    within(cycloserine).queryByRole("button", { name: t("action.select") }),
  ).toBeNull();
  expect(within(earlier).queryByRole("checkbox")).toBeNull();
});
