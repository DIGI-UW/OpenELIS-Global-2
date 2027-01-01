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
import React from "react";
import { vi } from "vitest";
import { act, render, screen, fireEvent, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";
import CaseReportWorkspace from "../CaseReportWorkspace";
import UserSessionDetailsContext from "../../../UserSessionDetailsContext";
const t = (key) => messages[`microbiology.m6.${key}`];
const report = () => ({
  labUnitName: "Microbiology unit",
  classification: "NOT_APPLICABLE",
  initial: [
    {
      analysisId: "a1",
      name: "Gram stain",
      values: [{ component: "Morphology", value: "Gram negative rods" }],
    },
  ],
  cultures: [],
  isolates: [
    {
      id: "i1",
      label: "ISO-1",
      organism: "E. coli",
      tested: 3,
      susceptibilities: [
        {
          antibioticId: "a",
          agent: "Ampicillin",
          raw: "4",
          units: "ug/mL",
          interpretation: "SUSCEPTIBLE",
          standard: "CLSI",
          version: "2026",
        },
      ],
    },
  ],
  additional: [],
  notes: [
    {
      text: "Contact clinician",
      author: "Technician",
      at: "2026-10-01T10:00:00Z",
    },
  ],
  validatedResults: 2,
});
const show = (
  rights = { canWrite: true, canValidate: true },
  readiness = {},
  data = report(),
  roles = [],
) => {
  const service = {
    getReport: vi.fn().mockResolvedValue(data),
    getReportVersions: vi.fn().mockResolvedValue([]),
    getReadiness: vi.fn().mockResolvedValue({
      blockers: ["CULTURE_OUTCOME_REQUIRED"],
      finalReleaseReady: false,
      ...readiness,
    }),
    getTests: vi.fn().mockResolvedValue([]),
    releaseReport: vi.fn(),
    downloadEnvironmentalCertificate: vi.fn().mockResolvedValue(),
  };
  render(
    <UserSessionDetailsContext.Provider
      value={{ userSessionDetails: { roles, userId: "1" } }}
    >
      <IntlProvider locale="en" messages={messages}>
        <CaseReportWorkspace
          detail={{ id: "c1", ...rights }}
          service={service}
        />
      </IntlProvider>
    </UserSessionDetailsContext.Provider>,
  );
  return service;
};
it("downloads a released environmental case's test results under its lab number", async () => {
  const service = show({
    canWrite: true,
    canValidate: true,
    domain: "ENVIRONMENTAL",
    finalReleaseState: "FINAL_RELEASED",
    orderId: "429",
    accessionNumber: "UATMICRO9228642ABA",
  });

  fireEvent.click(
    await screen.findByRole("button", {
      name: "Download environmental test results",
    }),
  );

  await waitFor(() =>
    expect(service.downloadEnvironmentalCertificate).toHaveBeenCalledWith(
      "429",
      "UATMICRO9228642ABA",
    ),
  );
});

it("states why an isolate released without susceptibility has none, with no table and no rule tag", async () => {
  const statement =
    "Susceptibility testing not performed in this laboratory: not requested.";
  const data = report();
  data.isolates = [{ ...data.isolates[0], tested: 0, susceptibilities: [] }];
  data.notes = [
    { text: statement, targetType: "AST", targetId: "i1", fromRule: true },
  ];
  show(undefined, {}, data);
  expect(await screen.findByText(statement)).toBeInTheDocument();
  expect(
    screen.queryByRole("table", { name: "ISO-1: E. coli" }),
  ).not.toBeInTheDocument();
  expect(
    screen.queryByRole("columnheader", { name: t("agent") }),
  ).not.toBeInTheDocument();
  expect(screen.getAllByText("ISO-1: E. coli")).toHaveLength(2);
});
it("shows four ordered sections and the chosen raw drug reading with its standard", async () => {
  show();
  await screen.findByText("Microbiology unit");
  const headings = screen
    .getAllByRole("heading", { level: 4 })
    .map((h) => h.textContent);
  expect(
    headings.filter((h) =>
      [t("initial"), t("culture"), t("ast"), t("additional")].includes(h),
    ),
  ).toEqual([t("initial"), t("culture"), t("ast"), t("additional")]);
  const table = screen.getByRole("table", { name: "ISO-1: E. coli" });
  expect(within(table).getByText("4 ug/mL")).toBeInTheDocument();
  expect(within(table).getByText("CLSI 2026")).toBeInTheDocument();
  expect(
    screen.getByRole("button", { name: "Release final report (1 missing)" }),
  ).toBeDisabled();
  expect(
    screen.getByRole("button", { name: t("partialRelease") }),
  ).toBeEnabled();
});
it("shows the indication a drug was read for, and nothing when none was stated", async () => {
  const data = report();
  const [ampicillin] = data.isolates[0].susceptibilities;
  data.isolates[0].susceptibilities = [
    { ...ampicillin, clinicalContext: "MENINGITIS" },
    { ...ampicillin, antibioticId: "b", clinicalContext: "ENDOCARDITIS" },
    { ...ampicillin, antibioticId: "c", clinicalContext: "NON_MENINGITIS" },
    { ...ampicillin, antibioticId: "d" },
  ];
  show(undefined, undefined, data);
  const rows = within(
    await screen.findByRole("table", { name: "ISO-1: E. coli" }),
  ).getAllByRole("row");
  expect(rows[1]).toHaveTextContent("CLSI 2026Meningitis");
  expect(rows[2]).toHaveTextContent("CLSI 2026Endocarditis");
  expect(rows[3]).toHaveTextContent("CLSI 2026General breakpoints");
  expect(rows[4]).toHaveTextContent(/CLSI 2026$/);
});
it("names the site of infection an interpretation's breakpoint is for", async () => {
  const data = report();
  const [ampicillin] = data.isolates[0].susceptibilities;
  data.isolates[0].susceptibilities = [
    { ...ampicillin, breakpointSiteOfInfection: "Intravenous" },
    { ...ampicillin, antibioticId: "b" },
  ];
  show(undefined, undefined, data);
  const rows = within(
    await screen.findByRole("table", { name: "ISO-1: E. coli" }),
  ).getAllByRole("row");
  expect(
    within(rows[1]).getByText("Susceptible (Intravenous)"),
  ).toBeInTheDocument();
  expect(within(rows[2]).getByText("Susceptible")).toBeInTheDocument();
});
it("says a TB isolate is susceptible to the first-line drugs tested", async () => {
  show(undefined, undefined, {
    ...report(),
    classification: "FIRST_LINE_SUSCEPTIBLE",
  });
  expect(
    await screen.findByText("Susceptible to first-line drugs tested"),
  ).toBeInTheDocument();
});
it("allows partial release by a results technician without final-release rights", async () => {
  const service = show({ canWrite: true, canValidate: false });
  service.releaseReport.mockResolvedValue({});
  service.getReportVersions.mockResolvedValue([
    {
      id: "v1",
      number: 1,
      type: "PRELIMINARY",
      at: "2026-10-01T10:00:00Z",
      report: report(),
    },
  ]);
  fireEvent.click(
    await screen.findByRole("button", { name: t("partialRelease") }),
  );
  fireEvent.click(
    await within(await screen.findByRole("dialog")).findByRole("button", {
      name: "Release partial",
    }),
  );
  await waitFor(() =>
    expect(service.releaseReport).toHaveBeenCalledWith(
      "c1",
      "preliminary",
      [],
      [],
      [],
    ),
  );
  expect(
    screen.queryByRole("button", { name: t("finalRelease") }),
  ).not.toBeInTheDocument();
});
it("releases a partial report without the waiting incoming results or their checkbox", async () => {
  const service = show(
    { canWrite: true, canValidate: false },
    { pendingIncomingIds: ["incoming-1"] },
  );
  service.releaseReport.mockResolvedValue({});
  fireEvent.click(
    await screen.findByRole("button", { name: t("partialRelease") }),
  );
  const dialog = await screen.findByRole("dialog");
  const confirm = await within(dialog).findByRole("button", {
    name: "Release partial",
  });
  await waitFor(() => expect(confirm).toBeEnabled());
  expect(within(dialog).queryByRole("checkbox")).toBeNull();
  fireEvent.click(confirm);
  await waitFor(() =>
    expect(service.releaseReport).toHaveBeenCalledWith(
      "c1",
      "preliminary",
      [],
      [],
      [],
    ),
  );
});
it("opens the release confirmation on Cancel and returns focus to the release button", async () => {
  show({ canWrite: true, canValidate: false });
  const partial = await screen.findByRole("button", {
    name: t("partialRelease"),
  });
  partial.focus();
  fireEvent.click(partial);
  const cancel = within(await screen.findByRole("dialog")).getByRole("button", {
    name: "Cancel",
  });
  await waitFor(() => expect(cancel).toHaveFocus());
  fireEvent.click(cancel);
  await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
  await waitFor(() => expect(partial).toHaveFocus());
});
it.each([
  ["refused", 500, "microbiology.release.failed"],
  ["unanswered", 502, "microbiology.case.serverUnreachable"],
])(
  "puts focus on Cancel in the release confirmation after the release is %s",
  async (_, status, messageId) => {
    const service = show({ canWrite: true, canValidate: false });
    let fail;
    service.releaseReport.mockReturnValue(
      new Promise((resolve, reject) => {
        fail = reject;
      }),
    );
    fireEvent.click(
      await screen.findByRole("button", { name: t("partialRelease") }),
    );
    const dialog = await screen.findByRole("dialog");
    const confirm = await within(dialog).findByRole("button", {
      name: "Release partial",
    });
    await waitFor(() => expect(confirm).toBeEnabled());
    confirm.focus();
    fireEvent.click(confirm);
    await waitFor(() => expect(confirm).toBeDisabled());
    await act(async () =>
      fail(
        Object.assign(new Error("request failed"), { response: { status } }),
      ),
    );
    expect(
      await within(dialog).findByText(messages[messageId]),
    ).toBeInTheDocument();
    await waitFor(() =>
      expect(
        within(dialog).getByRole("button", { name: "Cancel" }),
      ).toHaveFocus(),
    );
  },
);
it("names the amended report in the confirmation during an amendment", async () => {
  show(
    { canWrite: true, canValidate: true, amendmentOpen: true },
    { blockers: [], finalReleaseReady: true },
  );
  fireEvent.click(
    await screen.findByRole("button", { name: "Release amended report" }),
  );
  expect(
    await screen.findByRole("dialog", { name: "Release amended report?" }),
  ).toBeInTheDocument();
});
it("says the server did not answer when a release gets a gateway error", async () => {
  const service = show({ canWrite: true, canValidate: false });
  service.releaseReport.mockRejectedValue(
    Object.assign(new Error("request failed"), { response: { status: 502 } }),
  );
  fireEvent.click(
    await screen.findByRole("button", { name: t("partialRelease") }),
  );
  fireEvent.click(
    await within(await screen.findByRole("dialog")).findByRole("button", {
      name: "Release partial",
    }),
  );
  expect(
    await screen.findByText(
      "The server did not answer, and the change may not be saved. Check the connection, then reload the case before you try again.",
    ),
  ).toBeVisible();
  expect(screen.queryByText(t("saveError"))).not.toBeInTheDocument();
});
it("offers no release or selection controls for direct-link readers", async () => {
  show({ canWrite: false, canValidate: false });
  await screen.findByText("Microbiology unit");
  expect(
    screen.queryByRole("button", { name: t("partialRelease") }),
  ).not.toBeInTheDocument();
  expect(
    screen.queryByRole("button", { name: t("finalRelease") }),
  ).not.toBeInTheDocument();
  expect(screen.queryByRole("checkbox")).not.toBeInTheDocument();
});

it("identifies the program and missing question when final release is blocked", async () => {
  show(undefined, {
    blockers: ["QUESTIONNAIRE_FIELD_REQUIRED:exposure"],
    blockerLabels: {
      "QUESTIONNAIRE_FIELD_REQUIRED:exposure":
        "Tuberculosis: Previous treatment",
    },
  });
  expect(
    await screen.findByText(/Tuberculosis: Previous treatment/),
  ).toBeInTheDocument();
  expect(
    screen.getByRole("button", { name: "Release final report (1 missing)" }),
  ).toBeDisabled();
});

const unavailable =
  "No Program for this order's domain is shown on microbiology cases. In Admin > Program, give a Program this domain and turn on 'Show on Microbiology case'.";
it("links an administrator to Admin > Program when no Program is available", async () => {
  show(undefined, { blockers: ["PROGRAM_UNAVAILABLE"] }, undefined, [
    "Global Administrator",
  ]);
  expect(
    await screen.findByRole("link", { name: unavailable }),
  ).toHaveAttribute("href", "/MasterListsPage/program");
});
it("tells a user without admin rights that no Program is available, without a link", async () => {
  show(undefined, { blockers: ["PROGRAM_UNAVAILABLE"] });
  expect(await screen.findByText(unavailable)).toBeInTheDocument();
  expect(
    screen.queryByRole("link", { name: unavailable }),
  ).not.toBeInTheDocument();
});
it("names the order's Program that is hidden from microbiology cases", async () => {
  show(undefined, {
    blockers: ["PROGRAM_HIDDEN"],
    blockerLabels: { PROGRAM_HIDDEN: "Water Quality Testing" },
  });
  expect(
    await screen.findByText(
      "An administrator must turn on 'Show on Microbiology case' in Admin > Program for the order's Program: Water Quality Testing",
    ),
  ).toBeInTheDocument();
});
it("asks to confirm the exact waiting incoming results in the final release dialog", async () => {
  const service = show(
    { canWrite: true, canValidate: true },
    {
      finalReleaseReady: true,
      blockers: [],
      pendingIncomingIds: ["incoming-1"],
    },
  );
  service.releaseReport.mockResolvedValue({});
  fireEvent.click(
    await screen.findByRole("button", { name: t("finalRelease") }),
  );
  const dialog = await screen.findByRole("dialog", {
    name: "Release final report?",
  });
  const confirm = await within(dialog).findByRole("button", {
    name: "Release final",
  });
  expect(confirm).toBeDisabled();
  fireEvent.click(
    within(dialog).getByRole("checkbox", {
      name: messages["microbiology.incoming.confirmRelease"],
    }),
  );
  expect(confirm).toBeEnabled();
  fireEvent.click(confirm);
  await waitFor(() =>
    expect(service.releaseReport).toHaveBeenCalledWith(
      "c1",
      "final",
      ["incoming-1"],
      [],
      [],
      null,
    ),
  );
});

it("names a missing clinical field in a sentence", async () => {
  show(undefined, { blockers: ["CLINICAL_FIELD_REQUIRED:patientOrigin"] });
  expect(
    await screen.findByText("Patient origin is required before final release."),
  ).toBeInTheDocument();
});

it("allows a partial report from no-growth-ready without requiring final release", async () => {
  show(
    { canWrite: true, canValidate: true, stage: "NO_GROWTH_READY" },
    { finalReleaseReady: true, blockers: [] },
  );
  await screen.findByText("Microbiology unit");
  expect(
    screen.getByRole("button", { name: t("partialRelease") }),
  ).toBeEnabled();
  expect(screen.getByRole("button", { name: t("finalRelease") })).toBeEnabled();
});
it("lets keyboard users focus and scroll each isolate's AST table", async () => {
  show();
  expect(
    await screen.findByRole("table", { name: "ISO-1: E. coli" }),
  ).toHaveAttribute("tabindex", "0");
});
it("disables report release while the browser is offline", async () => {
  const onLine = vi
    .spyOn(window.navigator, "onLine", "get")
    .mockReturnValue(false);
  try {
    show({ canWrite: true, canValidate: true }, { finalReleaseReady: true });
    expect(
      await screen.findByRole("button", { name: t("partialRelease") }),
    ).toBeDisabled();
    expect(
      screen.getByRole("button", { name: t("finalRelease") }),
    ).toBeDisabled();
  } finally {
    onLine.mockRestore();
  }
});
it("says how many of the isolate's tested antibiotics are reported", async () => {
  show();
  expect(
    await screen.findByText("1 of 3 antibiotics reported"),
  ).toBeInTheDocument();
});
it("prints each count under its own isolate's heading, not the previous isolate's table", async () => {
  const data = report();
  const [ampicillin] = data.isolates[0].susceptibilities;
  data.isolates = [
    {
      id: "i6",
      label: "ISO-6",
      organism: "E. coli",
      tested: 0,
      susceptibilities: [],
    },
    {
      id: "i7",
      label: "ISO-7",
      organism: "K. pneumoniae",
      tested: 3,
      susceptibilities: ["a", "b", "c"].map((antibioticId) => ({
        ...ampicillin,
        antibioticId,
      })),
    },
  ];
  show(undefined, undefined, data);
  expect(
    await screen.findByRole("table", { name: "ISO-7: K. pneumoniae" }),
  ).toHaveAccessibleDescription("3 of 3 antibiotics reported");
  expect(
    screen.queryByRole("table", { name: "ISO-6: E. coli" }),
  ).not.toBeInTheDocument();
});
it("prints each isolate's AST laboratory under that isolate's heading", async () => {
  const data = report();
  const [first] = data.isolates;
  data.isolates = [
    { ...first, astLabs: [{ name: "QMRL", number: "REF-019-RP" }] },
    {
      ...first,
      id: "i2",
      label: "ISO-2",
      organism: "K. pneumoniae",
      astLabs: [{ name: "QMRL", number: "REF-019-A3" }],
    },
  ];
  show(undefined, undefined, data);
  await screen.findByRole("table", { name: "ISO-2: K. pneumoniae" });
  const ast = screen
    .getByRole("heading", { name: t("ast") })
    .closest("section").textContent;
  const at = (text) => ast.indexOf(text);
  expect(at("ISO-1: E. coli")).toBeLessThan(at("REF-019-RP"));
  expect(at("REF-019-RP")).toBeLessThan(at("ISO-2: K. pneumoniae"));
  expect(at("ISO-2: K. pneumoniae")).toBeLessThan(at("REF-019-A3"));
});
it("prints a rule note under its drug without an author", async () => {
  const data = report();
  data.isolates[0].susceptibilities[0].readingId = "ra";
  data.notes = [
    {
      text: "Consider meropenem",
      fromRule: true,
      targetType: "DRUG",
      targetId: "ra",
    },
  ];
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseReportWorkspace
        detail={{ id: "c1", canWrite: true, canValidate: true }}
        service={{
          getReport: vi.fn().mockResolvedValue(data),
          getReportVersions: vi.fn().mockResolvedValue([]),
          getReadiness: vi
            .fn()
            .mockResolvedValue({ blockers: [], finalReleaseReady: false }),
          getTests: vi.fn().mockResolvedValue([]),
          releaseReport: vi.fn(),
        }}
      />
    </IntlProvider>,
  );
  expect(
    await screen.findByText("Consider meropenem · From rule"),
  ).toBeInTheDocument();
});

