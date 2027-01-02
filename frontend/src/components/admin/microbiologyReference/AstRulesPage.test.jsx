vi.mock("./api", () => ({
  getReportingRules: vi.fn(),
  saveReportingRule: vi.fn(),
  getReportingRuleHistory: vi.fn(),
  getReportingRuleSettings: vi.fn(),
  saveReportingRuleSettings: vi.fn(),
  getReferenceOptions: vi.fn(),
  getInterpretationRules: vi.fn(),
  getInterpretationRuleHistory: vi.fn(),
  saveInterpretationRule: vi.fn(),
  previewReportingRules: vi.fn(),
}));
vi.mock("../../microbiology/OrganismSearch", async (original) => ({
  ...(await original()),
  searchOrganisms: () =>
    Promise.resolve([{ id: "ab", label: "Acinetobacter baumannii" }]),
  getOrganism: () =>
    Promise.resolve({ id: "ab", label: "Acinetobacter baumannii" }),
}));

import React from "react";
import userEvent from "@testing-library/user-event";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { IntlProvider } from "react-intl";
import { vi } from "vitest";
import messages from "../../../languages/en.json";
import {
  getInterpretationRuleHistory,
  getInterpretationRules,
  getReferenceOptions,
  getReportingRuleHistory,
  getReportingRules,
  getReportingRuleSettings,
  saveReportingRule,
  saveInterpretationRule,
  saveReportingRuleSettings,
  previewReportingRules,
} from "./api";
import AstRulesPage from "./AstRulesPage";
import { ConfigurationContext } from "../../layout/contexts";
import { isKnownSection } from "./sectionConfig";

const rule = {
  id: "r1",
  antibioticId: "cro",
  antibioticName: "Ceftriaxone",
  organismId: "ab",
  organismName: "Acinetobacter baumannii",
  organismGroup: null,
  sampleTypeIds: [],
  sampleTypeNames: [],
  clinicalContext: null,
  reportBehavior: "DONT_REPORT",
  cascadeCondition: null,
  addAutomatically: false,
  active: true,
};
const options = {
  antibiotics: [
    { id: "cro", label: "Ceftriaxone" },
    { id: "amk", label: "Amikacin" },
  ],
  "organism-groups": [{ id: "Package group", label: "Package group" }],
  "lab-organism-groups": [
    { id: "Enterobacterales", label: "Enterobacterales" },
  ],
  "specimen-types": [{ id: "7", label: "Blood" }],
  "requesting-locations": [{ id: "w3", label: "Ward 3" }],
};
const show = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <AstRulesPage />
    </IntlProvider>,
  );

const pickPreviewOrganism = async () => {
  fireEvent.change(
    await screen.findByRole("combobox", { name: "Preview organism" }),
    { target: { value: "acin" } },
  );
  fireEvent.click(
    await screen.findByRole("option", { name: /Acinetobacter baumannii/ }),
  );
};

beforeEach(() => {
  vi.clearAllMocks();
  getReportingRules.mockResolvedValue([rule]);
  getReportingRuleSettings.mockResolvedValue({
    writtenFor: "CLSI",
    activeAuthority: "CLSI",
  });
  getInterpretationRules.mockResolvedValue([
    {
      id: "i1",
      antibioticId: "amp",
      antibioticName: "Ampicillin",
      organismId: null,
      organismName: null,
      organismGroup: "Klebsiella",
      interpretation: "RESISTANT",
      source: "EUCAST expected phenotypes",
      active: true,
      version: 3,
    },
  ]);
  getReferenceOptions.mockImplementation((resource) =>
    Promise.resolve(options[resource] || []),
  );
});

it("is a section of microbiology reference data", () => {
  expect(isKnownSection("ast-rules")).toBe(true);
});

it("searches organisms on the server instead of loading them all", async () => {
  show();
  await screen.findByRole("combobox", { name: "Preview organism" });
  expect(getReferenceOptions).not.toHaveBeenCalledWith(
    "organisms",
    expect.anything(),
  );
});

