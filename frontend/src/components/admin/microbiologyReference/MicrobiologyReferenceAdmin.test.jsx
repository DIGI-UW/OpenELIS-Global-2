vi.mock("./api", () => ({
  getReferencePage: vi.fn(),
  getReferenceItem: vi.fn(),
  getReferenceOptions: vi.fn(),
  saveReference: vi.fn(),
  setReferenceActive: vi.fn(),
  getAstPanel: vi.fn(),
  getPanelOrganismCoverage: vi.fn(),
  publishAstPanel: vi.fn(),
  getBreakpointStandards: vi.fn(),
  getDefaultBreakpointStandard: vi.fn(),
  setDefaultBreakpointStandard: vi.fn(),
  getBreakpointStandard: vi.fn(),
  getBreakpointRules: vi.fn(),
  getBreakpointRule: vi.fn(),
  saveBreakpointRule: vi.fn(),
  activateBreakpointStandard: vi.fn(),
  archiveBreakpointStandard: vi.fn(),
  previewBreakpointImport: vi.fn(),
  applyBreakpointImport: vi.fn(),
}));

vi.mock("../../microbiology/OrganismSearch", () => ({
  searchOrganisms: vi.fn().mockResolvedValue([]),
  getOrganism: vi.fn().mockResolvedValue(null),
  organismText: (organism) => organism?.label || "",
}));

import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { BrowserRouter, Route } from "react-router-dom";
import { vi } from "vitest";
import messages from "../../../languages/en.json";
import {
  applyBreakpointImport,
  getBreakpointRules,
  getBreakpointRule,
  getBreakpointStandard,
  getBreakpointStandards,
  getDefaultBreakpointStandard,
  setDefaultBreakpointStandard,
  getReferenceItem,
  getReferenceOptions,
  getReferencePage,
  getAstPanel,
  getPanelOrganismCoverage,
  publishAstPanel,
  previewBreakpointImport,
  saveBreakpointRule,
  saveReference,
  setReferenceActive,
} from "./api";
import AstPanelPage from "./AstPanelPage";
import BreakpointPage from "./BreakpointPage";
import { REFERENCE_DEFINITIONS } from "./definitions";
import MicrobiologyReferenceAdmin from "./MicrobiologyReferenceAdmin";
import ReferenceDataPage from "./ReferenceDataPage";
import { DEFAULT_REFERENCE_QUERY } from "./queryState";

const renderPage = (component) =>
  render(
    <BrowserRouter>
      <IntlProvider locale="en" messages={messages}>
        {component}
      </IntlProvider>
    </BrowserRouter>,
  );

const query = { ...DEFAULT_REFERENCE_QUERY };

const fillOrganism = (dialog) => {
  fireEvent.change(dialog.querySelector("#microbiology-displayName"), {
    target: { value: "Escherichia coli" },
  });
  fireEvent.change(dialog.querySelector("#microbiology-whonetCode"), {
    target: { value: "eco" },
  });
};

beforeEach(() => {
  vi.clearAllMocks();
  getDefaultBreakpointStandard.mockResolvedValue({
    configured: false,
    available: false,
  });
  getReferenceItem.mockResolvedValue({});
  getReferenceOptions.mockResolvedValue([]);
  getPanelOrganismCoverage.mockResolvedValue([]);
});