it("says partial release waits for a validated result", async () => {
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseReportWorkspace
        detail={{ id: "c1", canWrite: true, canValidate: true }}
        service={{
          getReport: vi
            .fn()
            .mockResolvedValue({ ...report(), validatedResults: 0 }),
          getReportVersions: vi.fn().mockResolvedValue([]),
          getReadiness: vi
            .fn()
            .mockResolvedValue({ blockers: [], finalReleaseReady: false }),
          getTests: vi.fn().mockResolvedValue([]),
          releaseReport: vi.fn(),
        }}
      />
    </IntlProvider>,
  );
  expect(
    await screen.findByRole("button", {
      name: "Release partial report (no reportable result yet)",
    }),
  ).toBeDisabled();
});
it("keeps the report result selection disabled while the browser is offline", async () => {
  const onLine = vi
    .spyOn(window.navigator, "onLine", "get")
    .mockReturnValue(false);
  try {
    render(
      <IntlProvider locale="en" messages={messages}>
        <CaseReportWorkspace
          detail={{ id: "c1", canWrite: true, canValidate: true }}
          service={{
            getReport: vi.fn().mockResolvedValue(report()),
            getReportVersions: vi.fn().mockResolvedValue([]),
            getReadiness: vi
              .fn()
              .mockResolvedValue({ blockers: [], finalReleaseReady: false }),
            getTests: vi.fn().mockResolvedValue([
              {
                analysisId: "t1",
                testName: "Gram stain",
                reportable: true,
                selectedForReport: true,
              },
            ]),
          }}
        />
      </IntlProvider>,
    );
    expect(await screen.findByLabelText("Gram stain")).toBeDisabled();
  } finally {
    onLine.mockRestore();
  }
});
it("says the report section could not be loaded instead of a save failure", async () => {
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseReportWorkspace
        detail={{ id: "c1", canWrite: true, canValidate: true }}
        service={{
          getReport: vi.fn().mockRejectedValue(new Error("offline")),
          getReadiness: vi.fn().mockResolvedValue({ blockers: [] }),
          getReportVersions: vi.fn().mockResolvedValue([]),
          getTests: vi.fn().mockResolvedValue([]),
        }}
      />
    </IntlProvider>,
  );
  expect(
    await screen.findByText("Unable to load microbiology case"),
  ).toBeInTheDocument();
  expect(screen.queryByText(t("saveError"))).toBeNull();
});
it("names a susceptible-dose dependent result on the report", async () => {
  const data = report();
  data.isolates[0].susceptibilities[0].interpretation =
    "SUSCEPTIBLE_DOSE_DEPENDENT";
  show(undefined, undefined, data);
  const rows = within(
    await screen.findByRole("table", { name: "ISO-1: E. coli" }),
  ).getAllByRole("row");
  expect(rows[1]).toHaveTextContent("Susceptible-dose dependent");
});
it("marks a manual interpretation, leaves out its breakpoint standard and adds the footnote", async () => {
  const data = report();
  const [ampicillin] = data.isolates[0].susceptibilities;
  data.isolates[0].susceptibilities = [
    {
      ...ampicillin,
      manualInterpretation: true,
      clinicalContext: "MENINGITIS",
    },
    { ...ampicillin, antibioticId: "b" },
  ];
  show(undefined, undefined, data);
  const rows = within(
    await screen.findByRole("table", { name: "ISO-1: E. coli" }),
  ).getAllByRole("row");
  expect(rows[1]).toHaveTextContent("Susceptible †");
  expect(rows[1]).not.toHaveTextContent("CLSI 2026");
  expect(rows[1]).toHaveTextContent("Meningitis");
  expect(rows[2]).toHaveTextContent("CLSI 2026");
  expect(rows[2]).not.toHaveTextContent("†");
  expect(screen.getByText("† Interpreted by the laboratory")).toBeVisible();
});
it("adds no footnote when no interpretation was set by hand", async () => {
  show();
  await screen.findByRole("table", { name: "ISO-1: E. coli" });
  expect(screen.queryByText(/Interpreted by the laboratory/)).toBeNull();
});
it("names the laboratory that performed a test, and nothing for a test done here", async () => {
  const data = report();
  data.initial.push({
    analysisId: "a2",
    name: "Xpert MTB/RIF",
    performingLab: "QMRL",
    values: [{ component: "MTB", value: "Detected" }],
  });
  show(undefined, undefined, data);
  expect(await screen.findByText("Performed at QMRL")).toBeVisible();
  expect(screen.getAllByText(/^Performed at/)).toHaveLength(1);
});
it("names the laboratory that performed a culture, an identification and AST, without a referred culture's incubation", async () => {
  const data = report();
  data.cultures = [
    {
      id: "c9",
      label: "QM-PLATE",
      outcome: "NO_GROWTH",
      incubationHours: null,
      lab: { name: "QMRL", number: "QM-1" },
    },
  ];
  data.isolates[0] = {
    ...data.isolates[0],
    identificationLab: { name: "QMRL", number: "QM-2" },
    astLabs: [{ name: "QMRL", number: null }],
  };
  show(undefined, undefined, data);
  expect(
    await screen.findByText("Performed at QMRL, lab number QM-1"),
  ).toBeVisible();
  expect(screen.getByText("Performed at QMRL, lab number QM-2")).toBeVisible();
  expect(screen.getByText("Performed at QMRL")).toBeVisible();
  expect(screen.queryByText(/Incubation/)).toBeNull();
});