it("lists rules grouped by organism with their report default", async () => {
  show();
  const table = await screen.findByRole("table", { name: "Reporting rules" });
  expect(
    within(table).getByText("Acinetobacter baumannii"),
  ).toBeInTheDocument();
  expect(within(table).getByText("Ceftriaxone")).toBeInTheDocument();
  expect(within(table).getByText("Don't report")).toBeInTheDocument();
  expect(within(table).getByText("Any sample type")).toBeInTheDocument();
});

it("offers the laboratory's organism groups, not the reference package's", async () => {
  show();
  fireEvent.click(await screen.findByRole("button", { name: "Add rule" }));
  const rule = await screen.findByRole("dialog");
  const groups = await within(rule).findByLabelText("Organism group");
  expect(
    within(groups).getByRole("option", { name: "Enterobacterales" }),
  ).toBeInTheDocument();
  expect(
    within(groups).queryByRole("option", { name: "Package group" }),
  ).not.toBeInTheDocument();
});

it("shows the locations or wards a rule is limited to, and Any location otherwise", async () => {
  getReportingRules.mockResolvedValue([
    rule,
    {
      ...rule,
      id: "r2",
      antibioticId: "amk",
      antibioticName: "Amikacin",
      locationIds: ["w3"],
      locationNames: ["Ward 3"],
    },
  ]);
  show();
  const table = await screen.findByRole("table", { name: "Reporting rules" });
  expect(
    within(table).getByRole("columnheader", { name: "Locations or wards" }),
  ).toBeInTheDocument();
  expect(within(table).getByText("Any location")).toBeInTheDocument();
  expect(within(table).getByText("Ward 3")).toBeInTheDocument();
});

it("limits a new rule to a chosen ward", async () => {
  saveReportingRule.mockResolvedValue({});
  show();
  fireEvent.click(await screen.findByRole("button", { name: "Add rule" }));
  const dialog = await screen.findByRole("dialog");
  fireEvent.change(await within(dialog).findByLabelText("Antibiotic"), {
    target: { value: "amk" },
  });
  fireEvent.change(within(dialog).getByLabelText("Organism group"), {
    target: { value: "Enterobacterales" },
  });
  const user = userEvent.setup();
  await user.click(
    within(dialog).getByRole("combobox", { name: /Locations or wards/ }),
  );
  await user.click(
    await within(dialog).findByRole("option", { name: "Ward 3" }),
  );
  fireEvent.click(within(dialog).getByRole("button", { name: "Save" }));
  await waitFor(() =>
    expect(saveReportingRule).toHaveBeenCalledWith(
      expect.objectContaining({ locationIds: ["w3"] }),
    ),
  );
});

it("closes an open list on Escape and keeps the rule dialog and its entry", async () => {
  show();
  fireEvent.click(await screen.findByRole("button", { name: "Add rule" }));
  const dialog = await screen.findByRole("dialog");
  fireEvent.change(await within(dialog).findByLabelText("Antibiotic"), {
    target: { value: "amk" },
  });
  const user = userEvent.setup();
  await user.click(
    within(dialog).getByRole("combobox", { name: /Locations or wards/ }),
  );
  await within(dialog).findByRole("option", { name: "Ward 3" });
  await user.keyboard("{Escape}");
  expect(
    within(dialog).queryByRole("option", { name: "Ward 3" }),
  ).not.toBeInTheDocument();
  expect(screen.getByRole("dialog")).toBeInTheDocument();
  expect(within(dialog).getByLabelText("Antibiotic")).toHaveValue("amk");
});

it("keeps a saved ward that is no longer offered when the rule is edited", async () => {
  getReportingRules.mockResolvedValue([
    { ...rule, locationIds: ["w9"], locationNames: ["Closed ward"] },
  ]);
  saveReportingRule.mockResolvedValue({});
  show();
  const table = await screen.findByRole("table", { name: "Reporting rules" });
  fireEvent.click(within(table).getByRole("button", { name: "Edit" }));
  const dialog = await screen.findByRole("dialog");
  const user = userEvent.setup();
  await user.click(
    within(dialog).getByRole("combobox", { name: /Locations or wards/ }),
  );
  expect(
    await within(dialog).findByRole("option", { name: "Closed ward" }),
  ).toHaveAttribute("aria-selected", "true");
  await user.click(within(dialog).getByRole("option", { name: "Ward 3" }));
  fireEvent.click(within(dialog).getByRole("button", { name: "Save" }));
  await waitFor(() =>
    expect(saveReportingRule).toHaveBeenCalledWith(
      expect.objectContaining({ locationIds: ["w9", "w3"] }),
    ),
  );
});