describe("microbiology reference administration", () => {
  it("loads the complete antibiotic option list for AST panels", async () => {
    getReferencePage.mockResolvedValue({ rows: [], total: 0 });
    getReferenceOptions.mockResolvedValue([]);

    renderPage(<AstPanelPage query={query} setQuery={vi.fn()} />);

    await waitFor(() =>
      expect(getReferenceOptions).toHaveBeenCalledWith(
        "antibiotics",
        expect.any(AbortSignal),
      ),
    );
  });

  it("does not show a breakpoint detail breadcrumb for another section", async () => {
    getReferencePage.mockResolvedValue({ rows: [], total: 0 });
    window.history.pushState(
      {},
      "",
      "/MasterListsPage/MicrobiologyReference/organisms/not-a-breakpoint",
    );

    renderPage(
      <Route path="/MasterListsPage/MicrobiologyReference/:section/:detailId?">
        <MicrobiologyReferenceAdmin />
      </Route>,
    );

    await screen.findByRole("tab", { name: "Organisms" });
    expect(
      screen.queryByText(messages["microbiology.admin.breakpoints.detail"]),
    ).not.toBeInTheDocument();
  });

  it("connects each Carbon tab to an existing tab panel", async () => {
    getReferencePage.mockResolvedValue({ rows: [], total: 0 });
    window.history.pushState(
      {},
      "",
      "/MasterListsPage/MicrobiologyReference/organisms?status=ALL&sort=name&page=1&pageSize=20",
    );

    renderPage(
      <Route path="/MasterListsPage/MicrobiologyReference/:section/:detailId?">
        <MicrobiologyReferenceAdmin />
      </Route>,
    );

    const organismTab = await screen.findByRole("tab", { name: "Organisms" });
    const panelId = organismTab.getAttribute("aria-controls");
    expect(panelId).toBeTruthy();
    expect(document.getElementById(panelId)).toHaveAttribute(
      "role",
      "tabpanel",
    );
  });

  it("renders organism data and writes search state through the URL callback", async () => {
    const user = userEvent.setup();
    const setQuery = vi.fn();
    getReferencePage.mockResolvedValue({
      rows: [
        {
          id: "eco",
          displayName: "Escherichia coli",
          whonetCode: "eco",
          organismGroup: "Enterobacterales",
          labGroups: "Enterobacterales non-ESCPPM; UTI agents",
          initialSignificance: "USUALLY",
          active: true,
        },
      ],
      total: 1,
    });

    renderPage(
      <ReferenceDataPage
        definition={REFERENCE_DEFINITIONS.organisms}
        query={query}
        setQuery={setQuery}
      />,
    );

    expect(await screen.findByText("Escherichia coli")).toBeInTheDocument();
    expect(screen.getByText("Laboratory groups")).toBeInTheDocument();
    expect(screen.getByText("Usually significant")).toBeInTheDocument();
    expect(screen.queryByText("USUALLY")).not.toBeInTheDocument();
    expect(
      screen.getByText("Enterobacterales non-ESCPPM; UTI agents"),
    ).toBeInTheDocument();
    fireEvent.change(
      screen.getByPlaceholderText(messages["microbiology.admin.search"]),
      { target: { value: "coli" } },
    );
    expect(setQuery).toHaveBeenLastCalledWith({ q: "coli" });
    await user.click(
      screen.getByRole("button", {
        name: messages["microbiology.admin.organisms.add"],
      }),
    );
    expect(setQuery).toHaveBeenLastCalledWith({ edit: "new" });
  });

  it("marks the organism fields the server requires", async () => {
    getReferencePage.mockResolvedValue({ rows: [], total: 0 });

    renderPage(
      <ReferenceDataPage
        definition={REFERENCE_DEFINITIONS.organisms}
        query={{ ...query, edit: "new" }}
        setQuery={vi.fn()}
      />,
    );

    const marker = async (name) =>
      (await screen.findAllByText(name))
        .find((node) => node.closest("label"))
        .closest("label")
        .querySelector(".requiredlabel");

    expect(await marker("WHONET code")).not.toBeNull();
    expect(await marker("Susceptibility protocol")).not.toBeNull();
    expect(await marker("Organism group")).toBeNull();
    expect(await marker("Initial significance")).toBeNull();
  });

  it("lets an organism stored with no WHONET code be saved without one", async () => {
    const organism = (whonetCode) => ({
      id: "organism",
      displayName: "Citrobacter koseri",
      whonetCode,
      susceptibilityProtocol: "GENERAL",
      active: true,
    });
    const marker = (dialog) =>
      within(dialog)
        .getAllByText("WHONET code")
        .find((node) => node.closest("label"))
        .closest("label")
        .querySelector(".requiredlabel");
    const open = async (whonetCode) => {
      getReferencePage.mockResolvedValue({
        rows: [organism(whonetCode)],
        total: 1,
      });
      const view = renderPage(
        <ReferenceDataPage
          definition={REFERENCE_DEFINITIONS.organisms}
          query={{ ...query, edit: "organism" }}
          setQuery={vi.fn()}
        />,
      );
      const dialog = await screen.findByRole("dialog");
      return { view, dialog };
    };
    const save = (dialog) =>
      within(dialog).getByRole("button", { name: messages["button.save"] });

    const codeless = await open(null);
    expect(marker(codeless.dialog)).toBeNull();
    expect(save(codeless.dialog)).toBeEnabled();
    codeless.view.unmount();

    const coded = await open("cko");
    expect(marker(coded.dialog)).not.toBeNull();
    fireEvent.change(coded.dialog.querySelector("#microbiology-whonetCode"), {
      target: { value: "" },
    });
    expect(save(coded.dialog)).toBeDisabled();
  });

  it("says why Save is off when a required field is cleared", async () => {
    getReferencePage.mockResolvedValue({
      rows: [
        {
          id: "organism",
          displayName: "Citrobacter koseri",
          whonetCode: "cko",
          susceptibilityProtocol: "GENERAL",
          active: true,
        },
      ],
      total: 1,
    });
    renderPage(
      <ReferenceDataPage
        definition={REFERENCE_DEFINITIONS.organisms}
        query={{ ...query, edit: "organism" }}
        setQuery={vi.fn()}
      />,
    );
    const dialog = await screen.findByRole("dialog");
    const required = messages["error.field.required"];
    expect(within(dialog).queryByText(required)).toBeNull();

    fireEvent.change(dialog.querySelector("#microbiology-whonetCode"), {
      target: { value: "" },
    });

    expect(
      within(dialog).getByRole("button", { name: messages["button.save"] }),
    ).toBeDisabled();
    expect(within(dialog).getByText(required)).toBeInTheDocument();
  });

  it("says a required field is blank when the user tabs past it", async () => {
    const user = userEvent.setup();
    getReferencePage.mockResolvedValue({ rows: [], total: 0 });
    renderPage(
      <ReferenceDataPage
        definition={REFERENCE_DEFINITIONS.organisms}
        query={{ ...query, edit: "new" }}
        setQuery={vi.fn()}
      />,
    );
    const dialog = await screen.findByRole("dialog");
    const required = messages["error.field.required"];
    expect(within(dialog).queryByText(required)).toBeNull();

    await user.click(dialog.querySelector("#microbiology-displayName"));
    await user.tab();

    expect(within(dialog).getByText(required)).toBeInTheDocument();
  });

  it("marks the antibiotic fields the server requires", async () => {
    getReferencePage.mockResolvedValue({ rows: [], total: 0 });

    renderPage(
      <ReferenceDataPage
        definition={REFERENCE_DEFINITIONS.antibiotics}
        query={{ ...query, edit: "new" }}
        setQuery={vi.fn()}
      />,
    );

    const marker = async (name) =>
      (await screen.findAllByText(name))
        .find((node) => node.closest("label"))
        .closest("label")
        .querySelector(".requiredlabel");

    expect(await marker("Name")).not.toBeNull();
    expect(await marker("WHONET code")).not.toBeNull();
    expect(await marker("Class")).toBeNull();
    expect(await marker("Route")).toBeNull();
  });

  it("keeps Save disabled while a required field is blank", async () => {
    const user = userEvent.setup();
    getReferencePage.mockResolvedValue({ rows: [], total: 0 });

    renderPage(
      <ReferenceDataPage
        definition={REFERENCE_DEFINITIONS.organisms}
        query={{ ...query, edit: "new" }}
        setQuery={vi.fn()}
      />,
    );
    const dialog = await screen.findByRole("dialog");
    const save = within(dialog).getByRole("button", {
      name: messages["button.save"],
    });

    await user.type(dialog.querySelector("#microbiology-whonetCode"), "eco");
    await user.type(dialog.querySelector("#microbiology-displayName"), "  ");
    expect(save).toBeDisabled();
    await user.type(
      dialog.querySelector("#microbiology-displayName"),
      "Escherichia coli",
    );
    expect(save).toBeEnabled();
    await user.selectOptions(
      dialog.querySelector("#microbiology-susceptibilityProtocol"),
      "",
    );
    expect(save).toBeDisabled();
  });

  it("drops the saved notice when a later save is refused", async () => {
    const user = userEvent.setup();
    getReferencePage.mockResolvedValue({ rows: [], total: 0 });
    saveReference
      .mockResolvedValueOnce({})
      .mockRejectedValueOnce(new Error("Name is required"));

    renderPage(
      <ReferenceDataPage
        definition={REFERENCE_DEFINITIONS.organisms}
        query={{ ...query, edit: "new" }}
        setQuery={vi.fn()}
      />,
    );
    const dialog = await screen.findByRole("dialog");
    fillOrganism(dialog);
    const save = within(dialog).getByRole("button", {
      name: messages["button.save"],
    });

    await user.click(save);
    expect(
      await screen.findByText(messages["microbiology.admin.saved"]),
    ).toBeInTheDocument();
    await user.click(save);
    expect(await screen.findByText("Name is required")).toBeInTheDocument();
    expect(
      screen.queryByText(messages["microbiology.admin.saved"]),
    ).not.toBeInTheDocument();
  });

  it("returns focus to the exact reference command when the editor closes", async () => {
    const user = userEvent.setup();
    getReferencePage.mockResolvedValue({ rows: [], total: 0 });

    const Harness = () => {
      const [currentQuery, setCurrentQuery] = React.useState(query);
      const setQuery = (updates) =>
        setCurrentQuery((current) => ({ ...current, ...updates }));
      return (
        <ReferenceDataPage
          definition={REFERENCE_DEFINITIONS.organisms}
          query={currentQuery}
          setQuery={setQuery}
        />
      );
    };

    renderPage(<Harness />);
    const add = await screen.findByRole("button", {
      name: messages["microbiology.admin.organisms.add"],
    });
    add.focus();
    await user.keyboard("{Enter}");
    await waitFor(() =>
      expect(document.activeElement?.closest('[role="dialog"]')).not.toBeNull(),
    );

    await user.keyboard("{Escape}");
    await waitFor(() => expect(add).toHaveFocus());

    await user.keyboard("{Enter}");
    await waitFor(() =>
      expect(document.activeElement?.closest('[role="dialog"]')).not.toBeNull(),
    );
    const activeDialog = document.activeElement.closest('[role="dialog"]');
    fillOrganism(activeDialog);
    await user.click(
      within(activeDialog).getByRole("button", {
        name: messages["button.save"],
      }),
    );
    await waitFor(() => expect(saveReference).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(add).toHaveFocus());
  });

  it("adds a culture purpose and keeps an existing purpose's code fixed", async () => {
    saveReference.mockResolvedValue({ id: "purpose-1" });
    getReferencePage.mockResolvedValue({ rows: [], total: 0 });
    const view = renderPage(
      <ReferenceDataPage
        definition={REFERENCE_DEFINITIONS["culture-purposes"]}
        query={{ ...query, edit: "new" }}
        setQuery={vi.fn()}
      />,
    );
    const dialog = await screen.findByRole("dialog");
    fireEvent.change(dialog.querySelector("#microbiology-code"), {
      target: { value: "OUTREACH_CLINIC" },
    });
    fireEvent.change(dialog.querySelector("#microbiology-displayName"), {
      target: { value: "Outreach clinic" },
    });
    fireEvent.change(dialog.querySelector("#microbiology-surveillanceUse"), {
      target: { value: "INCLUDE" },
    });
    fireEvent.click(
      within(dialog).getByRole("button", { name: messages["button.save"] }),
    );
    await waitFor(() =>
      expect(saveReference).toHaveBeenCalledWith(
        "culture-purposes",
        expect.objectContaining({
          code: "OUTREACH_CLINIC",
          displayName: "Outreach clinic",
          surveillanceUse: "INCLUDE",
        }),
      ),
    );
    view.unmount();

    getReferencePage.mockResolvedValue({
      rows: [
        {
          id: "purpose-1",
          code: "OUTREACH_CLINIC",
          displayName: "Outreach clinic",
          surveillanceUse: "INCLUDE",
          active: true,
        },
      ],
      total: 1,
    });
    renderPage(
      <ReferenceDataPage
        definition={REFERENCE_DEFINITIONS["culture-purposes"]}
        query={{ ...query, edit: "purpose-1" }}
        setQuery={vi.fn()}
      />,
    );
    expect(
      (await screen.findByRole("dialog")).querySelector("#microbiology-code"),
    ).toBeDisabled();
  });

  it("names whether each culture purpose is for patient or environmental samples", async () => {
    getReferencePage.mockResolvedValue({
      rows: [
        {
          id: "purpose-1",
          code: "DIAGNOSTIC",
          displayName: "Diagnostic",
          environmental: false,
          surveillanceUse: "INCLUDE",
          active: true,
        },
        {
          id: "purpose-2",
          code: "ROUTINE_MONITORING",
          displayName: "Routine monitoring",
          environmental: true,
          surveillanceUse: "INCLUDE",
          active: true,
        },
      ],
      total: 2,
    });
    renderPage(
      <ReferenceDataPage
        definition={REFERENCE_DEFINITIONS["culture-purposes"]}
        query={query}
        setQuery={vi.fn()}
      />,
    );

    const diagnostic = (await screen.findByText("Diagnostic")).closest("tr");
    expect(
      within(diagnostic).getByText(
        messages["microbiology.admin.culturePurposes.kind.clinical"],
      ),
    ).toBeInTheDocument();
    expect(
      within(screen.getByText("Routine monitoring").closest("tr")).getByText(
        messages["microbiology.admin.culturePurposes.kind.environmental"],
      ),
    ).toBeInTheDocument();
  });

  it("says why a reference entry could not be made unavailable", async () => {
    getReferencePage.mockResolvedValue({
      rows: [
        {
          id: "purpose-1",
          code: "DIAGNOSTIC",
          displayName: "Diagnostic",
          surveillanceUse: "INCLUDE",
          active: true,
        },
      ],
      total: 1,
    });
    setReferenceActive.mockRejectedValue(
      new Error("New cases default to this purpose"),
    );
    getReferenceItem.mockResolvedValue({
      id: "purpose-1",
      code: "DIAGNOSTIC",
      displayName: "Diagnostic",
      active: true,
    });
    renderPage(
      <ReferenceDataPage
        definition={REFERENCE_DEFINITIONS["culture-purposes"]}
        query={{ ...query, edit: "deactivate:purpose-1" }}
        setQuery={vi.fn()}
      />,
    );
    fireEvent.click(await screen.findByRole("button", { name: /Deactivate$/ }));

    expect(
      await screen.findByText("New cases default to this purpose"),
    ).toBeInTheDocument();
  });

  it("renders Patient Origins as a read-only Carbon reference list", async () => {
    const setQuery = vi.fn();
    getReferencePage.mockResolvedValue({
      rows: [
        {
          id: "origin-1",
          code: "INPATIENT",
          displayName: "Inpatient",
          whonetCode: "INP",
          active: true,
        },
      ],
      total: 1,
    });

    renderPage(
      <ReferenceDataPage
        definition={REFERENCE_DEFINITIONS["patient-origins"]}
        query={query}
        setQuery={setQuery}
      />,
    );

    expect(await screen.findByText("Inpatient")).toBeInTheDocument();
    expect(screen.getByText("INPATIENT")).toBeInTheDocument();
    expect(screen.getByText("INP")).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: /Add patient origin/i }),
    ).toBeNull();
    expect(screen.queryByRole("button", { name: "Options" })).toBeNull();
  });

  it("reconciles Carbon rows when a reference response becomes filtered", async () => {
    const setQuery = vi.fn();
    getReferencePage.mockImplementation((_resource, requestQuery) =>
      Promise.resolve({
        rows: requestQuery.includes("q=Long-term+Care")
          ? [
              {
                id: "origin-2",
                code: "LONG_TERM_CARE",
                displayName: "Long-term Care",
                whonetCode: "LTC",
                active: true,
              },
            ]
          : [
              {
                id: "origin-1",
                code: "INPATIENT",
                displayName: "Inpatient",
                whonetCode: "INP",
                active: true,
              },
              {
                id: "origin-2",
                code: "LONG_TERM_CARE",
                displayName: "Long-term Care",
                whonetCode: "LTC",
                active: true,
              },
            ],
        total: requestQuery.includes("q=Long-term+Care") ? 1 : 2,
      }),
    );
    const view = renderPage(
      <ReferenceDataPage
        definition={REFERENCE_DEFINITIONS["patient-origins"]}
        query={query}
        setQuery={setQuery}
      />,
    );
    expect(await screen.findByText("Inpatient")).toBeInTheDocument();

    view.rerender(
      <BrowserRouter>
        <IntlProvider locale="en" messages={messages}>
          <ReferenceDataPage
            definition={REFERENCE_DEFINITIONS["patient-origins"]}
            query={{ ...query, q: "Long-term Care" }}
            setQuery={setQuery}
          />
        </IntlProvider>
      </BrowserRouter>,
    );

    expect(await screen.findByText("Long-term Care")).toBeInTheDocument();
    expect(screen.queryByText("Inpatient")).toBeNull();
  });

  it("opens the AST panel editor through canonical edit state", async () => {
    const user = userEvent.setup();
    const setQuery = vi.fn();
    getReferencePage.mockImplementation((resource) =>
      Promise.resolve({ rows: [], total: 0, resource }),
    );

    renderPage(<AstPanelPage query={query} setQuery={setQuery} />);

    await user.click(
      await screen.findByRole("button", {
        name: messages["microbiology.admin.astPanels.add"],
      }),
    );
    expect(setQuery).toHaveBeenCalledWith({ edit: "new" });
  });

  it("returns focus after the AST panel editor closes", async () => {
    const user = userEvent.setup();
    getReferencePage.mockResolvedValue({ rows: [], total: 0 });

    const Harness = () => {
      const [currentQuery, setCurrentQuery] = React.useState(query);
      const setQuery = (updates) =>
        setCurrentQuery((current) => ({ ...current, ...updates }));
      return <AstPanelPage query={currentQuery} setQuery={setQuery} />;
    };

    renderPage(<Harness />);
    const add = await screen.findByRole("button", {
      name: messages["microbiology.admin.astPanels.add"],
    });
    add.focus();
    await user.keyboard("{Enter}");
    await waitFor(() =>
      expect(document.activeElement?.closest('[role="dialog"]')).not.toBeNull(),
    );
    await user.keyboard("{Escape}");
    await waitFor(() => expect(add).toHaveFocus());
  });

  it("returns focus after the breakpoint import closes", async () => {
    const user = userEvent.setup();
    getBreakpointStandards.mockResolvedValue({ rows: [], total: 0 });

    const Harness = () => {
      const [currentQuery, setCurrentQuery] = React.useState(query);
      const setQuery = (updates) =>
        setCurrentQuery((current) => ({ ...current, ...updates }));
      return (
        <BreakpointPage
          basePath="/MasterListsPage"
          query={currentQuery}
          setQuery={setQuery}
        />
      );
    };

    renderPage(<Harness />);
    const importCsv = await screen.findByRole("button", {
      name: messages["microbiology.admin.breakpoints.import"],
    });
    importCsv.focus();
    await user.keyboard("{Enter}");
    await waitFor(() =>
      expect(document.activeElement?.closest('[role="dialog"]')).not.toBeNull(),
    );
    await user.keyboard("{Escape}");
    await waitFor(() => expect(importCsv).toHaveFocus());
  });

  it("renders the refreshed AST panel rows after publishing a version", async () => {
    const user = userEvent.setup();
    let published = false;
    const antibiotic = {
      id: "cip",
      displayName: "Ciprofloxacin",
      whonetCode: "CIP",
      active: true,
    };
    const version = (id, versionNumber, current) => ({
      id,
      logicalKey: "panel-logical-key",
      name: "Gram negative panel",
      versionNumber,
      current,
      active: true,
      antibiotics: [
        {
          id: `panel-row-${versionNumber}`,
          antibioticId: antibiotic.id,
          antibioticName: antibiotic.displayName,
          whonetCode: antibiotic.whonetCode,
        },
      ],
    });
    const firstVersion = version("panel-v1", 1, true);
    const historicalVersion = version("panel-v1", 1, false);
    const secondVersion = version("panel-v2", 2, true);

    getReferencePage.mockImplementation((resource) => {
      if (resource === "antibiotics") {
        return Promise.resolve({ rows: [antibiotic], total: 1 });
      }
      return Promise.resolve({
        rows: published ? [secondVersion, historicalVersion] : [firstVersion],
        total: published ? 2 : 1,
      });
    });
    getAstPanel.mockResolvedValue(firstVersion);
    publishAstPanel.mockImplementation(() => {
      published = true;
      return Promise.resolve(secondVersion);
    });

    const Harness = () => {
      const [currentQuery, setCurrentQuery] = React.useState({
        ...query,
        edit: firstVersion.id,
      });
      const setQuery = (updates) =>
        setCurrentQuery((current) => ({ ...current, ...updates }));
      return <AstPanelPage query={currentQuery} setQuery={setQuery} />;
    };

    renderPage(<Harness />);
    await user.click(
      await screen.findByRole("button", {
        name: messages["microbiology.admin.astPanels.publishVersion"],
      }),
    );
    await user.click(
      await screen.findByRole("button", {
        name: messages["microbiology.admin.astPanels.publishVersion"],
      }),
    );

    const publishedRow = await screen.findByRole("row", {
      name: /Gram negative panel.*v2.*Current.*Active/,
    });
    expect(publishedRow).toBeInTheDocument();
    expect(within(publishedRow).getByText(/^v\d+$/)).toHaveTextContent("v2");
    expect(
      screen.getByRole("row", {
        name: /Gram negative panel.*v1.*Historical.*Active/,
      }),
    ).toBeInTheDocument();
  });

  it("filters the panel antibiotic picker by what is typed", async () => {
    const panel = {
      id: "panel-v1",
      logicalKey: "panel-logical-key",
      name: "Gram negative panel",
      versionNumber: 1,
      current: true,
      active: true,
      antibiotics: [],
    };
    getReferencePage.mockResolvedValue({ rows: [panel], total: 1 });
    getReferenceOptions.mockResolvedValue([
      { id: "gen", label: "Gentamicin", code: "GEN" },
      { id: "amk", label: "Amikacin", code: "AMK" },
    ]);
    getAstPanel.mockResolvedValue(panel);

    renderPage(
      <AstPanelPage query={{ ...query, edit: panel.id }} setQuery={vi.fn()} />,
    );

    fireEvent.change(
      await screen.findByRole("combobox", { name: "Antibiotic" }),
      { target: { value: "genta" } },
    );

    expect(
      await screen.findByRole("option", { name: "Gentamicin (GEN)" }),
    ).toBeInTheDocument();
    expect(
      screen.queryByRole("option", { name: "Amikacin (AMK)" }),
    ).not.toBeInTheDocument();
  });

  it("edits panel antibiotics without a tier or report behavior", async () => {
    const user = userEvent.setup();
    const panel = {
      id: "panel-v1",
      logicalKey: "panel-logical-key",
      name: "Gram negative panel",
      versionNumber: 1,
      current: true,
      active: true,
      antibiotics: [
        {
          id: "panel-row-1",
          antibioticId: "cip",
          antibioticName: "Ciprofloxacin",
          whonetCode: "CIP",
        },
      ],
    };
    getReferencePage.mockResolvedValue({ rows: [panel], total: 1 });
    getReferenceOptions.mockResolvedValue([
      { id: "gen", label: "Gentamicin", code: "GEN" },
    ]);
    getAstPanel.mockResolvedValue(panel);
    publishAstPanel.mockResolvedValue({
      ...panel,
      id: "panel-v2",
      versionNumber: 2,
    });

    renderPage(
      <AstPanelPage query={{ ...query, edit: panel.id }} setQuery={vi.fn()} />,
    );

    expect(await screen.findByText("Ciprofloxacin")).toBeInTheDocument();
    expect(screen.queryByLabelText("Tier")).not.toBeInTheDocument();
    expect(screen.queryByLabelText("Report behavior")).not.toBeInTheDocument();

    fireEvent.change(screen.getByRole("combobox", { name: "Antibiotic" }), {
      target: { value: "Gentamicin" },
    });
    fireEvent.click(
      await screen.findByRole("option", { name: "Gentamicin (GEN)" }),
    );
    await user.click(screen.getByRole("button", { name: "Add" }));
    expect(await screen.findByText("Gentamicin")).toBeInTheDocument();
    await user.click(
      screen.getByRole("button", {
        name: messages["microbiology.admin.astPanels.publishVersion"],
      }),
    );
    await user.click(
      await screen.findByRole("button", {
        name: messages["microbiology.admin.astPanels.publishVersion"],
      }),
    );

    await waitFor(() => expect(publishAstPanel).toHaveBeenCalledTimes(1));
    const rows = publishAstPanel.mock.calls[0][0].antibiotics;
    expect(rows.map((row) => row.antibioticId)).toEqual(["cip", "gen"]);
    rows.forEach((row) => {
      expect(row).not.toHaveProperty("tier");
      expect(row).not.toHaveProperty("reportBehavior");
    });
  });

  it("ranks default-for organisms by breakpoint coverage and publishes the chosen ones", async () => {
    const user = userEvent.setup();
    const panel = {
      id: "panel-v1",
      name: "Urine GN",
      versionNumber: 1,
      susceptibilityProtocol: "GENERAL",
      current: true,
      active: true,
      defaultFor: ["Acinetobacter"],
      antibiotics: [
        {
          antibioticId: "cip",
          antibioticName: "Ciprofloxacin",
          whonetCode: "CIP",
        },
      ],
    };
    getReferencePage.mockResolvedValue({ rows: [panel], total: 1 });
    getAstPanel.mockResolvedValue(panel);
    getPanelOrganismCoverage.mockResolvedValue([
      { value: "Escherichia coli", group: false, covered: 1, total: 1 },
      { value: "Enterobacterales", group: true, covered: 1, total: 1 },
      {
        value: "Streptococcus pneumoniae",
        group: false,
        covered: 0,
        total: 1,
      },
    ]);
    publishAstPanel.mockResolvedValue({ ...panel, id: "panel-v2" });

    renderPage(
      <AstPanelPage query={{ ...query, edit: panel.id }} setQuery={vi.fn()} />,
    );

    expect(await screen.findByText("Ciprofloxacin")).toBeInTheDocument();
    await waitFor(() =>
      expect(getPanelOrganismCoverage).toHaveBeenCalledWith(
        ["cip"],
        "GENERAL",
        expect.anything(),
      ),
    );
    expect(screen.getByText("Acinetobacter")).toBeInTheDocument();
    await user.click(screen.getByPlaceholderText("Search organisms or groups"));
    const menu = () =>
      within(document.getElementById("microbiology-panel-default-for__menu"));
    await waitFor(() => expect(menu().getAllByRole("option")).toHaveLength(3));
    expect(
      menu()
        .getAllByRole("option")
        .map((option) => option.textContent),
    ).toEqual([
      "Escherichia coli · 1 of 1 with breakpoints",
      "Enterobacterales (group) · 1 of 1 with breakpoints",
      "Acinetobacter",
    ]);

    await user.click(
      screen.getByText(
        "Show organisms with no breakpoints for these antibiotics",
      ),
    );
    await user.click(screen.getByPlaceholderText("Search organisms or groups"));
    expect(
      await screen.findByRole("option", {
        name: "Streptococcus pneumoniae · 0 of 1 with breakpoints",
      }),
    ).toBeInTheDocument();
    await user.click(
      screen.getByRole("option", {
        name: "Escherichia coli · 1 of 1 with breakpoints",
      }),
    );
    expect(screen.getByText("Escherichia coli")).toBeInTheDocument();
    await user.click(
      screen.getByRole("button", {
        name: messages["microbiology.admin.astPanels.publishVersion"],
      }),
    );
    await user.click(
      await screen.findByRole("button", {
        name: messages["microbiology.admin.astPanels.publishVersion"],
      }),
    );

    await waitFor(() => expect(publishAstPanel).toHaveBeenCalledTimes(1));
    expect(publishAstPanel.mock.calls[0][0].defaultFor).toEqual([
      "Acinetobacter",
      "Escherichia coli",
    ]);
  });

  it("requires impact confirmation before deactivating a referenced organism", async () => {
    const user = userEvent.setup();
    const setQuery = vi.fn();
    getReferencePage.mockResolvedValue({
      rows: [
        {
          id: "eco",
          displayName: "Escherichia coli",
          whonetCode: "eco",
          organismGroup: "Enterobacterales",
          initialSignificance: "USUALLY",
          active: true,
          referenceCount: 3,
        },
      ],
      total: 1,
    });
    setReferenceActive.mockResolvedValue({});
    getReferenceItem.mockResolvedValue({
      id: "eco",
      displayName: "Escherichia coli",
      active: true,
      referenceCount: 3,
    });

    renderPage(
      <ReferenceDataPage
        definition={REFERENCE_DEFINITIONS.organisms}
        query={{ ...query, edit: "deactivate:eco" }}
        setQuery={setQuery}
      />,
    );

    expect(
      await screen.findByText(/3 existing workflow records/),
    ).toBeInTheDocument();
    await user.click(
      screen.getByRole("button", {
        name: /Deactivate$/,
      }),
    );
    expect(setReferenceActive).toHaveBeenCalledWith("organisms", "eco", false);
  });

  it("saves an active edition as the site default without changing its rules", async () => {
    const user = userEvent.setup();
    getBreakpointStandard.mockResolvedValue({
      id: "std-eu",
      authority: "EUCAST",
      version: "2026-2026.1",
      lifecycleStatus: "ACTIVE",
      configurationManaged: true,
    });
    getBreakpointRules.mockResolvedValue({ rows: [], total: 0 });
    setDefaultBreakpointStandard.mockResolvedValue({
      configured: true,
      available: true,
      standardId: "std-eu",
      authority: "EUCAST",
      version: "2026-2026.1",
    });
    renderPage(
      <BreakpointPage
        standardId="std-eu"
        basePath="/MasterListsPage"
        query={query}
        setQuery={vi.fn()}
      />,
    );
    const button = await screen.findByRole("button", {
      name: "Use as default",
    });
    await user.click(button);
    expect(setDefaultBreakpointStandard).toHaveBeenCalledWith("std-eu");
    expect(
      await screen.findByText(/EUCAST 2026-2026.1 is preselected/),
    ).toBeInTheDocument();
    expect(button).toBeDisabled();
    expect(saveBreakpointRule).not.toHaveBeenCalled();
  });

  it("renders breakpoint lifecycle detail and opens activation state", async () => {
    const user = userEvent.setup();
    const setQuery = vi.fn();
    getBreakpointStandard.mockResolvedValue({
      id: "std-1",
      authority: "CLSI",
      version: "SYNTH-2026",
      lifecycleStatus: "LOADED",
      ruleCount: 1,
    });
    getBreakpointRules.mockResolvedValue({
      rows: [
        {
          id: "rule-1",
          organismName: "Escherichia coli",
          antibioticName: "Ciprofloxacin",
          antibioticCode: "CIP",
          method: "MIC",
          susceptibleValue: 1,
          resistantValue: 4,
          seeded: true,
        },
      ],
      total: 1,
    });

    renderPage(
      <BreakpointPage
        standardId="std-1"
        basePath="/MasterListsPage"
        query={query}
        setQuery={setQuery}
      />,
    );

    expect(await screen.findByText("CLSI SYNTH-2026")).toBeInTheDocument();
    expect(screen.getByText("Escherichia coli")).toBeInTheDocument();
    await user.click(
      screen.getByRole("button", {
        name: messages["microbiology.admin.breakpoints.activate"],
      }),
    );
    expect(setQuery).toHaveBeenCalledWith({ edit: "activate" });
  });

  it("marks an inactive rule and names an any-organism rule", async () => {
    getBreakpointStandard.mockResolvedValue({
      id: "std-1",
      authority: "CLSI",
      version: "SYNTH-2026",
      lifecycleStatus: "LOADED",
      ruleCount: 2,
    });
    getBreakpointRules.mockResolvedValue({
      rows: [
        {
          id: "rule-1",
          organismName: "Escherichia coli",
          antibioticName: "Ciprofloxacin",
          antibioticCode: "CIP",
          method: "MIC",
          susceptibleValue: 1,
          resistantValue: 4,
          seeded: true,
          active: true,
        },
        {
          id: "rule-3",
          organismName: "Klebsiella pneumoniae",
          antibioticName: "Ciprofloxacin",
          antibioticCode: "CIP",
          method: "ZONE",
          diskContent: "5ug",
          susceptibleValue: 25,
          resistantValue: 21,
          seeded: true,
          active: true,
        },
        {
          id: "rule-2",
          antibioticName: "Gentamicin",
          antibioticCode: "GEN",
          method: "MIC",
          susceptibleValue: 2,
          resistantValue: 8,
          seeded: true,
          active: false,
        },
      ],
      total: 2,
    });

    renderPage(
      <BreakpointPage
        standardId="std-1"
        basePath="/MasterListsPage"
        query={query}
        setQuery={vi.fn()}
      />,
    );

    const anyOrganism = (await screen.findByText("Any organism")).closest("tr");
    expect(within(anyOrganism).getByText("Inactive")).toBeInTheDocument();
    const coli = screen.getByText("Escherichia coli").closest("tr");
    expect(within(coli).queryByText("Inactive")).not.toBeInTheDocument();
    expect(screen.getByText("Disk content")).toBeInTheDocument();
    expect(
      within(screen.getByText("Klebsiella pneumoniae").closest("tr")).getByText(
        "5ug",
      ),
    ).toBeInTheDocument();
  });

  it("clears an applied import preview when Cancel closes the modal", async () => {
    const user = userEvent.setup();
    const csv = "publisher,version\nCLSI,SYNTH-UAT";
    getBreakpointStandards.mockResolvedValue({ rows: [], total: 0 });
    previewBreakpointImport.mockResolvedValue({
      previewToken: "preview-1",
      validRows: 1,
      skippedRows: 0,
      unchangedRows: 0,
      errors: [],
    });
    applyBreakpointImport.mockResolvedValue({
      previewToken: "preview-1",
      validRows: 1,
      skippedRows: 0,
      unchangedRows: 0,
      importedRows: 1,
      errors: [],
    });

    const Harness = () => {
      const [currentQuery, setCurrentQuery] = React.useState(query);
      const setQuery = (updates) =>
        setCurrentQuery((current) => ({ ...current, ...updates }));
      return (
        <BreakpointPage
          basePath="/MasterListsPage"
          query={currentQuery}
          setQuery={setQuery}
        />
      );
    };

    const { container } = renderPage(<Harness />);
    await user.click(
      await screen.findByRole("button", {
        name: messages["microbiology.admin.breakpoints.import"],
      }),
    );
    const file = new File([csv], "synthetic.csv", { type: "text/csv" });
    if (!file.text) {
      Object.defineProperty(file, "text", {
        value: () => Promise.resolve(csv),
      });
    }
    await user.upload(container.querySelector('input[type="file"]'), file);
    expect(await screen.findByText("1 valid")).toBeInTheDocument();
    await user.click(
      screen.getByRole("button", {
        name: messages["microbiology.admin.breakpoints.applyValid"],
      }),
    );
    expect(await screen.findByText("1 imported")).toBeInTheDocument();
    expect(applyBreakpointImport).toHaveBeenCalledWith("preview-1");

    await user.click(
      screen.getByRole("button", { name: messages["button.cancel"] }),
    );
    await user.click(
      screen.getByRole("button", {
        name: messages["microbiology.admin.breakpoints.import"],
      }),
    );

    expect(screen.queryByText("1 valid")).not.toBeInTheDocument();
    expect(container.querySelector('input[type="file"]')).not.toBeNull();
  });

  it("lists the refreshed standards when an import pushes one off the page", async () => {
    const user = userEvent.setup();
    const csv = "publisher,version\nCLSI,SYNTH-NEW";
    const standard = (id, version) => ({
      id,
      authority: "CLSI",
      version,
      lifecycleStatus: "LOADED",
      ruleCount: 0,
    });
    let imported = false;
    getBreakpointStandards.mockImplementation(() =>
      Promise.resolve(
        imported
          ? {
              rows: [standard("new", "SYNTH-NEW"), standard("a", "SYNTH-A")],
              total: 3,
            }
          : {
              rows: [standard("a", "SYNTH-A"), standard("b", "SYNTH-B")],
              total: 2,
            },
      ),
    );
    previewBreakpointImport.mockResolvedValue({
      previewToken: "preview-1",
      validRows: 1,
      skippedRows: 0,
      unchangedRows: 0,
      errors: [],
    });
    applyBreakpointImport.mockImplementation(() => {
      imported = true;
      return Promise.resolve({
        previewToken: "preview-1",
        validRows: 1,
        skippedRows: 0,
        unchangedRows: 0,
        importedRows: 1,
        errors: [],
      });
    });

    const Harness = () => {
      const [currentQuery, setCurrentQuery] = React.useState(query);
      const setQuery = (updates) =>
        setCurrentQuery((current) => ({ ...current, ...updates }));
      return (
        <BreakpointPage
          basePath="/MasterListsPage"
          query={currentQuery}
          setQuery={setQuery}
        />
      );
    };

    const { container } = renderPage(<Harness />);
    expect(await screen.findByText("SYNTH-B")).toBeInTheDocument();
    await user.click(
      screen.getByRole("button", {
        name: messages["microbiology.admin.breakpoints.import"],
      }),
    );
    const file = new File([csv], "synthetic.csv", { type: "text/csv" });
    if (!file.text) {
      Object.defineProperty(file, "text", {
        value: () => Promise.resolve(csv),
      });
    }
    await user.upload(container.querySelector('input[type="file"]'), file);
    await user.click(
      await screen.findByRole("button", {
        name: messages["microbiology.admin.breakpoints.applyValid"],
      }),
    );

    expect(await screen.findByText("SYNTH-NEW")).toBeInTheDocument();
    expect(screen.queryByText("SYNTH-B")).toBeNull();
  });

  it("shows a strict MGIT critical concentration as above its cut-off", async () => {
    getBreakpointStandard.mockResolvedValue({
      id: "std-1",
      authority: "WHO",
      version: "2024",
      lifecycleStatus: "LOADED",
    });
    getBreakpointRules.mockResolvedValue({
      rows: [
        {
          id: "rule-1",
          method: "MGIT",
          breakpointType: "MIC",
          organismName: "Mycobacterium tuberculosis",
          antibioticName: "Isoniazid",
          susceptibleValue: 0.1,
          resistantValue: 0.1,
          resistantInclusive: false,
          seeded: true,
        },
      ],
      total: 1,
    });
    renderPage(
      <BreakpointPage
        standardId="std-1"
        basePath="/MasterListsPage"
        query={query}
        setQuery={vi.fn()}
      />,
    );
    expect(await screen.findByText("> 0.1")).toBeInTheDocument();
  });

  it.each(["rule:rule-1", "rule:new"])(
    "keeps package rules read-only even with edit link %s",
    async (edit) => {
      getBreakpointStandard.mockResolvedValue({
        id: "std-1",
        authority: "EUCAST",
        version: "2026-2026.1",
        lifecycleStatus: "LOADED",
        configurationManaged: true,
      });
      getBreakpointRules.mockResolvedValue({
        rows: [
          {
            id: "rule-1",
            method: "MIC",
            breakpointType: "MIC",
            organismName: "Synthetic organism",
            antibioticName: "Synthetic agent",
            susceptibleValue: 0.0001,
            resistantValue: 0.0001,
            resistantInclusive: false,
            seeded: true,
          },
        ],
        total: 1,
      });
      renderPage(
        <BreakpointPage
          standardId="std-1"
          basePath="/MasterListsPage"
          query={{ ...query, edit }}
          setQuery={vi.fn()}
        />,
      );
      await screen.findByText(
        messages["microbiology.admin.breakpoints.configurationManaged.title"],
      );
      expect(await screen.findByText("> 0.0001")).toBeInTheDocument();
      expect(
        screen.queryByLabelText(messages["microbiology.admin.field.notes"]),
      ).not.toBeInTheDocument();
      expect(
        screen.queryByRole("button", {
          name: messages["microbiology.admin.breakpoints.correction.add"],
        }),
      ).not.toBeInTheDocument();
      expect(
        screen.queryByRole("button", {
          name: messages["microbiology.admin.actions"],
        }),
      ).not.toBeInTheDocument();
      expect(saveBreakpointRule).not.toHaveBeenCalled();
    },
  );

  it("names a WHONET rule by its organism level and site of infection", async () => {
    getBreakpointStandard.mockResolvedValue({
      id: "std-1",
      authority: "CLSI",
      version: "2026-2026.4",
      lifecycleStatus: "LOADED",
      configurationManaged: true,
    });
    getBreakpointRules.mockResolvedValue({
      rows: [
        {
          id: "rule-1",
          method: "ZONE",
          organismCodeType: "FAMILY_CODE",
          organismCode: "EBC",
          siteOfInfection: "Meningitis",
          diskContent: "30 mcg",
          antibioticName: "Amikacin",
          antibioticCode: "AMK",
        },
        {
          id: "rule-2",
          method: "MIC",
          organismName: "Klebsiella pneumoniae",
          organismCodeType: "WHONET_ORG_CODE",
          organismCode: "kpn",
          antibioticName: "Amikacin",
          antibioticCode: "AMK",
        },
      ],
      total: 2,
    });
    renderPage(
      <BreakpointPage
        standardId="std-1"
        basePath="/MasterListsPage"
        query={query}
        setQuery={vi.fn()}
      />,
    );
    expect(
      await screen.findByText("Family EBC, Meningitis"),
    ).toBeInTheDocument();
    expect(screen.getByText("Klebsiella pneumoniae")).toBeInTheDocument();
    expect(
      within(
        screen.getByText("Family EBC, Meningitis").closest("tr"),
      ).getByText("30 mcg"),
    ).toBeInTheDocument();
  });

  it("loads a directly linked breakpoint correction and saves it as local", async () => {
    const user = userEvent.setup();
    const setQuery = vi.fn();
    getBreakpointStandard.mockResolvedValue({
      id: "std-1",
      authority: "CLSI",
      version: "SYNTH-2026",
      lifecycleStatus: "LOADED",
    });
    getBreakpointRules.mockResolvedValue({ rows: [], total: 0 });
    getBreakpointRule.mockResolvedValue({
      id: "rule-1",
      standardId: "std-1",
      organismGroup: "Enterobacterales",
      antibioticId: "cip",
      method: "MIC",
      breakpointType: "MIC",
      susceptibleValue: 1,
      resistantValue: 4,
      active: true,
      locallyCustomized: true,
    });
    getReferenceOptions.mockImplementation((resource) => {
      if (resource === "lab-organism-groups")
        return Promise.resolve([
          { id: "Enterobacterales", label: "Enterobacterales" },
        ]);
      if (resource === "antibiotics")
        return Promise.resolve([{ id: "cip", label: "Ciprofloxacin" }]);
      return Promise.resolve([]);
    });
    saveBreakpointRule.mockResolvedValue({ id: "rule-1" });

    renderPage(
      <BreakpointPage
        standardId="std-1"
        basePath="/MasterListsPage"
        query={{ ...query, edit: "rule:rule-1" }}
        setQuery={setQuery}
      />,
    );

    const notes = await screen.findByLabelText(
      messages["microbiology.admin.field.notes"],
    );
    expect(
      await screen.findByRole("option", { name: "Enterobacterales" }),
    ).toBeInTheDocument();
    await user.type(notes, "Local verification");
    await user.click(
      screen.getByRole("button", { name: messages["button.save"] }),
    );

    expect(saveBreakpointRule).toHaveBeenCalledWith(
      "std-1",
      expect.objectContaining({
        id: "rule-1",
        organismGroup: "Enterobacterales",
        antibioticId: "cip",
        notes: "Local verification",
      }),
    );
  });
});