it("names the agents a reference laboratory did when the rest of the isolate was done elsewhere", async () => {
  const data = report();
  data.isolates[0] = {
    ...data.isolates[0],
    astLabs: [
      { name: "QMRL", number: "REF-017", agents: ["Ciprofloxacin"] },
      { name: "CPHL", number: null, agents: ["Amikacin", "Levofloxacin"] },
    ],
  };
  show(undefined, undefined, data);
  expect(
    await screen.findByText(
      "Ciprofloxacin: Performed at QMRL, lab number REF-017",
    ),
  ).toBeVisible();
  expect(
    screen.getByText("Amikacin, Levofloxacin: Performed at CPHL"),
  ).toBeVisible();
  expect(screen.getAllByText(/Performed at/)).toHaveLength(2);
});

it("prints a culture's colony count, and nothing for a culture with none", async () => {
  const data = report();
  data.cultures = [
    {
      id: "c1",
      label: "PLATE-1",
      outcome: "GROWTH",
      incubationHours: 48,
      colonyCount: "Heavy",
    },
    { id: "c2", label: "PLATE-2", outcome: "NO_GROWTH", incubationHours: 48 },
  ];
  show(undefined, undefined, data);
  expect(await screen.findByText(/^PLATE-1:/)).toHaveTextContent(
    "· Colony count: Heavy",
  );
  expect(screen.getByText(/^PLATE-2:/)).not.toHaveTextContent("Colony count");
});