it("adds a rule and reloads the table", async () => {
  saveReportingRule.mockResolvedValue({});
  show();
  fireEvent.click(await screen.findByRole("button", { name: "Add rule" }));
  const dialog = await screen.findByRole("dialog");
  fireEvent.change(await within(dialog).findByLabelText("Antibiotic"), {
    target: { value: "amk" },
  });
  fireEvent.change(within(dialog).getByLabelText("Organism group"), {
    target: { value: "Enterobacterales" },
  });
  fireEvent.change(within(dialog).getByLabelText("Report default"), {
    target: { value: "SUPPRESS_UNLESS_RESISTANT" },
  });
  fireEvent.click(within(dialog).getByRole("button", { name: "Save" }));
  await waitFor(() =>
    expect(saveReportingRule).toHaveBeenCalledWith(
      expect.objectContaining({
        antibioticId: "amk",
        organismGroup: "Enterobacterales",
        reportBehavior: "SUPPRESS_UNLESS_RESISTANT",
      }),
    ),
  );
  await waitFor(() => expect(getReportingRules).toHaveBeenCalledTimes(2));
});

const indications = [
  "Any",
  "Meningitis",
  "Endocarditis",
  "General breakpoints",
];
const optionNames = (select) =>
  within(select)
    .getAllByRole("option")
    .map((option) => option.textContent);

it("offers every indication in the rule editor and saves the chosen one", async () => {
  saveReportingRule.mockResolvedValue({});
  show();
  fireEvent.click(await screen.findByRole("button", { name: "Add rule" }));
  const dialog = await screen.findByRole("dialog");
  fireEvent.change(await within(dialog).findByLabelText("Antibiotic"), {
    target: { value: "amk" },
  });
  fireEvent.change(within(dialog).getByLabelText("Organism group"), {
    target: { value: "Enterobacterales" },
  });
  const indication = within(dialog).getByLabelText("Indication");
  expect(optionNames(indication)).toEqual(indications);
  fireEvent.change(indication, { target: { value: "ENDOCARDITIS" } });
  fireEvent.click(within(dialog).getByRole("button", { name: "Save" }));
  await waitFor(() =>
    expect(saveReportingRule).toHaveBeenCalledWith(
      expect.objectContaining({ clinicalContext: "ENDOCARDITIS" }),
    ),
  );
});

it("names each rule's indication in the list", async () => {
  getReportingRules.mockResolvedValue([
    { ...rule, id: "r1", antibioticName: "Ceftriaxone", clinicalContext: null },
    {
      ...rule,
      id: "r2",
      antibioticName: "Amikacin",
      clinicalContext: "MENINGITIS",
    },
    {
      ...rule,
      id: "r3",
      antibioticName: "Gentamicin",
      clinicalContext: "ENDOCARDITIS",
    },
    {
      ...rule,
      id: "r4",
      antibioticName: "Ampicillin",
      clinicalContext: "NON_MENINGITIS",
    },
  ]);
  show();
  const table = await screen.findByRole("table", { name: "Reporting rules" });
  const indicationOf = (antibiotic) =>
    within(within(table).getByText(antibiotic).closest("tr")).getAllByRole(
      "cell",
    )[3].textContent;
  expect({
    Ceftriaxone: indicationOf("Ceftriaxone"),
    Amikacin: indicationOf("Amikacin"),
    Gentamicin: indicationOf("Gentamicin"),
    Ampicillin: indicationOf("Ampicillin"),
  }).toEqual({
    Ceftriaxone: "Any",
    Amikacin: "Meningitis",
    Gentamicin: "Endocarditis",
    Ampicillin: "General breakpoints",
  });
});

