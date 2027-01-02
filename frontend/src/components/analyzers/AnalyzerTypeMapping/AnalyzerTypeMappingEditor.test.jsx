import React from "react";
import { render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter, Route, useLocation } from "react-router-dom";
import { vi } from "vitest";
import messages from "../../../languages/en.json";
import {
  applyAnalyzerMapping,
  confirmAnalyzerMapping,
  getAnalyzer,
  getAnalyzerMapping,
  getAnalyzerMappingComponents,
  getAnalyzerMappingResultOptions,
  getAnalyzerMappingTests,
  getAnalyzerTypeCatalog,
  getAnalyzerTypeDefaults,
  getAnalyzerTypeRevision,
  saveAnalyzerMapping,
} from "../../../services/analyzerService";
import AnalyzerTypeMappingEditor from "./AnalyzerTypeMappingEditor";

vi.mock("../../../services/analyzerService", () => ({
  applyAnalyzerMapping: vi.fn(),
  confirmAnalyzerMapping: vi.fn(),
  getAnalyzer: vi.fn(),
  getAnalyzerMapping: vi.fn(),
  getAnalyzerMappingComponents: vi.fn(),
  getAnalyzerMappingResultOptions: vi.fn(),
  getAnalyzerMappingTests: vi.fn(),
  getAnalyzerTypeCatalog: vi.fn(),
  getAnalyzerTypeDefaults: vi.fn(),
  getAnalyzerTypeRevision: vi.fn(),
  saveAnalyzerMapping: vi.fn(),
}));

const recognition = {
  recognitionFingerprint: `sha256:${"c".repeat(64)}`,
  mode: "RULES",
  description: "Control results are recognized by specimen identifiers.",
  affirmedNoControlResults: false,
  conditions: [
    {
      key: "positive-control",
      kind: "SPECIMEN_ID_STARTS_WITH",
      sourceLabel: "Specimen ID",
      value: "CPOS",
      description: "SERVER DESCRIPTION MUST NOT RENDER",
      controlLevel: "POSITIVE",
      controlType: "ASSAY_CONTROL",
    },
  ],
};

const unconfirmed = {
  state: "UNCONFIRMED",
  profileId: null,
  profileRevision: 0,
  mappingFingerprint: null,
  recognitionFingerprint: null,
  confirmedBy: null,
  confirmedAt: null,
  confirmedRows: [],
  excludedRows: [],
};

const mapping = {
  analyzerId: "501",
  profileId: "shipped.genexpert",
  profileRevision: 2,
  profileFingerprint: `sha256:${"a".repeat(64)}`,
  displayName: "Cepheid GeneXpert MTB/RIF",
  protocol: "ASTM",
  mappingId: "11",
  mappingRevision: 3,
  mappingFingerprint: `sha256:${"b".repeat(64)}`,
  tests: [
    {
      sourceRowKey: "RAW-A",
      rawCode: "RAW-A",
      aliases: ["RAW A"],
      testNameHint: "Rifampin Resistance",
      loinc: "46244-0",
      unit: null,
      resultType: "qualitative",
      codings: [
        {
          system: "urn:openelis:analyzer-test",
          code: "SHARED",
          display: "Shared identity",
        },
      ],
      mappingState: "BOUND",
      testId: "9701",
      selectedTest: {
        id: "9701",
        name: "Rifampin Resistance",
        code: "RIF",
        codings: [{ system: "http://loinc.org", code: "46244-0" }],
      },
      suggestedTest: null,
      results: [
        {
          rawValue: "DETECTED",
          mappingState: "BOUND",
          resultOptionId: "811",
          selectedOption: {
            id: "811",
            value: "R",
            label: "Resistant",
          },
        },
        {
          rawValue: "NOT DETECTED",
          mappingState: "UNRESOLVED",
          unresolvedReason: "NO_MATCH",
          resultOptionId: null,
          selectedOption: null,
        },
      ],
    },
    {
      sourceRowKey: "RAW-B",
      rawCode: "RAW-B",
      aliases: [],
      testNameHint: "COVID-19 PCR",
      loinc: "94500-6",
      unit: null,
      resultType: "quantitative",
      codings: [
        {
          system: "urn:openelis:analyzer-test",
          code: "SHARED",
          display: "Shared identity",
        },
      ],
      mappingState: "UNRESOLVED",
      testId: null,
      selectedTest: null,
      suggestedTest: {
        id: "9702",
        name: "COVID-19 PCR",
        code: "COVID19",
        codings: [{ system: "http://loinc.org", code: "94500-6" }],
      },
      results: [],
    },
    {
      sourceRowKey: "RAW-C",
      rawCode: "RAW-C",
      aliases: [],
      testNameHint: "Unconfigured qualitative test",
      loinc: "94558-4",
      unit: null,
      resultType: "qualitative",
      mappingState: "UNRESOLVED",
      unresolvedReason: "AMBIGUOUS",
      testId: null,
      selectedTest: null,
      suggestedTest: null,
      results: [
        {
          rawValue: "HIGH",
          mappingState: "UNRESOLVED",
          unresolvedReason: "NO_MATCH",
          resultOptionId: null,
          selectedOption: null,
        },
      ],
    },
  ],
  controlRecognition: recognition,
  confirmation: unconfirmed,
};

const catalogTests = [
  mapping.tests[0].selectedTest,
  mapping.tests[1].suggestedTest,
  {
    id: "9703",
    name: "Unconfigured qualitative test",
    code: "UNCONFIGURED",
    codings: [{ system: "http://loinc.org", code: "94558-4" }],
  },
];

const resultOptions = {
  9701: [
    { id: "811", value: "R", label: "Resistant" },
    { id: "812", value: "S", label: "Susceptible" },
  ],
  9702: [],
  9703: [],
};

const componentsByTest = {};

const LocationProbe = () => {
  const location = useLocation();
  return (
    <output data-testid="location">
      {location.pathname + location.search}
    </output>
  );
};

const ReturnStateProbe = () => {
  const location = useLocation();
  return (
    <output data-testid="return-state">{JSON.stringify(location.state)}</output>
  );
};