it("shows the cascade fields only for a Cascade rule", async () => {
  show();
  fireEvent.click(await screen.findByRole("button", { name: "Add rule" }));
  const dialog = await screen.findByRole("dialog");
  expect(
    within(dialog).queryByLabelText("Cascade condition"),
  ).not.toBeInTheDocument();
  fireEvent.change(await within(dialog).findByLabelText("Report default"), {
    target: { value: "CASCADE" },
  });
  expect(
    within(dialog).getByLabelText("Cascade condition"),
  ).toBeInTheDocument();
});

it("shows who changed a rule", async () => {
  getReportingRuleHistory.mockResolvedValue([
    {
      revision: 2,
      changedAt: "2026-10-26T10:00:00Z",
      changedBy: "5",
      changedByName: "Kila Lavu",
      before: '{"reportBehavior":"ALWAYS"}',
      after: '{"reportBehavior":"DONT_REPORT"}',
    },
  ]);
  show();
  fireEvent.click(
    await screen.findByRole("button", { name: "History Ceftriaxone" }),
  );
  expect(await screen.findByText("Kila Lavu")).toBeInTheDocument();
  expect(getReportingRuleHistory).toHaveBeenCalledWith("r1");
});

it("warns when the rules were written for another standard", async () => {
  getReportingRuleSettings.mockResolvedValue({
    writtenFor: "CLSI",
    activeAuthority: "EUCAST",
  });
  show();
  expect(
    await screen.findByText(
      "These rules were written for CLSI, but the active breakpoint standard is EUCAST.",
    ),
  ).toBeInTheDocument();
});

it("saves which standard the rules were written for", async () => {
  saveReportingRuleSettings.mockResolvedValue({
    writtenFor: "EUCAST",
    activeAuthority: "CLSI",
  });
  show();
  fireEvent.change(await screen.findByLabelText("Written for"), {
    target: { value: "EUCAST" },
  });
  await waitFor(() =>
    expect(saveReportingRuleSettings).toHaveBeenCalledWith({
      writtenFor: "EUCAST",
    }),
  );
});

it("lists only the fields a rule was created with", async () => {
  getReportingRuleHistory.mockResolvedValue([
    {
      revision: 1,
      changedAt: "2026-10-26T10:00:00Z",
      changedBy: "5",
      changedByName: "Kila Lavu",
      before: null,
      after: '{"organismGroup":null,"reportBehavior":"DONT_REPORT"}',
    },
  ]);
  show();
  fireEvent.click(
    await screen.findByRole("button", { name: "History Ceftriaxone" }),
  );
  expect(await screen.findByText("Kila Lavu")).toBeInTheDocument();
  const dialog = screen.getByRole("dialog");
  expect(within(dialog).getByText(/Report default/)).toBeInTheDocument();
  expect(within(dialog).queryByText(/Organism group/)).not.toBeInTheDocument();
});

it("names the drug, organism and sample types in a rule's history", async () => {
  getReportingRuleHistory.mockResolvedValue([
    {
      revision: 1,
      changedAt: "2026-10-26T10:00:00Z",
      changedBy: "5",
      changedByName: "Kila Lavu",
      before: null,
      after: '{"antibioticId":"amk","organismId":"ab","sampleTypeIds":["7"]}',
    },
  ]);
  show();
  fireEvent.click(
    await screen.findByRole("button", { name: "History Ceftriaxone" }),
  );
  await screen.findByText("Kila Lavu");
  expect(screen.getByText("Antibiotic: → Amikacin")).toBeInTheDocument();
  expect(
    await screen.findByText("Organism: → Acinetobacter baumannii"),
  ).toBeInTheDocument();
  expect(screen.getByText("Sample types: → Blood")).toBeInTheDocument();
});

it("dates a rule's history in the site's date format", async () => {
  getReportingRuleHistory.mockResolvedValue([
    {
      revision: 1,
      changedAt: "2026-10-26T10:00:00Z",
      changedBy: "5",
      changedByName: "Kila Lavu",
      before: null,
      after: '{"antibioticId":"amk"}',
    },
  ]);
  render(
    <ConfigurationContext.Provider
      value={{ configurationProperties: { DEFAULT_DATE_LOCALE: "fr-FR" } }}
    >
      <IntlProvider locale="en" messages={messages}>
        <AstRulesPage />
      </IntlProvider>
    </ConfigurationContext.Provider>,
  );
  fireEvent.click(
    await screen.findByRole("button", { name: "History Ceftriaxone" }),
  );
  await screen.findByText("Kila Lavu");
  expect(screen.getByText(/^26\/10\/2026 \d\d:\d\d/)).toBeInTheDocument();
});

const openHistory = async (before, after) => {
  getReportingRuleHistory.mockResolvedValue([
    {
      revision: 2,
      changedAt: "2026-10-26T10:00:00Z",
      changedBy: "5",
      changedByName: "Kila Lavu",
      before,
      after,
    },
  ]);
  show();
  fireEvent.click(
    await screen.findByRole("button", { name: "History Ceftriaxone" }),
  );
  await screen.findByText("Kila Lavu");
};

it("words a rule's history with the labels of the rules table", async () => {
  await openHistory(
    '{"reportBehavior":"SUPPRESS_UNLESS_RESISTANT","noteWhen":"ALWAYS","clinicalContext":null,"addAutomatically":false,"active":true}',
    '{"reportBehavior":"ALWAYS","noteWhen":"WHEN_R","clinicalContext":"MENINGITIS","addAutomatically":true,"active":false}',
  );
  expect(
    screen.getByText("Report default: Report only if R → Report"),
  ).toBeInTheDocument();
  expect(screen.getByText("Note applies: Always → When R")).toBeInTheDocument();
  expect(
    screen.getByText(
      `Indication: → ${messages["microbiology.m6.clinicalContext.MENINGITIS"]}`,
    ),
  ).toBeInTheDocument();
  expect(screen.getByText("Add automatically: No → Yes")).toBeInTheDocument();
  expect(screen.getByText("Active: Active → Inactive")).toBeInTheDocument();
});

it("handles null or malformed history JSON without crashing", async () => {
  await openHistory("{inavlid-json", null);
  expect(screen.getByText("Kila Lavu")).toBeInTheDocument();
  expect(
    screen.getByText("This change can't be displayed"),
  ).toBeInTheDocument();
});

it("shows a field or value the page has no label for as recorded", async () => {
  await openHistory(
    '{"reportBehavior":"ALWAYS"}',
    '{"reportBehavior":"NEW_BEHAVIOR","futureField":"x"}',
  );
  expect(
    screen.getByText("Report default: Report → NEW_BEHAVIOR"),
  ).toBeInTheDocument();
  expect(screen.getByText("futureField: → x")).toBeInTheDocument();
});

it("names a local standard the way the picker does", async () => {
  getReportingRuleSettings.mockResolvedValue({
    writtenFor: "LOCAL",
    activeAuthority: "CLSI",
  });
  show();
  expect(
    await screen.findByText(
      "These rules were written for Local, but the active breakpoint standard is CLSI.",
    ),
  ).toBeInTheDocument();
});

it("shows a failed save inside the rule editor", async () => {
  saveReportingRule.mockRejectedValue(new Error("Bad Request"));
  show();
  fireEvent.click(await screen.findByRole("button", { name: "Add rule" }));
  const dialog = await screen.findByRole("dialog");
  fireEvent.click(within(dialog).getByRole("button", { name: "Save" }));
  expect(
    await within(dialog).findByText(
      messages["microbiology.admin.astRules.error"],
    ),
  ).toBeInTheDocument();
});

it("says why a group rule that disagrees with another group rule was refused", async () => {
  saveReportingRule.mockRejectedValue(
    new Error("REPORTING_RULE_GROUP_CONFLICT"),
  );
  show();
  fireEvent.click(await screen.findByRole("button", { name: "Add rule" }));
  const dialog = await screen.findByRole("dialog");
  fireEvent.click(within(dialog).getByRole("button", { name: "Save" }));
  expect(
    await within(dialog).findByText(
      messages[
        "microbiology.admin.astRules.error.REPORTING_RULE_GROUP_CONFLICT"
      ],
    ),
  ).toBeInTheDocument();
});