// The editor opens on the rows that need mapping when there are any.
const showAllRows = async () =>
  userEvent.click(await screen.findByRole("tab", { name: /^All \(/ }));

const renderEditor = (
  entry = "/analyzers/501/mapping?returnTo=%2FAnalyzerResults%3Fid%3D501",
  localeMessages = messages,
) =>
  render(
    <MemoryRouter initialEntries={[entry]}>
      <IntlProvider locale="en" messages={localeMessages}>
        <Route path="/analyzers/:analyzerId/mapping">
          <AnalyzerTypeMappingEditor />
          <LocationProbe />
        </Route>
        <Route path="/AnalyzerResults">
          <ReturnStateProbe />
        </Route>
      </IntlProvider>
    </MemoryRouter>,
  );

const renderDefaults = (
  entry = "/analyzers/types/shipped.genexpert/mapping?revision=2&returnTo=%2Fanalyzers%2Ftypes%3Fmapping%3DINCOMPLETE",
) =>
  render(
    <MemoryRouter initialEntries={[entry]}>
      <IntlProvider locale="en" messages={messages}>
        <Route path="/analyzers/types/:profileId/mapping">
          <AnalyzerTypeMappingEditor />
          <LocationProbe />
        </Route>
      </IntlProvider>
    </MemoryRouter>,
  );

describe("AnalyzerTypeMappingEditor", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    getAnalyzerMapping.mockImplementation((_id, callback) => callback(mapping));
    getAnalyzerTypeDefaults.mockImplementation(
      (_profileId, _revision, callback) =>
        callback({ ...mapping, analyzerId: null, mappingId: null }),
    );
    getAnalyzerTypeRevision.mockImplementation(
      (_profileId, _revision, callback) =>
        callback({
          profileId: mapping.profileId,
          revision: mapping.profileRevision,
          displayName: mapping.displayName,
          usedBy: 3,
          affectedAnalyzers: [
            {
              id: "501",
              name: "GeneXpert - Main Lab",
              active: true,
              pinnedProfileRevision: 2,
              pinnedMappingRevision: 3,
              newerProfileRevision: false,
              newerMappingRevision: false,
            },
            {
              id: "502",
              name: "GeneXpert - TB Bench",
              active: true,
              pinnedProfileRevision: 1,
              pinnedMappingRevision: 2,
              newerProfileRevision: true,
              newerMappingRevision: false,
            },
            {
              id: "503",
              name: "GeneXpert - Reference Lab",
              active: false,
              pinnedProfileRevision: 2,
              pinnedMappingRevision: 3,
              newerProfileRevision: false,
              newerMappingRevision: false,
            },
          ],
        }),
    );
    getAnalyzerMappingTests.mockImplementation((callback) =>
      callback(catalogTests),
    );
    getAnalyzerMappingResultOptions.mockImplementation((testId, callback) =>
      callback(resultOptions[testId] || []),
    );
    getAnalyzerMappingComponents.mockImplementation((testId, callback) =>
      callback(componentsByTest[testId] || []),
    );
  });

  it("pages distinct received readings without losing their evidence", async () => {
    const row = {
      ...mapping.tests[0],
      receivedValues: Array.from({ length: 11 }, (_, index) => ({
        rawValue: `raw-${index}`,
        value: `value-${index}`,
        kind: "TEXT",
        unit: null,
      })),
    };
    getAnalyzerMapping.mockImplementation((_id, callback) =>
      callback({ ...mapping, tests: [row] }),
    );
    renderEditor(undefined, {
      ...messages,
      "pagination.item-range": "Éléments {min}–{max} sur {total}",
      "pagination.page-range": "sur {total} pages",
      "pagination.page-number": "Numéro de page",
    });
    const table = await screen.findByRole("table", {
      name: "Received values for RAW-A",
    });
    expect(
      screen.getByRole("heading", { name: "Received values" }),
    ).toBeVisible();
    expect(table).toHaveTextContent("value-0");
    expect(screen.getByText("Éléments 1–10 sur 11")).toBeVisible();
    expect(screen.getByText("sur 2 pages")).toBeVisible();
    expect(screen.getByLabelText("Numéro de page")).toHaveValue("1");
    expect(table).not.toHaveTextContent("value-10");
    await userEvent.click(screen.getByRole("button", { name: "Next page" }));
    expect(table).toHaveTextContent("value-10");
    expect(screen.getByText("Éléments 11–11 sur 11")).toBeVisible();
    expect(table).not.toHaveTextContent("value-0");
  });

  it("explains text delivered to a numeric test without asking for categorical options", async () => {
    getAnalyzer.mockImplementation((id, callback) =>
      callback({ id, bridgeId: "2" }),
    );
    const row = {
      ...mapping.tests[0],
      resultType: "quantitative",
      results: ["1.02", "1,4"].map((rawValue) => ({
        rawValue,
        mappingState: "UNRESOLVED",
        observed: true,
      })),
      receivedValues: ["1.02", "1,4"].map((rawValue) => ({
        rawValue,
        value: rawValue,
        kind: "TEXT",
        unit: null,
      })),
    };
    getAnalyzerMapping.mockImplementation((_id, callback) =>
      callback({ ...mapping, tests: [row] }),
    );
    getAnalyzerMappingComponents.mockImplementation((_id, callback) =>
      callback([{ id: "numeric", primary: true, resultType: "N" }]),
    );
    getAnalyzerMappingResultOptions.mockImplementation((_id, callback) =>
      callback([]),
    );
    renderEditor();
    expect(
      await screen.findByText("Text answers cannot map to a numeric result"),
    ).toBeVisible();
    expect(
      screen.queryByRole("link", {
        name: "Add result options in Test Catalog",
      }),
    ).not.toBeInTheDocument();
    expect(
      screen.getByRole("table", { name: "Received values for RAW-A" }),
    ).toHaveTextContent("1,4");
    expect(
      await screen.findByRole("link", { name: "Review analyzer type" }),
    ).toHaveAttribute("href", expect.stringContaining("bridgeId=2"));
    expect(
      screen.getByRole("link", { name: "Review connection number format" }),
    ).toHaveAttribute("href", expect.stringContaining("setup=connect"));
    expect(
      screen.getByText(/Previously received text stays held/),
    ).toBeVisible();
  });

  it("shows the received number and raw decimal notation without offering an answer mapping", async () => {
    getAnalyzerMapping.mockImplementation((_id, callback) =>
      callback({
        ...mapping,
        tests: [
          {
            ...mapping.tests[1],
            receivedValues: [
              { rawValue: "1,4", value: "1.4", kind: "NUMBER", unit: "mg/dL" },
            ],
          },
        ],
      }),
    );
    renderEditor();
    const table = await screen.findByRole("table", {
      name: "Received values for RAW-B",
    });
    expect(table).toHaveTextContent("1,4");
    expect(table).toHaveTextContent("1.4");
    expect(table).toHaveTextContent("Number");
    expect(table).toHaveTextContent("mg/dL");
    expect(
      screen.queryByRole("combobox", { name: "OpenELIS result for 1,4" }),
    ).not.toBeInTheDocument();
  });

  describe("a test that reports several records", () => {
    const viralLoadTest = {
      id: "9801",
      name: "HIV-1 viral load",
      code: "HIVVL",
      codings: [{ system: "http://loinc.org", code: "20447-9" }],
    };
    const otherViralLoadTest = {
      id: "9802",
      name: "HIV-1 viral load (plasma)",
      code: "HIVVLP",
      codings: [{ system: "http://loinc.org", code: "20447-9" }],
    };
    const componentsByTestForRecords = {
      9801: [
        { id: "comp-call", code: "call", label: "Call" },
        { id: "comp-LOG", code: "LOG", label: "Log viral load" },
        { id: "comp-ept", code: "EPT", label: "End point" },
      ],
      9802: [
        { id: "plasma-call", code: "call", label: "Call" },
        { id: "plasma-LOG", code: "LOG", label: "Log viral load" },
      ],
    };
    const recordRow = (subIdentity, overrides = {}) => ({
      sourceRowKey: "HIVVL",
      rawCode: "HIVVL",
      subIdentity,
      aliases: [],
      testNameHint: "HIV-1 viral load",
      loinc: "20447-9",
      unit: null,
      resultType: "quantitative",
      mappingState: "BOUND",
      testId: "9801",
      selectedTest: viralLoadTest,
      suggestedTest: null,
      componentId: null,
      callComponentId: null,
      componentCode: null,
      callComponentCode: null,
      results: [],
      ...overrides,
    });
    it("focuses only the bookmarked component when two records carry the same answer", async () => {
      const component = (subIdentity, componentId) =>
        recordRow(subIdentity, {
          componentId,
          resultType: "qualitative",
          results: [
            {
              rawValue: "NEG",
              mappingState: "UNRESOLVED",
              resultOptionId: null,
            },
          ],
        });
      getAnalyzerMapping.mockImplementation((_id, callback) =>
        callback({
          ...mapping,
          tests: [component("E", "comp-call"), component("N2", "comp-ept")],
        }),
      );
      renderEditor(
        "/analyzers/501/mapping?focusTest=HIVVL&focusSubIdentity=E&focusValue=NEG",
      );
      await waitFor(() =>
        expect(
          within(rowFor("HIVVL E")).getByRole("combobox", {
            name: "OpenELIS result for NEG",
          }),
        ).toHaveFocus(),
      );
    });

    const viralLoadMapping = {
      ...mapping,
      tests: [
        recordRow("", {
          callComponentId: "comp-call",
          callComponentCode: "call",
          results: [
            {
              rawValue: "NOT DETECTED",
              mappingState: "UNRESOLVED",
              resultOptionId: null,
              selectedOption: null,
            },
          ],
        }),
        recordRow("&LOG", { componentId: "comp-LOG", componentCode: "LOG" }),
      ],
    };

    beforeEach(() => {
      getAnalyzerMapping.mockImplementation((_id, callback) =>
        callback(viralLoadMapping),
      );
      getAnalyzerMappingTests.mockImplementation((callback) =>
        callback([viralLoadTest, otherViralLoadTest]),
      );
      getAnalyzerMappingResultOptions.mockImplementation((testId, callback) =>
        callback(
          testId === "9801"
            ? [
                {
                  id: "nd",
                  value: "ND",
                  label: "Not detected",
                  componentId: "comp-call",
                },
                {
                  id: "other",
                  value: "X",
                  label: "Belongs to another component",
                  componentId: "comp-ept",
                },
              ]
            : [],
        ),
      );
      getAnalyzerMappingComponents.mockImplementation((testId, callback) =>
        callback(componentsByTestForRecords[testId] || []),
      );
      saveAnalyzerMapping.mockImplementation((_id, request, callback) =>
        callback(viralLoadMapping),
      );
    });

    const rowFor = (title) =>
      screen
        .getAllByTestId("analyzer-type-mapping-row")
        .find((row) => within(row).queryByText(title, { selector: "strong" }));

    const saveAndReadPayload = async () => {
      await userEvent.click(
        screen.getByRole("button", { name: "Save mapping" }),
      );
      await userEvent.click(
        within(await screen.findByRole("dialog")).getByRole("button", {
          name: "Save changes",
        }),
      );
      await waitFor(() => expect(saveAnalyzerMapping).toHaveBeenCalledTimes(1));
      return saveAnalyzerMapping.mock.calls[0][1];
    };

    const pngComponents = [
      {
        id: "primary",
        code: "PRIMARY",
        label: "RNA call",
        resultType: "D",
        primary: true,
      },
      { id: "vl", code: "VL", label: "Copies/mL", resultType: "N" },
      { id: "log", code: "VL_LOG", label: "Log copies", resultType: "N" },
    ];

    it("maps a newly observed main number and call independently and keeps the instrument code on reload", async () => {
      const code = "HIV-1_VL 2 2 2";
      const observed = recordRow("", {
        sourceRowKey: code,
        rawCode: code,
        resultType: null,
        mappingState: "UNRESOLVED",
        testId: null,
        selectedTest: null,
        receivedValues: [
          { kind: "NUMBER", value: "<40.00", rawValue: "DETECTED" },
          { kind: "TEXT", value: "DETECTED", rawValue: "DETECTED" },
        ],
        results: [{ rawValue: "DETECTED", mappingState: "UNRESOLVED" }],
      });
      getAnalyzerMapping.mockImplementation((_id, callback) =>
        callback({ ...viralLoadMapping, tests: [observed] }),
      );
      getAnalyzerMappingComponents.mockImplementation((_id, callback) =>
        callback(pngComponents),
      );
      const option = { id: "det", componentId: "primary", label: "Detected" };
      getAnalyzerMappingResultOptions.mockImplementation((_id, callback) =>
        callback([option]),
      );
      saveAnalyzerMapping.mockImplementation((_id, request, callback) =>
        callback({
          ...viralLoadMapping,
          tests: [
            {
              ...observed,
              ...request.tests[0],
              receivedValues: [],
              selectedTest: viralLoadTest,
              results: [
                {
                  ...observed.results[0],
                  mappingState: "BOUND",
                  selectedOption: option,
                  resultOptionId: option.id,
                },
              ],
            },
          ],
        }),
      );
      renderEditor();
      const pick = async (name, choice, forbidden) => {
        await userEvent.click(await screen.findByRole("combobox", { name }));
        if (forbidden)
          expect(
            screen.queryByRole("option", { name: forbidden }),
          ).not.toBeInTheDocument();
        await userEvent.click(
          await screen.findByRole("option", { name: choice }),
        );
      };
      await pick(
        `OpenELIS test for ${code}`,
        "HIV-1 viral load · HIVVL · 20447-9",
      );
      const number = `Numeric result for ${code} goes to`;
      const call = `Call result for ${code} goes to`;
      expect(
        await screen.findByRole("combobox", { name: number }),
      ).toBeVisible();
      expect(
        screen.getByRole("button", { name: "Save mapping" }),
      ).toBeDisabled();
      await pick(call, "RNA call", "Copies/mL");
      // Two sibling grids in the same named CSS area overlap in the browser.
      const values = screen
        .getByRole("table", { name: `Received values for ${code}` })
        .closest(".analyzer-type-mapping__row-values");
      expect(values).toContainElement(
        screen.getByRole("combobox", { name: "OpenELIS result for DETECTED" }),
      );
      await pick("OpenELIS result for DETECTED", "Detected");
      expect(
        screen.getByRole("button", { name: "Save mapping" }),
      ).toBeDisabled();
      await pick(number, "Copies/mL", "RNA call");
      const payload = await saveAndReadPayload();
      expect(payload.tests).toEqual([
        {
          sourceRowKey: code,
          subIdentity: "",
          mappingState: "BOUND",
          testId: "9801",
          componentId: "vl",
          callComponentId: "primary",
        },
      ]);
      expect(payload.results[0]).toMatchObject({
        sourceRowKey: code,
        testResultId: "det",
      });
      await showAllRows();
      expect(screen.getByRole("combobox", { name: number })).toHaveTextContent(
        "Copies/mL",
      );
      expect(screen.getByRole("combobox", { name: call })).toHaveTextContent(
        "RNA call",
      );
      await userEvent.click(screen.getByRole("combobox", { name: number }));
      expect(
        screen.queryByRole("option", { name: "RNA call" }),
      ).not.toBeInTheDocument();
      expect(screen.getByRole("option", { name: "Log copies" })).toBeVisible();
    });

    it("keeps a number-only destination numeric after the held readings clear", async () => {
      getAnalyzerMapping.mockImplementation((_id, callback) =>
        callback({
          ...viralLoadMapping,
          tests: [
            recordRow("", {
              resultType: null,
              receivedValues: [],
              componentId: "vl",
            }),
          ],
        }),
      );
      getAnalyzerMappingComponents.mockImplementation((_id, callback) =>
        callback(pngComponents),
      );
      renderEditor();
      await showAllRows();
      const number = await screen.findByRole("combobox", {
        name: "Numeric result for HIVVL goes to",
      });
      expect(number).toHaveTextContent("Copies/mL");
      await userEvent.click(number);
      expect(
        screen.queryByRole("option", { name: "RNA call" }),
      ).not.toBeInTheDocument();
      await userEvent.click(screen.getByRole("option", { name: "Log copies" }));
      expect((await saveAndReadPayload()).tests[0]).toMatchObject({
        componentId: "log",
        callComponentId: null,
      });
    });

    it("offers both destinations for an observed code even if only a call has arrived", async () => {
      getAnalyzerMapping.mockImplementation((_id, callback) =>
        callback({
          ...viralLoadMapping,
          tests: [
            recordRow("", {
              resultType: "A",
              receivedValues: [
                {
                  kind: "TEXT",
                  value: "NOT DETECTED",
                  rawValue: "NOT DETECTED",
                },
              ],
            }),
          ],
        }),
      );
      getAnalyzerMappingComponents.mockImplementation((_id, callback) =>
        callback(pngComponents),
      );
      renderEditor();
      const numeric = await screen.findByRole("combobox", {
        name: "Numeric result for HIVVL goes to",
      });
      await userEvent.click(numeric);
      await userEvent.click(
        await screen.findByRole("option", { name: "Copies/mL" }),
      );
      expect(
        screen.getByRole("button", { name: "Save mapping" }),
      ).toBeDisabled();
      await userEvent.click(
        screen.getByRole("combobox", { name: "Call result for HIVVL goes to" }),
      );
      await userEvent.click(
        await screen.findByRole("option", { name: "RNA call" }),
      );
      expect((await saveAndReadPayload()).tests[0]).toMatchObject({
        componentId: "vl",
        callComponentId: "primary",
      });
    });

    it("asks for a numeric target when a declared main result would default to a coded primary", async () => {
      getAnalyzerMapping.mockImplementation((_id, callback) =>
        callback({
          ...viralLoadMapping,
          tests: [
            recordRow("", {
              callComponentCode: "PRIMARY",
              callComponentId: "primary",
            }),
          ],
        }),
      );
      getAnalyzerMappingComponents.mockImplementation((_id, callback) =>
        callback(pngComponents),
      );
      renderEditor();
      const number = await screen.findByRole("combobox", {
        name: "Numeric result for HIVVL goes to",
      });
      expect(within(rowFor("HIVVL")).getByText("Needs mapping")).toBeVisible();
      await userEvent.click(number);
      await userEvent.click(
        await screen.findByRole("option", { name: "Copies/mL" }),
      );
      expect((await saveAndReadPayload()).tests[0]).toMatchObject({
        componentId: "vl",
        callComponentId: "primary",
      });
    });

    describe("a test that takes only a number, for a code that reports a call", () => {
      const numberOnly = [
        {
          id: "number",
          code: "PRIMARY",
          label: "Viral load",
          resultType: "N",
          primary: true,
        },
      ];
      const otherCode = {
        ...recordRow(""),
        sourceRowKey: "HCVVL",
        rawCode: "HCVVL",
        testNameHint: "HCV viral load",
        mappingState: "UNRESOLVED",
        testId: null,
        selectedTest: null,
      };
      const noPlace =
        /HIV-1 viral load has no place for the call HIVVL reports/;
      const open = async (main) => {
        getAnalyzerMapping.mockImplementation((_id, callback) =>
          callback({
            ...viralLoadMapping,
            tests: [
              recordRow("", { callComponentCode: "call", ...main }),
              otherCode,
            ],
          }),
        );
        getAnalyzerMappingComponents.mockImplementation((_id, callback) =>
          callback(numberOnly),
        );
        renderEditor();
        await showAllRows();
      };
      const button = (name) => screen.getByRole("button", { name });
      const actions = () => screen.getByTestId("analyzer-mapping-actions");

      it("keeps the row as saved, says why, and saves a change to another row", async () => {
        await open({ callComponentId: "number" });
        expect(within(rowFor("HIVVL")).getByText(noPlace)).toBeVisible();
        expect(
          within(rowFor("HIVVL")).queryByRole("combobox", {
            name: "Call result for HIVVL goes to",
          }),
        ).not.toBeInTheDocument();
        expect(button("Confirm mapping")).toBeEnabled();

        await userEvent.click(
          screen.getByRole("checkbox", { name: "Do not receive HCVVL" }),
        );
        const payload = await saveAndReadPayload();
        expect(payload.tests).toEqual([
          expect.objectContaining({
            sourceRowKey: "HIVVL",
            mappingState: "BOUND",
            testId: "9801",
            callComponentId: "number",
          }),
          expect.objectContaining({
            sourceRowKey: "HCVVL",
            mappingState: "EXCLUDED",
          }),
        ]);
      });

      it("names the row that stops the save when the operator has just chosen that test", async () => {
        await open({
          mappingState: "UNRESOLVED",
          testId: null,
          selectedTest: null,
        });
        const picker = within(rowFor("HIVVL")).getByRole("combobox", {
          name: "OpenELIS test for HIVVL",
        });
        await userEvent.type(picker, "HIVVL");
        await userEvent.click(
          await screen.findByRole("option", { name: /^HIV-1 viral load ·/ }),
        );

        expect(await within(rowFor("HIVVL")).findByText(noPlace)).toBeVisible();
        expect(button("Save mapping")).toBeDisabled();
        expect(actions()).toHaveTextContent(
          "Not ready to save. Finish or clear: HIVVL",
        );

        await userEvent.click(
          screen.getByRole("checkbox", { name: "Do not receive HIVVL" }),
        );
        expect(button("Save mapping")).toBeEnabled();
        expect(actions()).not.toHaveTextContent("Not ready to save");
      });
    });

    it("keeps the call selector when correcting an older mapping without source declarations", async () => {
      getAnalyzerMapping.mockImplementation((_id, callback) =>
        callback({
          ...viralLoadMapping,
          tests: [
            recordRow("", {
              callComponentId: "comp-call",
              callComponentCode: null,
            }),
          ],
        }),
      );
      renderEditor();
      await screen.findByRole("heading", {
        level: 1,
        name: "Cepheid GeneXpert MTB/RIF mappings",
      });
      const main = rowFor("HIVVL");
      const picker = within(main).getByRole("combobox", {
        name: "OpenELIS test for HIVVL",
      });
      await userEvent.clear(picker);
      await userEvent.type(picker, "HIVVLP");
      await userEvent.click(
        await screen.findByRole("option", {
          name: /HIV-1 viral load \(plasma\)/,
        }),
      );
      const selector = within(main).getByRole("combobox", {
        name: "Call result for HIVVL goes to",
      });
      expect(selector).toBeVisible();
      expect(
        screen.getByRole("button", { name: "Save mapping" }),
      ).toBeDisabled();
      await userEvent.click(selector);
      await userEvent.click(
        await screen.findByRole("option", { name: "Call" }),
      );
      const payload = await saveAndReadPayload();
      expect(payload.tests[0]).toMatchObject({
        testId: "9802",
        callComponentId: "plasma-call",
      });
      expect(getAnalyzerTypeRevision).not.toHaveBeenCalled();
      expect(getAnalyzerTypeDefaults).not.toHaveBeenCalled();
    });

    it("shows each record as its own row and saves each with its own identity and targets", async () => {
      renderEditor();
      await screen.findByRole("heading", {
        level: 1,
        name: "Cepheid GeneXpert MTB/RIF mappings",
      });
      await showAllRows();

      const main = rowFor("HIVVL");
      expect(rowFor("HIVVL &LOG")).toBeDefined();
      expect(
        within(main).getByRole("combobox", {
          name: "Call result for HIVVL goes to",
        }),
      ).toHaveTextContent("Call");

      await userEvent.click(
        within(main).getByRole("combobox", {
          name: "OpenELIS result for NOT DETECTED",
        }),
      );
      expect(
        screen.queryByRole("option", { name: "Belongs to another component" }),
      ).not.toBeInTheDocument();
      await userEvent.click(
        await screen.findByRole("option", { name: "Not detected" }),
      );

      const payload = await saveAndReadPayload();
      expect(payload.tests).toEqual([
        {
          sourceRowKey: "HIVVL",
          subIdentity: "",
          mappingState: "BOUND",
          testId: "9801",
          componentId: null,
          callComponentId: "comp-call",
        },
        {
          sourceRowKey: "HIVVL",
          subIdentity: "&LOG",
          mappingState: "BOUND",
          testId: "9801",
          componentId: "comp-LOG",
          callComponentId: null,
        },
      ]);
      expect(payload.results).toEqual([
        {
          sourceRowKey: "HIVVL",
          subIdentity: "",
          rawValue: "NOT DETECTED",
          mappingState: "BOUND",
          testResultId: "nd",
        },
      ]);
    });

    it("offers a main record with no call target only the answers it can save: none on another component", async () => {
      getAnalyzerMapping.mockImplementation((_id, callback) =>
        callback({
          ...viralLoadMapping,
          tests: [
            recordRow("", {
              results: [
                {
                  rawValue: "NOT DETECTED",
                  mappingState: "UNRESOLVED",
                  resultOptionId: null,
                  selectedOption: null,
                },
              ],
            }),
          ],
        }),
      );
      getAnalyzerMappingComponents.mockImplementation((testId, callback) =>
        callback([
          { id: "comp-main", code: "PRIMARY", label: "Result", primary: true },
          ...componentsByTestForRecords[testId],
        ]),
      );
      getAnalyzerMappingResultOptions.mockImplementation((testId, callback) =>
        callback([
          { id: "plain", value: "P", label: "On no component" },
          {
            id: "main",
            value: "M",
            label: "On the main component",
            componentId: "comp-main",
          },
          {
            id: "other",
            value: "X",
            label: "Belongs to another component",
            componentId: "comp-ept",
          },
        ]),
      );
      renderEditor();
      await screen.findByRole("heading", {
        level: 1,
        name: "Cepheid GeneXpert MTB/RIF mappings",
      });
      await showAllRows();

      await userEvent.click(
        within(rowFor("HIVVL")).getByRole("combobox", {
          name: "OpenELIS result for NOT DETECTED",
        }),
      );

      expect(
        await screen.findByRole("option", { name: "On the main component" }),
      ).toBeInTheDocument();
      expect(
        screen.getByRole("option", { name: "On no component" }),
      ).toBeInTheDocument();
      expect(
        screen.queryByRole("option", { name: "Belongs to another component" }),
      ).not.toBeInTheDocument();
    });

    it("places a record on the new test's component with the same code when its test changes", async () => {
      renderEditor();
      await screen.findByRole("heading", {
        level: 1,
        name: "Cepheid GeneXpert MTB/RIF mappings",
      });
      await showAllRows();

      const log = rowFor("HIVVL &LOG");
      const picker = within(log).getByRole("combobox", {
        name: "OpenELIS test for HIVVL &LOG",
      });
      await userEvent.clear(picker);
      await userEvent.type(picker, "HIVVLP");
      await userEvent.click(
        await screen.findByRole("option", {
          name: "HIV-1 viral load (plasma) · HIVVLP · 20447-9",
        }),
      );

      await waitFor(() =>
        expect(
          within(log).getByRole("combobox", {
            name: "OpenELIS component for HIVVL &LOG",
          }),
        ).toHaveTextContent("Log viral load"),
      );
      const payload = await saveAndReadPayload();
      expect(payload.tests[1]).toEqual({
        sourceRowKey: "HIVVL",
        subIdentity: "&LOG",
        mappingState: "BOUND",
        testId: "9802",
        componentId: "plasma-LOG",
        callComponentId: null,
      });
    });

    it("holds the save of a record whose new test has no component with its code until one is chosen", async () => {
      const qualitativeTest = {
        id: "9803",
        name: "HIV-1 qualitative",
        code: "HIVQL",
        codings: [{ system: "http://loinc.org", code: "20447-9" }],
      };
      getAnalyzerMappingTests.mockImplementation((callback) =>
        callback([viralLoadTest, otherViralLoadTest, qualitativeTest]),
      );
      getAnalyzerMappingComponents.mockImplementation((testId, callback) =>
        callback(
          testId === "9803"
            ? [{ id: "ql-ratio", code: "RATIO", label: "Ratio" }]
            : componentsByTestForRecords[testId] || [],
        ),
      );
      renderEditor();
      await screen.findByRole("heading", {
        level: 1,
        name: "Cepheid GeneXpert MTB/RIF mappings",
      });
      await showAllRows();

      const log = rowFor("HIVVL &LOG");
      const picker = within(log).getByRole("combobox", {
        name: "OpenELIS test for HIVVL &LOG",
      });
      await userEvent.clear(picker);
      await userEvent.type(picker, "HIVQL");
      await userEvent.click(
        await screen.findByRole("option", {
          name: "HIV-1 qualitative · HIVQL · 20447-9",
        }),
      );

      expect(
        await within(log).findByText(
          "Choose the component this record lands on.",
        ),
      ).toBeInTheDocument();
      expect(
        screen.getByRole("button", { name: "Save mapping" }),
      ).toBeDisabled();

      await userEvent.click(
        within(log).getByRole("combobox", {
          name: "OpenELIS component for HIVVL &LOG",
        }),
      );
      await userEvent.click(
        await screen.findByRole("option", { name: "Ratio" }),
      );

      const payload = await saveAndReadPayload();
      expect(payload.tests[1]).toEqual({
        sourceRowKey: "HIVVL",
        subIdentity: "&LOG",
        mappingState: "BOUND",
        testId: "9803",
        componentId: "ql-ratio",
        callComponentId: null,
      });
    });

    it("lets the operator place a received record the profile does not declare", async () => {
      getAnalyzerMapping.mockImplementation((_id, callback) =>
        callback({
          ...viralLoadMapping,
          tests: [
            ...viralLoadMapping.tests,
            recordRow("HIV-1&EndPt", {
              mappingState: "UNRESOLVED",
              testId: null,
              selectedTest: null,
            }),
          ],
        }),
      );
      renderEditor();
      await screen.findByRole("heading", {
        level: 1,
        name: "Cepheid GeneXpert MTB/RIF mappings",
      });
      await showAllRows();

      const endPoint = rowFor("HIVVL HIV-1&EndPt");
      await userEvent.click(
        within(endPoint).getByRole("combobox", {
          name: "OpenELIS test for HIVVL HIV-1&EndPt",
        }),
      );
      await userEvent.click(
        await screen.findByRole("option", {
          name: "HIV-1 viral load · HIVVL · 20447-9",
        }),
      );
      await userEvent.click(
        within(endPoint).getByRole("combobox", {
          name: "OpenELIS component for HIVVL HIV-1&EndPt",
        }),
      );
      await userEvent.click(
        await screen.findByRole("option", { name: "End point" }),
      );

      const payload = await saveAndReadPayload();
      expect(payload.tests[2]).toEqual({
        sourceRowKey: "HIVVL",
        subIdentity: "HIV-1&EndPt",
        mappingState: "BOUND",
        testId: "9801",
        componentId: "comp-ept",
        callComponentId: null,
      });
    });
  });

  it("says why each unmapped record and value was not mapped", async () => {
    renderEditor();

    const rawC = (
      await screen.findAllByTestId("analyzer-type-mapping-row")
    ).find((row) => within(row).queryByText("RAW-C"));
    expect(
      within(rawC).getByText(
        "Not mapped: several tests in this lab's catalog carry its code. Choose one.",
      ),
    ).toBeInTheDocument();
    const rawA = screen
      .getAllByTestId("analyzer-type-mapping-row")
      .find((row) => within(row).queryByText("RAW-A"));
    expect(
      await within(rawA).findByText(
        "Not mapped: no answer for this test carries this value's code.",
      ),
    ).toBeInTheDocument();
  });

  it("asks for the test of a record the profile ships with no code, and offers the catalog for it", async () => {
    const shippedWithoutCode = {
      sourceRowKey: "MGIT",
      rawCode: "MGIT",
      aliases: [],
      testNameHint: "MGIT culture",
      loinc: null,
      unit: null,
      resultType: "qualitative",
      codings: [],
      mappingState: "UNRESOLVED",
      unresolvedReason: "NO_MATCH",
      enabled: true,
      declared: true,
      testId: null,
      selectedTest: null,
      suggestedTest: null,
      results: [],
    };
    const coded = {
      ...shippedWithoutCode,
      sourceRowKey: "FLU",
      rawCode: "FLU",
      testNameHint: "Influenza",
      loinc: "92142-9",
      codings: [{ system: "http://loinc.org", code: "92142-9" }],
    };
    const heldCodeNotInProfile = {
      ...shippedWithoutCode,
      sourceRowKey: "NOTINPROFILE",
      rawCode: "NOTINPROFILE",
      testNameHint: null,
      declared: false,
    };
    getAnalyzerMapping.mockImplementation((_id, callback) =>
      callback({
        ...mapping,
        tests: [shippedWithoutCode, coded, heldCodeNotInProfile],
      }),
    );
    renderEditor();

    const rows = await screen.findAllByTestId("analyzer-type-mapping-row");
    const mgit = rows.find((row) => within(row).queryByText("MGIT"));
    const flu = rows.find((row) => within(row).queryByText("FLU"));
    const held = rows.find((row) => within(row).queryByText("NOTINPROFILE"));
    expect(
      within(held).getByText(
        "Not mapped: no test in this lab's catalog carries its code.",
      ),
    ).toBeInTheDocument();
    expect(
      within(held).queryByText(/the profile gives it no standard code/),
    ).not.toBeInTheDocument();
    expect(
      within(mgit).getByText(
        "Not mapped: the profile gives it no standard code. Choose the test in this lab that receives it.",
      ),
    ).toBeInTheDocument();
    expect(within(mgit).queryByText(/LOINC/)).not.toBeInTheDocument();
    expect(within(mgit).getByRole("combobox")).toBeEnabled();
    expect(
      within(flu).getByText(
        "Not mapped: no test in this lab's catalog carries its code.",
      ),
    ).toBeInTheDocument();
  });

  it("embedded in Verify, shows only the assays this instrument runs and reports its mapping", async () => {
    getAnalyzerMapping.mockImplementation((_id, callback) =>
      callback({
        ...mapping,
        tests: mapping.tests.map((test) =>
          test.sourceRowKey === "RAW-B" ? { ...test, enabled: false } : test,
        ),
      }),
    );
    const onMappingChange = vi.fn();
    render(
      <MemoryRouter initialEntries={["/analyzers?setup=verify"]}>
        <IntlProvider locale="en" messages={messages}>
          <AnalyzerTypeMappingEditor
            analyzerId="501"
            embedded
            onMappingChange={onMappingChange}
          />
        </IntlProvider>
      </MemoryRouter>,
    );

    const rows = await screen.findAllByTestId("analyzer-type-mapping-row");
    expect(rows.map((row) => within(row).queryByText("RAW-B"))).toEqual([
      null,
      null,
    ]);
    expect(getAnalyzerMapping).toHaveBeenCalledWith(
      "501",
      expect.any(Function),
    );
    expect(document.querySelector("h1")).toBeNull();
    expect(
      screen.queryByRole("button", {
        name: "Apply and retry held results",
      }),
    ).not.toBeInTheDocument();
    expect(
      screen.getByRole("button", {
        name: "Confirm mapping",
      }),
    ).toBeInTheDocument();
    await waitFor(() =>
      expect(onMappingChange).toHaveBeenLastCalledWith(
        expect.objectContaining({ mappingId: mapping.mappingId }),
        false,
      ),
    );
  });

  it("opens on the codes that need mapping and keeps a row in place until the mapping is saved", async () => {
    getAnalyzerMapping.mockImplementation((_id, callback) =>
      callback({
        ...mapping,
        tests: mapping.tests.map((test) =>
          test.sourceRowKey === "RAW-A"
            ? {
                ...test,
                results: test.results.map((result) => ({
                  ...result,
                  mappingState:
                    result.mappingState === "UNRESOLVED"
                      ? "EXCLUDED"
                      : result.mappingState,
                })),
              }
            : test,
        ),
      }),
    );
    renderEditor();

    expect(
      await screen.findByRole("tab", { name: "Needs mapping (2)" }),
    ).toHaveAttribute("aria-selected", "true");
    const codes = () =>
      screen
        .getAllByTestId("analyzer-type-mapping-row")
        .map((row) => within(row).getByText(/^RAW-/, { selector: "strong" }))
        .map((code) => code.textContent);
    expect(codes()).toEqual(["RAW-B", "RAW-C"]);

    await userEvent.click(
      screen.getByRole("checkbox", { name: "Do not receive RAW-B" }),
    );
    expect(codes()).toEqual(["RAW-B", "RAW-C"]);

    await userEvent.click(screen.getByRole("tab", { name: "All (3)" }));
    expect(codes()).toEqual(["RAW-A", "RAW-B", "RAW-C"]);
  });

  it("makes the next of Save, Confirm and Apply the one primary action", async () => {
    renderEditor();
    await screen.findByRole("heading", {
      level: 1,
      name: "Cepheid GeneXpert MTB/RIF mappings",
    });
    const bar = screen.getByTestId("analyzer-mapping-actions");
    const primary = () =>
      within(bar)
        .getAllByRole("button")
        .filter((button) => button.classList.contains("cds--btn--primary"))
        .map((button) => button.textContent);

    expect(primary()).toEqual(["Confirm mapping"]);
    expect(
      within(bar).getByRole("button", {
        name: "Apply and retry held results",
      }),
    ).toBeDisabled();

    await userEvent.click(
      screen.getByRole("checkbox", { name: "Do not receive RAW-B" }),
    );
    expect(primary()).toEqual(["Save mapping"]);
    expect(within(bar).getByText("Unsaved mapping changes")).toBeVisible();
  });

  it("returns to the worklist with its unsaved review choices", async () => {
    const worklistDraft = {
      analyzerId: "501",
      page: 2,
      edits: { 1005: { isAccepted: true, note: "Reviewed" } },
    };
    renderEditor({
      pathname: "/analyzers/501/mapping",
      search: "?returnTo=%2FAnalyzerResults%3Fid%3D501",
      state: { worklistDraft },
    });

    await userEvent.click(await screen.findByRole("link", { name: "Back" }));

    expect(screen.getByTestId("return-state")).toHaveTextContent(
      JSON.stringify({ worklistDraft }),
    );
  });

  it("applies the current mapping only to the named analyzer and retries its holds", async () => {
    getAnalyzerMapping.mockImplementation((_id, callback) =>
      callback({
        ...mapping,
        confirmation: { ...unconfirmed, state: "CURRENT" },
      }),
    );
    applyAnalyzerMapping.mockImplementation((_id, _selection, callback) =>
      callback({ id: "501" }),
    );
    renderEditor();

    await userEvent.click(
      await screen.findByRole("button", {
        name: "Apply and retry held results",
      }),
    );

    expect(applyAnalyzerMapping).toHaveBeenCalledWith(
      "501",
      {
        mappingId: mapping.mappingId,
        revision: mapping.mappingRevision,
        mappingFingerprint: mapping.mappingFingerprint,
      },
      expect.any(Function),
    );
    expect(
      screen.getByText(
        "Current mappings applied to this analyzer. Eligible held results were retried.",
      ),
    ).toBeVisible();
  });

  it.each([
    [
      "a refusal",
      {
        status: 400,
        error: "Confirm the analyzer's current mapping before applying it",
        messageKey: "analyzer.mapping.error.confirmBeforeApply",
      },
      "Confirm the analyzer's current mapping before applying it.",
    ],
    [
      "an unreachable Bridge",
      {
        status: 502,
        error: "The Analyzer Bridge could not switch with this mapping",
        messageKey: "analyzer.bridge.connection.unreachable",
      },
      "The Analyzer Bridge could not be reached.",
    ],
  ])(
    "explains %s when Apply fails, in words rather than the server's text",
    async (_case, response, words) => {
      getAnalyzerMapping.mockImplementation((_id, callback) =>
        callback({
          ...mapping,
          confirmation: { ...unconfirmed, state: "CURRENT" },
        }),
      );
      applyAnalyzerMapping.mockImplementation((_id, _selection, callback) =>
        callback(response),
      );
      renderEditor();

      await userEvent.click(
        await screen.findByRole("button", {
          name: "Apply and retry held results",
        }),
      );

      expect(await screen.findByText(words)).toBeVisible();
      expect(screen.queryByText(response.error)).not.toBeInTheDocument();
    },
  );

  it("shows its own load error, not the server's text, when the mapping cannot load", async () => {
    getAnalyzerMapping.mockImplementation((_id, callback) =>
      callback({ status: 400, error: "Analyzer has no mapping: 501" }),
    );
    renderEditor();

    expect(
      await screen.findByText(
        messages["analyzerType.mappingEditor.error.load"],
      ),
    ).toBeInTheDocument();
    expect(
      screen.queryByText("Analyzer has no mapping: 501"),
    ).not.toBeInTheDocument();
  });

  it("says so when the analyzer type declares no tests, instead of an empty list", async () => {
    getAnalyzerMapping.mockImplementation((_id, callback) =>
      callback({ ...mapping, tests: [] }),
    );
    renderEditor();

    expect(
      await screen.findByText(
        messages["analyzerType.mappingEditor.tests.none"],
      ),
    ).toBeVisible();
    expect(
      screen.queryByTestId("analyzer-type-mapping-row"),
    ).not.toBeInTheDocument();
  });

  it.each(["UNCONFIRMED", "STALE"])(
    "does not apply a %s mapping to held results",
    async (state) => {
      getAnalyzerMapping.mockImplementation((_id, callback) =>
        callback({ ...mapping, confirmation: { ...unconfirmed, state } }),
      );
      renderEditor();

      expect(
        await screen.findByRole("button", {
          name: "Apply and retry held results",
        }),
      ).toBeDisabled();
      expect(applyAnalyzerMapping).not.toHaveBeenCalled();
    },
  );

  it("restores a bookmarkable analyzer mapping with breadcrumbs and every independent source row", async () => {
    renderEditor();

    expect(
      await screen.findByRole("heading", {
        level: 1,
        name: "Cepheid GeneXpert MTB/RIF mappings",
      }),
    ).toBeVisible();
    await showAllRows();
    expect(document.querySelectorAll("h1")).toHaveLength(1);
    expect(getAnalyzerMapping).toHaveBeenCalledWith(
      "501",
      expect.any(Function),
    );
    expect(getAnalyzerTypeRevision).not.toHaveBeenCalled();
    expect(
      screen.getByText(
        /This analyzer's own mapping\. Changes apply only to it/,
      ),
    ).toBeVisible();

    const breadcrumb = screen.getByRole("navigation", { name: "Breadcrumb" });
    expect(
      within(breadcrumb).getByRole("link", { name: "Instruments" }),
    ).toHaveAttribute("href", "/analyzers");
    expect(breadcrumb.querySelector('[aria-current="page"]')).toHaveTextContent(
      "Cepheid GeneXpert MTB/RIF mappings",
    );

    const sourceRows = screen.getAllByTestId("analyzer-type-mapping-row");
    expect(sourceRows).toHaveLength(3);
    expect(within(sourceRows[0]).getByText("RAW-A")).toBeVisible();
    expect(
      within(sourceRows[0]).getByRole("combobox", {
        name: "OpenELIS result for DETECTED",
      }),
    ).toHaveTextContent("Resistant");
    expect(within(sourceRows[1]).getByText("RAW-B")).toBeVisible();
    expect(
      screen.getAllByText("urn:openelis:analyzer-test Shared identity"),
    ).toHaveLength(2);
    expect(screen.getByText("Alias: RAW A")).toBeVisible();
    expect(screen.getByText("Sample ID starts with CPOS")).toBeVisible();
    expect(
      screen.queryByText("SERVER DESCRIPTION MUST NOT RENDER"),
    ).not.toBeInTheDocument();
    expect(screen.queryByText("GeneXpert - Main Lab")).not.toBeInTheDocument();
    expect(screen.queryByText(/regex/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/operational QC/i)).not.toBeInTheDocument();
    expect(screen.getByTestId("location")).toHaveTextContent(
      "/analyzers/501/mapping?returnTo=%2FAnalyzerResults%3Fid%3D501",
    );
  });

  it("confirms local mappings without Bridge recognition metadata", async () => {
    getAnalyzerMapping.mockImplementation((_id, callback) =>
      callback({ ...mapping, controlRecognition: null }),
    );
    renderEditor();
    const button = await screen.findByRole("button", {
      name: "Confirm mapping",
    });
    expect(button).toBeEnabled();
    await userEvent.click(button);
    expect(confirmAnalyzerMapping).toHaveBeenCalledTimes(1);
    expect(confirmAnalyzerMapping.mock.calls[0][1]).not.toHaveProperty(
      "recognitionFingerprint",
    );
  });

  it("will not offer Confirm for a mapping that was never saved", async () => {
    getAnalyzerMapping.mockImplementation((_id, callback) =>
      callback({ ...mapping, mappingId: null, mappingFingerprint: null }),
    );
    renderEditor();
    expect(
      await screen.findByRole("button", { name: "Confirm mapping" }),
    ).toBeDisabled();
  });

  it("confirms partial mappings without excluding unresolved rows", async () => {
    renderEditor();
    const button = await screen.findByRole("button", {
      name: "Confirm mapping",
    });
    expect(button).toBeEnabled();
    expect(
      screen.getByText(/unresolved mappings.*saved for correction/),
    ).toBeVisible();
    await userEvent.click(button);
    const request = confirmAnalyzerMapping.mock.calls[0][1];
    expect(request.confirmedRows).toContainEqual({
      sourceRowKey: "RAW-A",
      subIdentity: "",
      rawValue: "DETECTED",
    });
    expect(request.confirmedRows).not.toContainEqual({
      sourceRowKey: "RAW-A",
      subIdentity: "",
      rawValue: "NOT DETECTED",
    });
    expect(request.excludedRows).not.toContainEqual({
      sourceRowKey: "RAW-A",
      subIdentity: "",
      rawValue: "NOT DETECTED",
    });
    expect(request.excludedRows).not.toContainEqual({
      sourceRowKey: "RAW-B",
      subIdentity: "",
      rawValue: null,
    });
  });

  it("renders explicit NONE recognition without server-authored technical details", async () => {
    getAnalyzerMapping.mockImplementation((_id, callback) =>
      callback({
        ...mapping,
        controlRecognition: {
          recognitionFingerprint: `sha256:${"d".repeat(64)}`,
          mode: "NONE",
          description: "SERVER NONE DESCRIPTION MUST NOT RENDER",
          affirmedNoControlResults: true,
          conditions: [],
        },
      }),
    );

    renderEditor();

    expect(
      await screen.findByText(
        "This Analyzer Type explicitly declares that the interface transports no control results.",
      ),
    ).toBeVisible();
    expect(
      screen.queryByText("SERVER NONE DESCRIPTION MUST NOT RENDER"),
    ).not.toBeInTheDocument();
    expect(screen.queryByText(/regex/i)).not.toBeInTheDocument();
  });

  it("shows unconfigured rules without claiming the interface sends no controls", async () => {
    getAnalyzerMapping.mockImplementation((_id, callback) =>
      callback({
        ...mapping,
        controlRecognition: {
          ...recognition,
          description: "SERVER DESCRIPTION MUST NOT RENDER",
          conditions: [],
        },
      }),
    );

    renderEditor();

    expect(
      await screen.findByText("Control recognition not configured"),
    ).toBeVisible();
    expect(
      screen.getByText(
        "No control recognition rules are configured. Control results may not be identified automatically.",
      ),
    ).toBeVisible();
    expect(
      screen.queryByText("This interface does not transmit control results"),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByText("SERVER DESCRIPTION MUST NOT RENDER"),
    ).not.toBeInTheDocument();
  });

  it("opens and focuses the held analyzer value named in the bookmark", async () => {
    getAnalyzerMapping.mockImplementation((_id, callback) =>
      callback({
        ...mapping,
        tests: mapping.tests.map((test) =>
          test.sourceRowKey === "RAW-A"
            ? {
                ...test,
                results: test.results.map((result) =>
                  result.rawValue === "NOT DETECTED"
                    ? { ...result, observed: true }
                    : result,
                ),
              }
            : test,
        ),
      }),
    );

    renderEditor(
      "/analyzers/501/mapping?returnTo=%2FAnalyzerResults%3Fid%3D2001&focusTest=RAW-A&focusValue=NOT+DETECTED",
    );

    expect(await screen.findByText("Observed in held results")).toBeVisible();
    await waitFor(() =>
      expect(
        screen.getByRole("combobox", {
          name: "OpenELIS result for NOT DETECTED",
        }),
      ).toHaveFocus(),
    );
  });

  it("focuses the held value named in the bookmark when the test's components arrive after its answers", async () => {
    getAnalyzerMappingComponents.mockImplementation((testId, callback) =>
      setTimeout(() => callback(componentsByTest[testId] || []), 50),
    );

    renderEditor(
      "/analyzers/501/mapping?returnTo=%2Fanalyzers%2F2001%2Fresults&focusTest=RAW-A&focusValue=NOT+DETECTED",
    );

    await waitFor(() =>
      expect(
        screen.getByRole("combobox", {
          name: "OpenELIS result for NOT DETECTED",
        }),
      ).toHaveFocus(),
    );
  });

  it("focuses the test picker of the held record named in the bookmark while its test is not mapped", async () => {
    getAnalyzerMapping.mockImplementation((_id, callback) =>
      callback({
        ...mapping,
        tests: [
          ...mapping.tests,
          {
            ...mapping.tests[2],
            sourceRowKey: "RAW-A",
            rawCode: "RAW-A",
            subIdentity: "HIV-1",
            results: [
              {
                rawValue: "POS",
                mappingState: "UNRESOLVED",
                unresolvedReason: "NO_MATCH",
                resultOptionId: null,
                selectedOption: null,
                observed: true,
              },
            ],
          },
        ],
      }),
    );

    renderEditor(
      "/analyzers/501/mapping?returnTo=%2Fanalyzers%2F2001%2Fresults&focusTest=RAW-A&focusSubIdentity=HIV-1&focusValue=POS",
    );

    await waitFor(() =>
      expect(
        screen.getByRole("combobox", { name: "OpenELIS test for RAW-A HIV-1" }),
      ).toHaveFocus(),
    );
  });

  it("focuses the value on the record named in the bookmark, not the same value on another record of its code", async () => {
    const notDetected = {
      rawValue: "NOT DETECTED",
      mappingState: "UNRESOLVED",
      unresolvedReason: "NO_MATCH",
      resultOptionId: null,
      selectedOption: null,
      observed: true,
    };
    const [main, ...others] = mapping.tests;
    getAnalyzerMapping.mockImplementation((_id, callback) =>
      callback({
        ...mapping,
        tests: [
          { ...main, subIdentity: "HIV-1", results: [notDetected] },
          { ...main, results: [main.results[0], notDetected] },
          ...others,
        ],
      }),
    );

    renderEditor(
      "/analyzers/501/mapping?returnTo=%2Fanalyzers%2F2001%2Fresults&focusTest=RAW-A&focusSubIdentity=HIV-1&focusValue=NOT+DETECTED",
    );

    const record = (
      await screen.findAllByTestId("analyzer-type-mapping-row")
    ).find((row) => within(row).queryByText("RAW-A HIV-1"));
    await waitFor(() =>
      expect(
        within(record).getByRole("combobox", {
          name: "OpenELIS result for NOT DETECTED",
        }),
      ).toHaveFocus(),
    );
  });

  it("finds a mapping by the LOINC code displayed on its row", async () => {
    renderEditor();
    await showAllRows();
    const search = screen.getByPlaceholderText("Find a code or test");
    await userEvent.type(search, "46244-0");

    const rows = screen.getAllByTestId("analyzer-type-mapping-row");
    expect(rows).toHaveLength(1);
    expect(within(rows[0]).getByText("RAW-A")).toBeInTheDocument();
  });

  it("matches aliases and terminology labels without regard to case", async () => {
    renderEditor();
    await showAllRows();
    const search = screen.getByPlaceholderText("Find a code or test");
    await userEvent.type(search, "shared identity");
    expect(screen.getByText("RAW-A")).toBeVisible();
    expect(screen.getByText("RAW-B")).toBeVisible();
    expect(screen.queryByText("RAW-C")).not.toBeInTheDocument();

    await userEvent.clear(search);
    await userEvent.type(search, "raw a");
    expect(screen.getByText("RAW-A")).toBeVisible();
    expect(screen.queryByText("RAW-B")).not.toBeInTheDocument();
  });

  it("repoints one row by LOINC without blocking independent unresolved rows", async () => {
    renderEditor();
    await screen.findByRole("heading", {
      level: 1,
      name: "Cepheid GeneXpert MTB/RIF mappings",
    });

    const rawC = screen
      .getAllByTestId("analyzer-type-mapping-row")
      .find((row) => within(row).queryByText("RAW-C"));
    const picker = within(rawC).getByRole("combobox", {
      name: "OpenELIS test for RAW-C",
    });
    await userEvent.click(picker);
    await userEvent.type(picker, "94558-4");
    expect(
      screen.queryByRole("option", {
        name: "Rifampin Resistance · RIF · 46244-0",
      }),
    ).not.toBeInTheDocument();
    await userEvent.click(
      await screen.findByRole("option", {
        name: "Unconfigured qualitative test · UNCONFIGURED · 94558-4",
      }),
    );

    expect(
      within(rawC).getByRole("combobox", {
        name: "OpenELIS test for RAW-C",
      }),
    ).toHaveValue("Unconfigured qualitative test · UNCONFIGURED · 94558-4");
    expect(
      within(rawC).getByRole("link", {
        name: "Add result options in Test Catalog",
      }),
    ).toHaveAttribute(
      "href",
      expect.stringContaining(
        "/TestCatalogEditor/9703/sample-results?returnTo=",
      ),
    );
    expect(within(rawC).getByText("HIGH")).toBeVisible();
    const rawB = screen
      .getAllByTestId("analyzer-type-mapping-row")
      .find((row) => within(row).queryByText("RAW-B"));
    expect(
      within(rawB).getByRole("combobox", {
        name: "OpenELIS test for RAW-B",
      }),
    ).toHaveValue("");
    expect(
      within(rawB).getByText("Suggested match: COVID-19 PCR"),
    ).toBeVisible();
    expect(screen.getByRole("button", { name: "Save mapping" })).toBeEnabled();
  });

  it("saves independent catalog-bound decisions and confirms exact evidence", async () => {
    const saved = {
      ...mapping,
      mappingRevision: 4,
      mappingFingerprint: `sha256:${"d".repeat(64)}`,
      tests: mapping.tests.map((test) => {
        if (test.sourceRowKey === "RAW-A") {
          return {
            ...test,
            results: test.results.map((result) =>
              result.rawValue === "NOT DETECTED"
                ? {
                    ...result,
                    mappingState: "BOUND",
                    resultOptionId: "812",
                    selectedOption: resultOptions["9701"][1],
                  }
                : result,
            ),
          };
        }
        if (test.sourceRowKey === "RAW-B") {
          return {
            ...test,
            mappingState: "BOUND",
            testId: "9702",
            selectedTest: catalogTests[1],
          };
        }
        return {
          ...test,
          mappingState: "EXCLUDED",
          results: test.results.map((result) => ({
            ...result,
            mappingState: "EXCLUDED",
          })),
        };
      }),
      confirmation: { ...unconfirmed, state: "STALE" },
    };
    saveAnalyzerMapping.mockImplementation((_id, _request, callback) =>
      callback(saved),
    );
    confirmAnalyzerMapping.mockImplementation((_id, request, callback) =>
      callback({
        state: "CURRENT",
        profileId: mapping.profileId,
        profileRevision: mapping.profileRevision,
        mappingFingerprint: request.baseMappingFingerprint,
        recognitionFingerprint: request.recognitionFingerprint,
        confirmedBy: "17",
        confirmedByDisplayName: "Lab Admin",
        confirmedAt: "2026-08-22T12:00:00Z",
        confirmedRows: request.confirmedRows,
        excludedRows: request.excludedRows,
      }),
    );

    renderEditor();
    await screen.findByRole("heading", {
      level: 1,
      name: "Cepheid GeneXpert MTB/RIF mappings",
    });

    const rawB = screen
      .getAllByTestId("analyzer-type-mapping-row")
      .find((row) => within(row).queryByText("RAW-B"));
    await userEvent.click(
      within(rawB).getByRole("button", { name: "Use suggested test" }),
    );

    const rawC = screen
      .getAllByTestId("analyzer-type-mapping-row")
      .find((row) => within(row).queryByText("RAW-C"));
    await userEvent.click(
      within(rawC).getByRole("checkbox", {
        name: "Do not receive RAW-C",
      }),
    );

    const rawA = screen
      .getAllByTestId("analyzer-type-mapping-row")
      .find((row) => within(row).queryByText("RAW-A"));
    await userEvent.click(
      within(rawA).getByRole("combobox", {
        name: "OpenELIS result for NOT DETECTED",
      }),
    );
    await userEvent.click(
      await screen.findByRole("option", { name: "Susceptible" }),
    );

    const save = screen.getByRole("button", { name: "Save mapping" });
    expect(save).toBeEnabled();
    await userEvent.click(save);
    await userEvent.click(
      within(await screen.findByRole("dialog")).getByRole("button", {
        name: "Save changes",
      }),
    );

    await waitFor(() => expect(saveAnalyzerMapping).toHaveBeenCalledTimes(1));
    expect(saveAnalyzerMapping.mock.calls[0].slice(0, 2)).toEqual([
      "501",
      {
        baseMappingFingerprint: mapping.mappingFingerprint,
        tests: [
          {
            sourceRowKey: "RAW-A",
            subIdentity: "",
            mappingState: "BOUND",
            testId: "9701",
            componentId: null,
            callComponentId: null,
          },
          {
            sourceRowKey: "RAW-B",
            subIdentity: "",
            mappingState: "BOUND",
            testId: "9702",
            componentId: null,
            callComponentId: null,
          },
          {
            sourceRowKey: "RAW-C",
            subIdentity: "",
            mappingState: "EXCLUDED",
            testId: null,
            componentId: null,
            callComponentId: null,
          },
        ],
        results: [
          {
            sourceRowKey: "RAW-A",
            subIdentity: "",
            rawValue: "DETECTED",
            mappingState: "BOUND",
            testResultId: "811",
          },
          {
            sourceRowKey: "RAW-A",
            subIdentity: "",
            rawValue: "NOT DETECTED",
            mappingState: "BOUND",
            testResultId: "812",
          },
          {
            sourceRowKey: "RAW-C",
            subIdentity: "",
            rawValue: "HIGH",
            mappingState: "EXCLUDED",
            testResultId: null,
          },
        ],
      },
    ]);

    expect(screen.getByText("Mappings saved")).toBeVisible();
    const confirm = screen.getByRole("button", {
      name: "Confirm mapping",
    });
    expect(confirm).toBeEnabled();
    await userEvent.click(confirm);

    await waitFor(() =>
      expect(confirmAnalyzerMapping).toHaveBeenCalledWith(
        "501",
        {
          baseMappingFingerprint: saved.mappingFingerprint,
          confirmedRows: [
            { sourceRowKey: "RAW-A", subIdentity: "", rawValue: null },
            { sourceRowKey: "RAW-A", subIdentity: "", rawValue: "DETECTED" },
            {
              sourceRowKey: "RAW-A",
              subIdentity: "",
              rawValue: "NOT DETECTED",
            },
            { sourceRowKey: "RAW-B", subIdentity: "", rawValue: null },
          ],
          excludedRows: [
            { sourceRowKey: "RAW-C", subIdentity: "", rawValue: null },
            { sourceRowKey: "RAW-C", subIdentity: "", rawValue: "HIGH" },
          ],
        },
        expect.any(Function),
      ),
    );
    expect(
      screen.getByText(/Confirmed by Lab Admin on Aug 22, 2026/),
    ).toBeVisible();
  });

  it("keeps a saved exclusion checked when the server clears its previous target", async () => {
    const saved = {
      ...mapping,
      mappingFingerprint: `sha256:${"d".repeat(64)}`,
      tests: mapping.tests.map((test) =>
        test.sourceRowKey === "RAW-A"
          ? {
              ...test,
              mappingState: "EXCLUDED",
              testId: null,
              selectedTest: null,
              componentId: null,
              callComponentId: null,
              results: test.results.map((result) => ({
                ...result,
                mappingState: "EXCLUDED",
                resultOptionId: null,
                selectedOption: null,
              })),
            }
          : test,
      ),
      confirmation: { ...unconfirmed, state: "STALE" },
    };
    saveAnalyzerMapping.mockImplementation((_id, _request, callback) =>
      callback(saved),
    );
    renderEditor();
    await showAllRows();
    const excluded = await screen.findByRole("checkbox", {
      name: "Do not receive RAW-A",
    });
    await userEvent.click(excluded);
    await userEvent.click(screen.getByRole("button", { name: "Save mapping" }));
    await userEvent.click(
      within(await screen.findByRole("dialog")).getByRole("button", {
        name: "Save changes",
      }),
    );
    await screen.findByText("Mappings saved");
    expect(
      screen.getByRole("checkbox", { name: "Do not receive RAW-A" }),
    ).toBeChecked();
    const confirm = screen.getByRole("button", {
      name: "Confirm mapping",
    });
    expect(confirm).toBeEnabled();
    await userEvent.click(confirm);
    expect(confirmAnalyzerMapping).toHaveBeenCalledWith(
      "501",
      expect.objectContaining({
        baseMappingFingerprint: saved.mappingFingerprint,
        excludedRows: expect.arrayContaining([
          { sourceRowKey: "RAW-A", subIdentity: "", rawValue: null },
        ]),
      }),
      expect.any(Function),
    );
  });

  it("keeps a saved value exclusion when the server clears its answer in a long answer list", async () => {
    const longAnswerList = [
      ...resultOptions[9701],
      ...Array.from({ length: 12 }, (_, index) => ({
        id: `90${index}`,
        value: `V${index}`,
        label: `Answer ${index}`,
      })),
    ];
    getAnalyzerMappingResultOptions.mockImplementation((testId, callback) =>
      callback(String(testId) === "9701" ? longAnswerList : []),
    );
    const saved = {
      ...mapping,
      mappingFingerprint: `sha256:${"d".repeat(64)}`,
      tests: mapping.tests.map((test) =>
        test.sourceRowKey === "RAW-A"
          ? {
              ...test,
              results: test.results.map((result) =>
                result.rawValue === "DETECTED"
                  ? {
                      ...result,
                      mappingState: "EXCLUDED",
                      resultOptionId: null,
                      selectedOption: null,
                    }
                  : result,
              ),
            }
          : test,
      ),
      confirmation: { ...unconfirmed, state: "STALE" },
    };
    saveAnalyzerMapping.mockImplementation((_id, _request, callback) =>
      callback(saved),
    );
    renderEditor();
    await showAllRows();
    await userEvent.click(
      await screen.findByRole("checkbox", { name: "Do not receive DETECTED" }),
    );
    await userEvent.click(screen.getByRole("button", { name: "Save mapping" }));
    await userEvent.click(
      within(await screen.findByRole("dialog")).getByRole("button", {
        name: "Save changes",
      }),
    );
    await screen.findByText("Mappings saved");

    expect(
      screen.getByRole("checkbox", { name: "Do not receive DETECTED" }),
    ).toBeChecked();
    await userEvent.click(screen.getByRole("button", { name: "Save mapping" }));
    expect(
      within(await screen.findByRole("dialog")).getByText(
        "Nothing has changed since the last save.",
      ),
    ).toBeVisible();
  });

  it("keeps the selections of an excluded test so that un-excluding restores them", async () => {
    renderEditor();
    await screen.findByRole("heading", {
      level: 1,
      name: "Cepheid GeneXpert MTB/RIF mappings",
    });
    const rawA = () =>
      screen
        .getAllByTestId("analyzer-type-mapping-row")
        .find((row) => within(row).queryByText("RAW-A"));

    await userEvent.click(
      within(rawA()).getByRole("checkbox", { name: "Do not receive RAW-A" }),
    );
    expect(
      within(rawA()).getByRole("combobox", { name: "OpenELIS test for RAW-A" }),
    ).toBeDisabled();

    await userEvent.click(
      within(rawA()).getByRole("checkbox", { name: "Do not receive RAW-A" }),
    );

    expect(
      within(rawA()).getByRole("combobox", { name: "OpenELIS test for RAW-A" }),
    ).toHaveValue("Rifampin Resistance · RIF · 46244-0");
    expect(
      within(rawA()).getByRole("combobox", {
        name: "OpenELIS result for DETECTED",
      }),
    ).toHaveTextContent("Resistant");
    // Back where it started, so Save has nothing to write.
    await userEvent.click(screen.getByRole("button", { name: "Save mapping" }));
    expect(
      within(await screen.findByRole("dialog")).getByText(
        "Nothing has changed since the last save.",
      ),
    ).toBeVisible();
  });

  it("keeps a result the operator excluded excluded when its test is excluded and un-excluded", async () => {
    renderEditor();
    await screen.findByRole("heading", {
      level: 1,
      name: "Cepheid GeneXpert MTB/RIF mappings",
    });
    const rawA = () =>
      screen
        .getAllByTestId("analyzer-type-mapping-row")
        .find((row) => within(row).queryByText("RAW-A"));
    const detected = () =>
      within(rawA()).getByRole("checkbox", {
        name: "Do not receive DETECTED",
      });

    await userEvent.click(detected());
    await userEvent.click(
      within(rawA()).getByRole("checkbox", { name: "Do not receive RAW-A" }),
    );
    await userEvent.click(
      within(rawA()).getByRole("checkbox", { name: "Do not receive RAW-A" }),
    );

    expect(detected()).toBeChecked();
  });

  it("names the old and new test when a mapped row is pointed at another test", async () => {
    renderEditor();
    await screen.findByRole("heading", {
      level: 1,
      name: "Cepheid GeneXpert MTB/RIF mappings",
    });
    const rawA = screen
      .getAllByTestId("analyzer-type-mapping-row")
      .find((row) => within(row).queryByText("RAW-A"));
    const picker = within(rawA).getByRole("combobox", {
      name: "OpenELIS test for RAW-A",
    });
    await userEvent.clear(picker);
    await userEvent.type(picker, "94558-4");
    await userEvent.click(
      await screen.findByRole("option", {
        name: "Unconfigured qualitative test · UNCONFIGURED · 94558-4",
      }),
    );
    await userEvent.click(screen.getByRole("button", { name: "Save mapping" }));

    const changes = within(
      await screen.findByTestId("analyzer-mapping-changes"),
    );
    expect(
      changes.getByText("Rifampin Resistance to Unconfigured qualitative test"),
    ).toBeVisible();
    expect(changes.getByText("Resistant to Needs mapping")).toBeVisible();
  });

  it("lists every mapped row that becomes excluded before Save writes it", async () => {
    renderEditor();
    await screen.findByRole("heading", {
      level: 1,
      name: "Cepheid GeneXpert MTB/RIF mappings",
    });
    const rawA = screen
      .getAllByTestId("analyzer-type-mapping-row")
      .find((row) => within(row).queryByText("RAW-A"));

    await userEvent.click(
      within(rawA).getByRole("checkbox", { name: "Do not receive RAW-A" }),
    );
    await userEvent.click(screen.getByRole("button", { name: "Save mapping" }));

    const changes = within(
      await screen.findByTestId("analyzer-mapping-changes"),
    );
    expect(changes.getByText("RAW-A")).toBeVisible();
    expect(changes.getByText("RAW-A / DETECTED")).toBeVisible();
    expect(
      changes.getByText("Rifampin Resistance to Not received"),
    ).toBeVisible();
    expect(changes.getByText("Resistant to Not received")).toBeVisible();
    expect(saveAnalyzerMapping).not.toHaveBeenCalled();
  });

  it("marks a row the operator edited and leaves defaults unmarked", async () => {
    getAnalyzerMapping.mockImplementation((_id, callback) =>
      callback({
        ...mapping,
        tests: mapping.tests.map((test) =>
          test.sourceRowKey === "RAW-A"
            ? { ...test, origin: "OVERRIDE" }
            : { ...test, origin: "DEFAULT" },
        ),
      }),
    );
    renderEditor();
    await screen.findByRole("heading", {
      level: 1,
      name: "Cepheid GeneXpert MTB/RIF mappings",
    });

    expect(screen.getAllByText("Edited")).toHaveLength(1);
  });

  it("opens a type's defaults on its current revision when the address names none", async () => {
    getAnalyzerTypeCatalog.mockImplementation((callback) =>
      callback({ types: [{ profileId: "shipped.genexpert", revision: 2 }] }),
    );
    renderDefaults("/analyzers/types/shipped.genexpert/mapping");

    await waitFor(() =>
      expect(screen.getByTestId("location")).toHaveTextContent("revision=2"),
    );
    expect(getAnalyzerTypeDefaults).toHaveBeenCalledWith(
      "shipped.genexpert",
      2,
      expect.any(Function),
      null,
    );
    expect(
      await screen.findByText(/Defaults for new analyzers of this type/),
    ).toBeVisible();
  });

  it("says an adoption address names no revision instead of loading forever", async () => {
    render(
      <MemoryRouter initialEntries={["/analyzers/501/adoption"]}>
        <IntlProvider locale="en" messages={messages}>
          <Route path="/analyzers/:analyzerId/adoption">
            <AnalyzerTypeMappingEditor />
            <LocationProbe />
          </Route>
          <Route path="/analyzers" exact>
            <LocationProbe />
          </Route>
        </IntlProvider>
      </MemoryRouter>,
    );

    expect(
      screen.getByText(/This address names no revision of the analyzer type/),
    ).toBeVisible();
    await userEvent.click(screen.getByRole("button", { name: "Back" }));
    expect(screen.getByTestId("location")).toHaveTextContent(/^\/analyzers$/);
  });

  it("shows a type's defaults read-only, with no way to save, confirm or apply them", async () => {
    renderDefaults();

    expect(
      await screen.findByText(/Defaults for new analyzers of this type/),
    ).toBeVisible();
    expect(getAnalyzerTypeDefaults).toHaveBeenCalledWith(
      "shipped.genexpert",
      2,
      expect.any(Function),
      null,
    );
    expect(getAnalyzerMapping).not.toHaveBeenCalled();
    expect(screen.getByText("GeneXpert - Main Lab")).toBeVisible();
    expect(
      screen.queryByRole("button", { name: "Save mapping" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", {
        name: "Confirm mapping",
      }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", {
        name: "Apply and retry held results",
      }),
    ).not.toBeInTheDocument();
    // Defaults read as text: there is nothing to pick or tick.
    await showAllRows();
    expect(screen.getAllByTestId("analyzer-type-mapping-row")).not.toHaveLength(
      0,
    );
    expect(screen.queryAllByRole("combobox")).toHaveLength(0);
    expect(screen.queryAllByRole("checkbox")).toHaveLength(0);
  });

  describe("an answer the server suggests for an unmapped value", () => {
    const [resistant, susceptible] = resultOptions["9701"];
    const mtbDetectionTest = {
      id: "9704",
      name: "MTB detection",
      code: "MTBDET",
      codings: [{ system: "http://loinc.org", code: "94551-9" }],
    };
    // Every value carries a suggestion, so only the row's state decides
    // whether it is offered.
    const suggestingMapping = {
      ...mapping,
      tests: [
        {
          ...mapping.tests[0],
          results: [
            { ...mapping.tests[0].results[0], suggestedOption: resistant },
            { ...mapping.tests[0].results[1], suggestedOption: susceptible },
            {
              rawValue: "INVALID",
              mappingState: "EXCLUDED",
              resultOptionId: null,
              selectedOption: null,
              suggestedOption: resistant,
            },
            {
              rawValue: "ERROR",
              mappingState: "UNRESOLVED",
              unresolvedReason: "NO_MATCH",
              resultOptionId: null,
              selectedOption: null,
              suggestedOption: null,
            },
          ],
        },
        ...mapping.tests.slice(1),
      ],
    };

    const rowFor = (rawCode) =>
      screen
        .getAllByTestId("analyzer-type-mapping-row")
        .find((row) => within(row).queryByText(rawCode));
    const valueRow = (row, rawValue) =>
      within(row)
        .getAllByRole("listitem")
        .find((item) => within(item).queryByText(rawValue));

    beforeEach(() => {
      getAnalyzerMapping.mockImplementation((_id, callback) =>
        callback(suggestingMapping),
      );
      getAnalyzerTypeDefaults.mockImplementation(
        (_profileId, _revision, callback) =>
          callback({ ...suggestingMapping, analyzerId: null, mappingId: null }),
      );
      getAnalyzerMappingTests.mockImplementation((callback) =>
        callback([...catalogTests, mtbDetectionTest]),
      );
      getAnalyzerMappingResultOptions.mockImplementation((testId, callback) =>
        callback(
          testId === mtbDetectionTest.id
            ? [{ id: "821", value: "MTB", label: "MTB detected" }]
            : resultOptions[testId] || [],
        ),
      );
    });

    it("offers it on the unmapped value and maps the value to it in one click", async () => {
      renderEditor();
      await screen.findByRole("heading", {
        level: 1,
        name: "Cepheid GeneXpert MTB/RIF mappings",
      });
      const notDetected = valueRow(rowFor("RAW-A"), "NOT DETECTED");
      expect(
        within(notDetected).getByText("Suggested match: Susceptible"),
      ).toBeVisible();

      await userEvent.click(
        within(notDetected).getByRole("button", {
          name: "Use suggested answer",
        }),
      );

      const mapped = valueRow(rowFor("RAW-A"), "NOT DETECTED");
      expect(
        within(mapped).getByRole("combobox", {
          name: "OpenELIS result for NOT DETECTED",
        }),
      ).toHaveTextContent("Susceptible");
      expect(
        within(mapped).queryByRole("button", { name: "Use suggested answer" }),
      ).not.toBeInTheDocument();

      await userEvent.click(
        screen.getByRole("button", { name: "Save mapping" }),
      );
      await userEvent.click(
        within(await screen.findByRole("dialog")).getByRole("button", {
          name: "Save changes",
        }),
      );
      await waitFor(() => expect(saveAnalyzerMapping).toHaveBeenCalledTimes(1));
      expect(saveAnalyzerMapping.mock.calls[0][1].results).toContainEqual({
        sourceRowKey: "RAW-A",
        subIdentity: "",
        rawValue: "NOT DETECTED",
        mappingState: "BOUND",
        testResultId: susceptible.id,
      });
    });

    it("offers it only on a value that is still unmapped", async () => {
      renderEditor();
      await screen.findByRole("heading", {
        level: 1,
        name: "Cepheid GeneXpert MTB/RIF mappings",
      });
      await showAllRows();
      const rawA = rowFor("RAW-A");

      // Mapped (DETECTED), excluded (INVALID) and suggestion-less (ERROR)
      // values offer nothing; only NOT DETECTED does.
      const offers = within(rawA).getAllByRole("button", {
        name: "Use suggested answer",
      });
      expect(offers).toHaveLength(1);
      expect(valueRow(rawA, "NOT DETECTED")).toContainElement(offers[0]);
      expect(
        within(rawA).queryByText("Suggested match: Resistant"),
      ).not.toBeInTheDocument();
    });

    it("offers nothing in a type's read-only defaults", async () => {
      renderDefaults();
      expect(
        await screen.findByText(/Defaults for new analyzers of this type/),
      ).toBeVisible();
      await showAllRows();
      expect(valueRow(rowFor("RAW-A"), "NOT DETECTED")).toBeInTheDocument();

      expect(
        screen.queryByRole("button", { name: "Use suggested answer" }),
      ).not.toBeInTheDocument();
      expect(
        screen.queryByText("Suggested match: Susceptible"),
      ).not.toBeInTheDocument();
    });

    it("withdraws it while the value's test is one the suggestion was not made for", async () => {
      renderEditor();
      await screen.findByRole("heading", {
        level: 1,
        name: "Cepheid GeneXpert MTB/RIF mappings",
      });
      expect(
        within(valueRow(rowFor("RAW-A"), "NOT DETECTED")).getByRole("button", {
          name: "Use suggested answer",
        }),
      ).toBeVisible();

      const pickTest = async (code, optionName) => {
        const picker = within(rowFor("RAW-A")).getByRole("combobox", {
          name: "OpenELIS test for RAW-A",
        });
        await userEvent.clear(picker);
        await userEvent.type(picker, code);
        await userEvent.click(
          await screen.findByRole("option", { name: optionName }),
        );
      };

      // Susceptible is not an answer of MTB detection.
      await pickTest("MTBDET", "MTB detection · MTBDET · 94551-9");
      const onOtherTest = valueRow(rowFor("RAW-A"), "NOT DETECTED");
      expect(
        await within(onOtherTest).findByRole("combobox", {
          name: "OpenELIS result for NOT DETECTED",
        }),
      ).toBeInTheDocument();
      expect(
        within(onOtherTest).queryByRole("button", {
          name: "Use suggested answer",
        }),
      ).not.toBeInTheDocument();
      expect(
        within(onOtherTest).queryByText("Suggested match: Susceptible"),
      ).not.toBeInTheDocument();

      // Back on the test it was made for, the suggestion holds again.
      await pickTest("RIF", "Rifampin Resistance · RIF · 46244-0");
      expect(
        await within(valueRow(rowFor("RAW-A"), "NOT DETECTED")).findByRole(
          "button",
          { name: "Use suggested answer" },
        ),
      ).toBeVisible();
    });
  });
});