it("saves a rule note with when it applies", async () => {
  saveReportingRule.mockResolvedValue({});
  show();
  fireEvent.click(await screen.findByRole("button", { name: "Add rule" }));
  const dialog = await screen.findByRole("dialog");
  fireEvent.change(await within(dialog).findByLabelText("Antibiotic"), {
    target: { value: "cro" },
  });
  fireEvent.change(within(dialog).getByLabelText("Note"), {
    target: { value: "Consider meropenem" },
  });
  fireEvent.change(within(dialog).getByLabelText("Note applies"), {
    target: { value: "WHEN_R" },
  });
  fireEvent.click(within(dialog).getByRole("button", { name: "Save" }));
  await waitFor(() =>
    expect(saveReportingRule).toHaveBeenCalledWith(
      expect.objectContaining({
        antibioticId: "cro",
        note: "Consider meropenem",
        noteWhen: "WHEN_R",
      }),
    ),
  );
});

it("shows a rule's note and when it applies", async () => {
  getReportingRules.mockResolvedValue([
    { ...rule, note: "Consider meropenem", noteWhen: "WHEN_R" },
  ]);
  show();
  expect(
    await screen.findByText("When R: Consider meropenem"),
  ).toBeInTheDocument();
});

it("limits a rule note to 1,000 characters and counts them", async () => {
  show();
  fireEvent.click(await screen.findByRole("button", { name: "Add rule" }));
  const dialog = await screen.findByRole("dialog");
  expect(within(dialog).getByLabelText("Note")).toHaveAttribute(
    "maxlength",
    "1000",
  );
  expect(within(dialog).getByText("0/1000")).toBeInTheDocument();
});

it("shows how an interpretation rule changed in its history", async () => {
  getInterpretationRuleHistory.mockResolvedValue([
    {
      revision: 2,
      changedAt: "2026-12-20T10:00:00Z",
      changedBy: "5",
      changedByName: "Kila Lavu",
      before: '{"source":"EUCAST expected phenotypes","active":true}',
      after: '{"source":"EUCAST expected phenotypes 2026","active":true}',
    },
  ]);
  show();
  const table = await screen.findByRole("table", {
    name: "Interpretation rules",
  });
  fireEvent.click(
    within(table).getByRole("button", { name: "History Ampicillin" }),
  );
  expect(await screen.findByText("Kila Lavu")).toBeInTheDocument();
  expect(getInterpretationRuleHistory).toHaveBeenCalledWith("i1");
  const dialog = screen.getByRole("dialog");
  expect(within(dialog).getByText("Version 2")).toBeInTheDocument();
  expect(
    within(dialog).getByText(/EUCAST expected phenotypes 2026/),
  ).toBeInTheDocument();
  expect(within(dialog).queryByText(/Active/)).not.toBeInTheDocument();
});

it("lists interpretation rules on the same page", async () => {
  show();
  const table = await screen.findByRole("table", {
    name: "Interpretation rules",
  });
  expect(within(table).getByText("Klebsiella")).toBeInTheDocument();
  expect(within(table).getByText("Ampicillin")).toBeInTheDocument();
  expect(within(table).getByText("Always R")).toBeInTheDocument();
  expect(
    within(table).getByText("EUCAST expected phenotypes"),
  ).toBeInTheDocument();
  expect(
    within(table).getByRole("columnheader", { name: "Version" }),
  ).toBeInTheDocument();
  expect(within(table).getByText("3")).toBeInTheDocument();
});

it("adds an always resistant rule", async () => {
  saveInterpretationRule.mockResolvedValue({});
  show();
  fireEvent.click(
    await screen.findByRole("button", { name: "Add interpretation rule" }),
  );
  const dialog = await screen.findByRole("dialog");
  fireEvent.change(await within(dialog).findByLabelText("Antibiotic"), {
    target: { value: "amk" },
  });
  fireEvent.change(within(dialog).getByLabelText("Organism group"), {
    target: { value: "Enterobacterales" },
  });
  fireEvent.change(within(dialog).getByLabelText("Source"), {
    target: { value: "Local" },
  });
  fireEvent.click(within(dialog).getByRole("button", { name: "Save" }));
  await waitFor(() =>
    expect(saveInterpretationRule).toHaveBeenCalledWith(
      expect.objectContaining({
        antibioticId: "amk",
        organismGroup: "Enterobacterales",
        interpretation: "RESISTANT",
        source: "Local",
      }),
    ),
  );
  await waitFor(() => expect(getInterpretationRules).toHaveBeenCalledTimes(2));
});

it("asks for an organism or a group and names the interpretation rule in its error", async () => {
  saveInterpretationRule.mockRejectedValue(new Error("Bad Request"));
  show();
  fireEvent.click(
    await screen.findByRole("button", { name: "Add interpretation rule" }),
  );
  const dialog = await screen.findByRole("dialog");
  expect(
    await within(dialog).findByPlaceholderText("Choose an organism"),
  ).toBeInTheDocument();
  expect(
    within(dialog).getByRole("option", { name: "Choose a group" }),
  ).toBeInTheDocument();
  fireEvent.click(within(dialog).getByRole("button", { name: "Save" }));
  expect(
    await within(dialog).findByText(
      "The interpretation rule could not be saved.",
    ),
  ).toBeInTheDocument();
});

it("clears an interpretation rule error when its dialog closes", async () => {
  saveInterpretationRule.mockRejectedValue(new Error("Bad Request"));
  show();
  const add = await screen.findByRole("button", {
    name: "Add interpretation rule",
  });
  fireEvent.click(add);
  const dialog = await screen.findByRole("dialog");
  fireEvent.click(within(dialog).getByRole("button", { name: "Save" }));
  await within(dialog).findByText(
    "The interpretation rule could not be saved.",
  );
  fireEvent.click(within(dialog).getByRole("button", { name: "Cancel" }));
  fireEvent.click(add);
  const reopened = await screen.findByRole("dialog");
  expect(
    within(reopened).queryByText("The interpretation rule could not be saved."),
  ).not.toBeInTheDocument();
});

it("previews what an isolate would report and why", async () => {
  previewReportingRules.mockResolvedValue({
    defaultPanelName: "Gram neg stamp",
    rows: [
      {
        antibioticId: "cro",
        antibioticName: "Ceftriaxone",
        measured: "SUSCEPTIBLE",
        interpretation: "RESISTANT",
        expertRule: "Expert rule: Klebsiella, Ceftriaxone always R",
        reportBehavior: "SUPPRESS_UNLESS_RESISTANT",
        reportRuleId: "r1",
        reported: true,
        note: "Consider meropenem",
      },
    ],
  });
  show();
  await pickPreviewOrganism();
  fireEvent.click(screen.getByRole("button", { name: "Add antibiotic" }));
  fireEvent.change(screen.getByLabelText("Antibiotic 1"), {
    target: { value: "cro" },
  });
  fireEvent.change(screen.getByLabelText("Result 1"), {
    target: { value: "SUSCEPTIBLE" },
  });
  fireEvent.click(screen.getByRole("button", { name: "Preview" }));
  await waitFor(() =>
    expect(previewReportingRules).toHaveBeenCalledWith(
      expect.objectContaining({
        organismId: "ab",
        readings: [{ antibioticId: "cro", interpretation: "SUSCEPTIBLE" }],
      }),
    ),
  );
  const result = await screen.findByRole("table", { name: "Preview result" });
  expect(
    within(result).getByText(
      "Acinetobacter baumannii is always resistant to Ceftriaxone",
    ),
  ).toBeInTheDocument();
  expect(
    within(result).queryByText("Expert rule: Klebsiella, Ceftriaxone always R"),
  ).not.toBeInTheDocument();
  expect(within(result).getByText("Consider meropenem")).toBeInTheDocument();
  expect(screen.getByText("Default panel: Gram neg stamp")).toBeInTheDocument();
});

it("previews for every indication", async () => {
  previewReportingRules.mockResolvedValue({ defaultPanelName: null, rows: [] });
  show();
  await pickPreviewOrganism();
  const indication = screen.getByLabelText("Preview indication");
  expect(optionNames(indication)).toEqual(indications);
  fireEvent.change(indication, { target: { value: "MENINGITIS" } });
  fireEvent.click(screen.getByRole("button", { name: "Preview" }));
  await waitFor(() =>
    expect(previewReportingRules).toHaveBeenCalledWith(
      expect.objectContaining({ clinicalContext: "MENINGITIS" }),
    ),
  );
});

it("previews for an order from a chosen ward", async () => {
  previewReportingRules.mockResolvedValue({ defaultPanelName: null, rows: [] });
  getReportingRules.mockResolvedValue([
    { ...rule, locationIds: ["w3"], locationNames: ["Ward 3"] },
  ]);
  show();
  await pickPreviewOrganism();
  const location = screen.getByLabelText("Preview location or ward");
  expect(optionNames(location)).toEqual(["Any location", "Ward 3"]);
  fireEvent.change(location, { target: { value: "w3" } });
  fireEvent.click(screen.getByRole("button", { name: "Preview" }));
  await waitFor(() =>
    expect(previewReportingRules).toHaveBeenCalledWith(
      expect.objectContaining({ locationId: "w3" }),
    ),
  );
});

it("previews only once an organism is picked and shows results as S, I or R", async () => {
  previewReportingRules.mockResolvedValue({
    defaultPanelName: null,
    rows: [
      {
        antibioticId: "cro",
        antibioticName: "Ceftriaxone",
        measured: "SUSCEPTIBLE",
        interpretation: "SUSCEPTIBLE",
        reportBehavior: "ALWAYS",
        reported: true,
      },
      {
        antibioticId: "cro",
        antibioticName: "Ceftriaxone",
        measured: "RESISTANT",
        interpretation: "RESISTANT",
        reportBehavior: "ALWAYS",
        reported: true,
      },
    ],
  });
  show();
  const button = await screen.findByRole("button", { name: "Preview" });
  expect(button).toBeDisabled();
  await pickPreviewOrganism();
  expect(button).toBeEnabled();
  fireEvent.click(button);
  const result = await screen.findByRole("table", { name: "Preview result" });
  expect(within(result).getAllByText("S")).toHaveLength(2);
  expect(within(result).getAllByText("R")).toHaveLength(2);
});

it("says when a preview could not be run", async () => {
  previewReportingRules.mockRejectedValue(new Error("Bad Request"));
  show();
  await pickPreviewOrganism();
  fireEvent.click(screen.getByRole("button", { name: "Preview" }));
  expect(
    await screen.findByText("The preview could not be run."),
  ).toBeInTheDocument();
});

it("drops an old preview when a new one fails or an input changes", async () => {
  previewReportingRules
    .mockResolvedValueOnce({
      defaultPanelName: null,
      rows: [
        {
          antibioticId: "cro",
          antibioticName: "Ceftriaxone",
          measured: "SUSCEPTIBLE",
          interpretation: "SUSCEPTIBLE",
          reportBehavior: "ALWAYS",
          reported: true,
        },
      ],
    })
    .mockRejectedValueOnce(new Error("Bad Request"))
    .mockResolvedValueOnce({ defaultPanelName: null, rows: [] });
  show();
  await pickPreviewOrganism();
  const button = screen.getByRole("button", { name: "Preview" });
  fireEvent.click(button);
  await screen.findByRole("table", { name: "Preview result" });
  fireEvent.click(button);
  expect(
    await screen.findByText("The preview could not be run."),
  ).toBeInTheDocument();
  expect(
    screen.queryByRole("table", { name: "Preview result" }),
  ).not.toBeInTheDocument();
  fireEvent.click(button);
  await screen.findByRole("table", { name: "Preview result" });
  fireEvent.click(screen.getByRole("button", { name: "Add antibiotic" }));
  expect(
    screen.queryByRole("table", { name: "Preview result" }),
  ).not.toBeInTheDocument();
});

it("downloads the rules in the configuration file format", async () => {
  show();
  expect(await screen.findByRole("link", { name: "Export" })).toHaveAttribute(
    "href",
    expect.stringContaining("/rest/microbiology/admin/reporting-rules/export"),
  );
});
