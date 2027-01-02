import React from "react";
import { vi } from "vitest";
vi.mock("../../common/textMacro/TextMacroService", () => ({
  getTextMacros: vi.fn(() => Promise.resolve([])),
}));
import { render, screen, fireEvent, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { IntlProvider } from "react-intl";
import CaseTestingWorkspace from "../CaseTestingWorkspace";
import { ConfigurationContext } from "../../layout/Layout";
import UserSessionDetailsContext from "../../../UserSessionDetailsContext";
import messages from "../../../languages/en.json";
import { getTextMacros } from "../../common/textMacro/TextMacroService";
import { getFromOpenElisServer } from "../../utils/Utils";
import {
  expandedPhrase,
  offerOnePhrasePerContext,
  typePhraseCode,
} from "./phraseFields";
vi.mock("../../esignature/api", async () => ({
  ...(await vi.importActual("../../esignature/api")),
  isEsigEnabled: vi.fn(() => Promise.resolve({ enabled: false })),
  isUserCertified: vi.fn(() => Promise.resolve({ certified: true })),
  getSessionStatus: vi.fn(() =>
    Promise.resolve({ sessionActive: false, signingCount: 0 }),
  ),
  executeSignature: vi.fn(() => Promise.resolve({ signatureId: 9 })),
}));
import { executeSignature, isEsigEnabled } from "../../esignature/api";
vi.mock("../../utils/Utils", async () => ({
  ...(await vi.importActual("../../utils/Utils")),
  getFromOpenElisServer: vi.fn((url, cb) =>
    cb(
      url === "/rest/users"
        ? [{ id: "8", value: "Other technician" }]
        : { tests: [{ id: "30", name: "Follow-up test" }], panels: [] },
    ),
  ),
}));
const detail = {
  id: "case-1",
  canWrite: true,
  canValidate: true,
  canLogCritical: true,
  samples: [
    {
      sampleItemId: "sample-1",
      sampleTypeId: "type-1",
      specimenType: "Sputum",
      label: "Sputum sample 1",
    },
  ],
};
const component = (id, name) => ({
  analysisId: "20",
  testResultComponentId: id,
  testName: name,
  resultType: "N",
  resultValue: "",
  rawResultValue: "",
  reportingDecimalPlaces: 0,
  dictionaryResults: [],
});
const assay = {
  analysisId: "20",
  testId: "10",
  testName: "Two-component assay",
  status: "NotStarted",
  version: "123",
  placement: "INITIAL",
  canEdit: true,
  canValidate: false,
  testedElsewhere: false,
  components: [component("primary", "MTB"), component("rif", "Rifampicin")],
};
const service = () => ({
  getTests: vi.fn().mockResolvedValue([assay]),
  getTimeline: vi.fn().mockResolvedValue([]),
  saveResults: vi
    .fn()
    .mockResolvedValue([{ ...assay, status: "TechnicalAcceptance" }]),
  setTestedElsewhere: vi.fn(),
  addTests: vi.fn().mockResolvedValue([assay]),
  addNote: vi.fn(),
  validateResult: vi.fn(),
});
const show = (api, data = detail) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseTestingWorkspace detail={data} service={api} />
    </IntlProvider>,
  );
const showSignedIn = (api, onCaseChanged) =>
  render(
    <UserSessionDetailsContext.Provider
      value={{ userSessionDetails: { userId: "1" } }}
    >
      <IntlProvider locale="en" messages={messages}>
        <CaseTestingWorkspace
          detail={detail}
          service={api}
          onCaseChanged={onCaseChanged}
        />
      </IntlProvider>
    </UserSessionDetailsContext.Provider>,
  );
const openEditor = async () =>
  fireEvent.click(await screen.findByRole("button", { name: "Enter or edit" }));
const enter = (name, value) =>
  fireEvent.change(
    screen.getByRole("textbox", { name: `Result for ${name}` }),
    { target: { value } },
  );
describe("case testing workspace", () => {
  test("note errors stay visible while viewing the timeline", async () => {
    const api = service();
    api.addNote.mockRejectedValue(new Error("save failed"));
    show(api);
    await screen.findByText("Two-component assay");
    fireEvent.click(screen.getByRole("button", { name: "Case timeline" }));
    fireEvent.change(screen.getByLabelText("New note"), {
      target: { value: "Follow up" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Save note" }));
    expect(
      await screen.findByText(messages["microbiology.testing.saveError"]),
    ).toBeVisible();
  });

  const twoUrines = {
    ...detail,
    samples: ["1", "2"].map((n) => ({
      sampleItemId: `urine-${n}`,
      sampleTypeId: "type-1",
      specimenType: "Urine",
      label: `ACC-${n}`,
    })),
  };
  test("names the specimen of each test when the case has more than one", async () => {
    const api = service();
    api.getTests.mockResolvedValue([
      { ...assay, sampleItemId: "urine-1" },
      { ...assay, analysisId: "21", sampleItemId: "urine-2" },
    ]);
    show(api, twoUrines);
    const table = (
      await screen.findAllByRole("table", { name: "Testing and results" })
    )[0];
    expect(
      within(table).getByRole("columnheader", { name: "Specimen" }),
    ).toBeInTheDocument();
    const rows = within(table).getAllByRole("row").slice(1);
    expect(
      rows.map((row) => within(row).getAllByRole("cell")[1].textContent),
    ).toEqual(["ACC-1", "ACC-2"]);
  });

  test("names the specimen of each test picker when the case has more than one", async () => {
    show(service(), twoUrines);
    expect(
      await screen.findByRole("button", { name: "Urine (ACC-1) — 0" }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "Urine (ACC-2) — 0" }),
    ).toBeInTheDocument();
  });

  test("a case with one specimen keeps its test table and picker unchanged", async () => {
    show(service());
    const table = (
      await screen.findAllByRole("table", { name: "Testing and results" })
    )[0];
    expect(
      within(table)
        .getAllByRole("columnheader")
        .map((header) => header.textContent),
    ).toEqual(
      [
        "test",
        "result",
        "flag",
        "performedBy",
        "status",
        "actions",
        "notes",
      ].map((key) => messages[`microbiology.testing.${key}`]),
    );
    expect(
      screen.getByRole("button", { name: "Sputum — 0" }),
    ).toBeInTheDocument();
  });

  test("the test picker does not offer a culture test the specimen already has", async () => {
    show(service(), {
      ...detail,
      samples: [{ ...detail.samples[0], cultureOrderTestIds: ["30"] }],
    });
    await screen.findByText("Two-component assay");
    fireEvent.click(screen.getByRole("button", { name: /Sputum/ }));
    expect(screen.queryByRole("button", { name: "Follow-up test" })).toBeNull();
  });
  test("the test picker offers a test the specimen does not have", async () => {
    show(service());
    await screen.findByText("Two-component assay");
    fireEvent.click(screen.getByRole("button", { name: /Sputum/ }));
    expect(
      screen.getByRole("button", { name: "Follow-up test" }),
    ).toBeInTheDocument();
  });
  test("rejected specimens are excluded from the test picker", async () => {
    const api = service();
    show(api, {
      ...detail,
      samples: [
        ...detail.samples,
        {
          sampleItemId: "rejected",
          sampleTypeId: "type-2",
          specimenType: "Rejected urine",
          sampleRejected: true,
        },
      ],
    });
    await screen.findByText("Two-component assay");
    expect(screen.getByRole("button", { name: /Sputum/ })).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: /Rejected urine/ }),
    ).not.toBeInTheDocument();
  });
  test("incoming placement refreshes additional results without reopening the case", async () => {
    const api = service();
    api.getIncoming = vi.fn().mockResolvedValue([
      {
        id: "incoming-1",
        testName: "Incoming assay",
        state: "WAITING",
        sampleItemId: "sample-1",
        receivedAt: "2026-01-01T10:00:00Z",
        result: { components: [{ value: "12" }] },
      },
    ]);
    api.placeIncoming = vi.fn().mockResolvedValue({});
    show(api);
    await screen.findByText("Two-component assay");
    for (const name of [
      "Initial testing",
      "Culture",
      "Isolates",
      "AST / DST",
      "Report and release",
    ]) {
      expect(screen.getByRole("button", { name, exact: true })).toBeVisible();
    }
    fireEvent.click(
      screen.getByRole("button", { name: "Incoming results", exact: true }),
    );
    fireEvent.click(
      await screen.findByRole("button", { name: "Review placement" }),
    );
    api.getTests.mockResolvedValue([
      {
        ...assay,
        testName: "Placed assay",
        placement: "ADDITIONAL",
        status: "TechnicalAcceptance",
        components: [{ ...component("primary", "MTB"), resultValue: "12" }],
      },
    ]);
    fireEvent.click(screen.getByRole("button", { name: "Place result" }));
    await waitFor(() => expect(api.getTests).toHaveBeenCalledTimes(2));
    fireEvent.click(
      screen.getByRole("button", { name: "Additional testing", exact: true }),
    );
    expect(await screen.findByText("Placed assay")).toBeVisible();
    expect(screen.getByText("Awaiting validation")).toBeVisible();
    expect(screen.getByText(/12/)).toBeVisible();
  });

  test("edits components independently and submits the current version", async () => {
    const api = service();
    show(api);
    await openEditor();
    enter("MTB", "12");
    enter("Rifampicin", "34");
    expect(screen.getByRole("textbox", { name: "Result for MTB" })).toHaveValue(
      "12",
    );
    fireEvent.click(screen.getByRole("button", { name: "Save results" }));
    await waitFor(() =>
      expect(api.saveResults).toHaveBeenCalledWith(
        "case-1",
        "20",
        expect.objectContaining({
          version: "123",
          components: [
            expect.objectContaining({ componentId: "primary", value: "12" }),
            expect.objectContaining({ componentId: "rif", value: "34" }),
          ],
        }),
      ),
    );
    await screen.findByText("Awaiting validation");
  });
  test("saving and validating a result reload the case so its release buttons follow", async () => {
    const api = service();
    const awaiting = {
      ...assay,
      status: "TechnicalAcceptance",
      canEdit: false,
      canValidate: true,
    };
    api.saveResults.mockResolvedValue([awaiting]);
    api.validateResult.mockResolvedValue([
      { ...awaiting, status: "Finalized", canValidate: false },
    ]);
    const changed = vi.fn();
    showSignedIn(api, changed);
    await openEditor();
    enter("MTB", "12");
    enter("Rifampicin", "34");
    fireEvent.click(screen.getByRole("button", { name: "Save results" }));
    await screen.findByText("Awaiting validation");
    expect(changed).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByRole("button", { name: "Validate" }));
    await screen.findByText("Validated");
    expect(api.validateResult).toHaveBeenCalledWith("case-1", "20", "123");
    expect(changed).toHaveBeenCalledTimes(2);
  });
  test("a failed validation leaves the case as it was", async () => {
    const api = service();
    api.getTests.mockResolvedValue([
      {
        ...assay,
        status: "TechnicalAcceptance",
        canEdit: false,
        canValidate: true,
      },
    ]);
    api.validateResult.mockRejectedValue(new Error("stale"));
    const changed = vi.fn();
    showSignedIn(api, changed);
    fireEvent.click(await screen.findByRole("button", { name: "Validate" }));
    expect(
      await screen.findByText(messages["microbiology.testing.saveError"]),
    ).toBeVisible();
    expect(changed).not.toHaveBeenCalled();
  });
  test("validating one test is signed as a validation of that result, not a batch", async () => {
    isEsigEnabled.mockResolvedValueOnce({ enabled: true });
    const api = service();
    api.getTests.mockResolvedValue([
      {
        ...assay,
        status: "TechnicalAcceptance",
        canEdit: false,
        canValidate: true,
      },
    ]);
    api.validateResult.mockResolvedValue([
      { ...assay, status: "Finalized", canValidate: false },
    ]);
    render(
      <UserSessionDetailsContext.Provider
        value={{ userSessionDetails: { userId: "1", loginName: "admin" } }}
      >
        <IntlProvider locale="en" messages={messages}>
          <CaseTestingWorkspace detail={detail} service={api} />
        </IntlProvider>
      </UserSessionDetailsContext.Provider>,
    );
    fireEvent.click(await screen.findByRole("button", { name: "Validate" }));
    const password = await screen.findByLabelText("Password");
    fireEvent.change(password, { target: { value: "adminADMIN!" } });
    fireEvent.keyDown(password, { key: "Enter", code: "Enter" });

    await waitFor(() =>
      expect(executeSignature).toHaveBeenCalledWith(
        expect.objectContaining({ recordType: "VALIDATION", recordId: 20 }),
      ),
    );
    await waitFor(() =>
      expect(api.validateResult).toHaveBeenCalledWith("case-1", "20", "123"),
    );
  });
  test.each(["M", "C"])(
    "empty %s selections cannot be submitted",
    async (type) => {
      const api = service();
      api.getTests.mockResolvedValue([
        {
          ...assay,
          components: [
            {
              ...component("selection", "Selection"),
              resultType: type,
              multiSelectResultValues: "{}",
            },
          ],
        },
      ]);
      show(api);
      await openEditor();
      expect(
        screen.getByRole("button", { name: "Save results" }),
      ).toBeDisabled();
      expect(api.saveResults).not.toHaveBeenCalled();
    },
  );
  test.each(["M", "C"])(
    "a selected %s result remains saveable",
    async (type) => {
      const api = service();
      api.getTests.mockResolvedValue([
        {
          ...assay,
          components: [
            {
              ...component("selection", "Selection"),
              resultType: type,
              multiSelectResultValues: '{"1":"42"}',
              dictionaryResults: [{ id: "42", value: "Selected option" }],
            },
          ],
        },
      ]);
      show(api);
      await openEditor();
      expect(
        screen.getByRole("button", { name: "Save results" }),
      ).toBeEnabled();
    },
  );
  test("blank selection groups cannot be submitted", async () => {
    const api = service();
    api.getTests.mockResolvedValue([
      {
        ...assay,
        components: [
          {
            ...component("selection", "Selection"),
            resultType: "M",
            multiSelectResultValues: '{"1":" , "}',
          },
        ],
      },
    ]);
    show(api);
    await openEditor();
    expect(screen.getByRole("button", { name: "Save results" })).toBeDisabled();
  });
  test.each(["<1.5×10⁵", ">10⁻³"])(
    "accepts qualified scientific notation %s",
    async (value) => {
      const api = service();
      show(api);
      await openEditor();
      enter("MTB", value);
      expect(
        screen.getByRole("button", { name: "Save results" }),
      ).toBeEnabled();
      fireEvent.click(screen.getByRole("button", { name: "Save results" }));
      await waitFor(() =>
        expect(api.saveResults).toHaveBeenCalledWith(
          "case-1",
          "20",
          expect.objectContaining({
            components: expect.arrayContaining([
              expect.objectContaining({ componentId: "primary", value }),
            ]),
          }),
        ),
      );
    },
  );
  test("extra decimals warn without blocking the save, and failed saves preserve both fields", async () => {
    const api = service();
    api.saveResults.mockRejectedValue(new Error("stale"));
    show(api);
    await openEditor();
    enter("MTB", "12.5");
    expect(
      await screen.findByText(/full entered value is retained/),
    ).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Save results" })).toBeEnabled();
    enter("MTB", "12");
    enter("Rifampicin", "34");
    fireEvent.click(screen.getByRole("button", { name: "Save results" }));
    await screen.findByText(messages["microbiology.testing.preservedDraft"]);
    expect(screen.getByRole("textbox", { name: "Result for MTB" })).toHaveValue(
      "12",
    );
    expect(
      screen.getByRole("textbox", { name: "Result for Rifampicin" }),
    ).toHaveValue("34");
  });
  test("extra decimals warn and the full value is saved", async () => {
    const api = service();
    show(api);
    await openEditor();
    enter("MTB", "12.345");
    enter("Rifampicin", "34");
    expect(
      await screen.findByText(/full entered value is retained/),
    ).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Save results" }));
    await waitFor(() =>
      expect(api.saveResults).toHaveBeenCalledWith(
        "case-1",
        "20",
        expect.objectContaining({
          components: [
            expect.objectContaining({
              componentId: "primary",
              value: "12.345",
            }),
            expect.objectContaining({ componentId: "rif", value: "34" }),
          ],
        }),
      ),
    );
    await screen.findByText("Awaiting validation");
  });
  test("out-of-unit readers cannot edit, validate, add tests, or append notes", async () => {
    const api = service();
    api.getTests.mockResolvedValue([
      { ...assay, canEdit: true, canValidate: true },
    ]);
    show(api, { ...detail, canWrite: false, canValidate: false });
    await screen.findByText("Two-component assay");
    for (const name of [
      "Enter or edit",
      "Validate",
      "Add selected tests",
      "Save note",
    ])
      expect(screen.queryByRole("button", { name })).toBeNull();
    expect(screen.queryByLabelText("New note")).toBeNull();
  });
  test("switching scope shows additional analyses", async () => {
    const api = service();
    api.getTests.mockResolvedValue([
      assay,
      {
        ...assay,
        analysisId: "21",
        testName: "Additional assay",
        placement: "ADDITIONAL",
      },
    ]);
    show(api);
    await screen.findByText("Two-component assay");
    expect(screen.queryByText("Additional assay")).toBeNull();
    fireEvent.click(document.querySelector("#case-scope-ADDITIONAL button"));
    expect(screen.getByText("Additional assay")).toBeTruthy();
    expect(screen.queryByText("Two-component assay")).toBeNull();
  });
  test("case notes and result notes expand case-note phrases and save the text", async () => {
    offerOnePhrasePerContext();
    const api = service();
    api.addNote.mockResolvedValue({ id: "n1" });
    show(api);
    await screen.findByText("Two-component assay");

    const caseNote = screen.getByLabelText("New note");
    await typePhraseCode(caseNote);
    expect(caseNote).toHaveValue("Seen Phrase for MICROBIOLOGY_CASE_NOTE ");
    fireEvent.click(screen.getByRole("button", { name: "Save note" }));
    await waitFor(() =>
      expect(api.addNote).toHaveBeenLastCalledWith(
        "case-1",
        expect.stringMatching(expandedPhrase("MICROBIOLOGY_CASE_NOTE")),
        false,
      ),
    );

    fireEvent.click(screen.getByRole("button", { name: "Notes (0)" }));
    const dialog = screen.getByRole("dialog");
    const resultNote = within(dialog).getByLabelText("New note");
    await typePhraseCode(resultNote);
    expect(resultNote).toHaveValue("Seen Phrase for MICROBIOLOGY_CASE_NOTE ");
    fireEvent.click(within(dialog).getByRole("button", { name: "Save note" }));
    await waitFor(() =>
      expect(api.addNote).toHaveBeenLastCalledWith(
        "case-1",
        expect.stringMatching(expandedPhrase("MICROBIOLOGY_CASE_NOTE")),
        false,
        "RESULT",
        "20",
      ),
    );
    expect(getTextMacros).toHaveBeenCalledWith(
      "MICROBIOLOGY_CASE_NOTE",
      expect.any(AbortSignal),
    );
  });
  test("notes preserve a failed draft and display the attributed saved entry", async () => {
    const api = service();
    api.addNote.mockRejectedValueOnce(new Error("failed")).mockResolvedValue({
      id: "n1",
      activityType: "MANUAL_NOTE",
      note: "Bench observation",
      occurredAt: "2026-10-01T10:00:00Z",
      performedByDisplay: "Technician",
    });
    show(api);
    await screen.findByText("Two-component assay");
    fireEvent.change(screen.getByLabelText("New note"), {
      target: { value: "Bench observation" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Save note" }));
    await screen.findByText(messages["microbiology.testing.saveError"]);
    expect(screen.getByLabelText("New note")).toHaveValue("Bench observation");
    fireEvent.click(screen.getByRole("button", { name: "Save note" }));
    await within(screen.getByRole("table", { name: "Case notes" })).findByText(
      "Technician",
    );
    expect(screen.getByLabelText("New note")).toHaveValue("");
    expect(api.addNote).toHaveBeenLastCalledWith(
      "case-1",
      "Bench observation",
      false,
    );
  });
  test("provenance saves preserve the result draft and refresh its version", async () => {
    const api = service();
    api.setTestedElsewhere.mockResolvedValue([
      {
        ...assay,
        version: "124",
        testedElsewhere: true,
        performingUserId: "8",
        performedAt: "2026-10-01",
        performedByDisplay: "Other technician",
      },
    ]);
    show(api);
    await openEditor();
    enter("MTB", "12");
    fireEvent.click(screen.getByLabelText("Tested elsewhere"));
    fireEvent.change(screen.getByLabelText("Performer type"), {
      target: { value: "user" },
    });
    const picker = screen.getByRole("combobox", { name: "Performed by" });
    fireEvent.click(picker);
    fireEvent.keyDown(picker, { key: "ArrowDown" });
    fireEvent.keyDown(picker, { key: "Enter" });
    fireEvent.change(screen.getByLabelText("Date performed"), {
      target: { value: "2026-10-01" },
    });
    expect(screen.getByRole("button", { name: "Save results" })).toBeDisabled();
    fireEvent.click(screen.getByRole("button", { name: "Save provenance" }));
    await waitFor(() =>
      expect(api.setTestedElsewhere).toHaveBeenCalledWith(
        "case-1",
        "20",
        expect.objectContaining({
          performingUserId: "8",
          testedElsewhere: true,
        }),
      ),
    );
    await waitFor(() =>
      expect(
        screen.getByRole("button", { name: "Save results" }),
      ).not.toBeDisabled(),
    );
    expect(screen.getByRole("textbox", { name: "Result for MTB" })).toHaveValue(
      "12",
    );
    fireEvent.click(screen.getByRole("button", { name: "Save results" }));
    await waitFor(() =>
      expect(api.saveResults).toHaveBeenCalledWith(
        "case-1",
        "20",
        expect.objectContaining({ version: "124" }),
      ),
    );
  });
  test("tested elsewhere starts on Laboratory with no performer after a result entered here", async () => {
    const api = service();
    api.getTests.mockResolvedValue([
      {
        ...assay,
        performingUserId: "8",
        performedAt: "2026-10-01",
        performedByDisplay: "Technician",
      },
    ]);
    show(api);
    await openEditor();
    fireEvent.click(screen.getByLabelText("Tested elsewhere"));
    expect(screen.getByLabelText("Performer type")).toHaveValue("lab");
    expect(screen.getByRole("combobox", { name: "Performed by" })).toHaveValue(
      "",
    );
  });
  test("a test saved as tested elsewhere by a person reopens on Person", async () => {
    const api = service();
    api.getTests.mockResolvedValue([
      {
        ...assay,
        testedElsewhere: true,
        performingUserId: "8",
        performedAt: "2026-10-01",
        performedByDisplay: "Other technician",
      },
    ]);
    show(api);
    await openEditor();
    expect(screen.getByLabelText("Performer type")).toHaveValue("user");
    expect(screen.getByRole("combobox", { name: "Performed by" })).toHaveValue(
      "Other technician",
    );
  });
});

test("critical acknowledgement applies only to the flagged component", async () => {
  const api = service();
  api.saveResults.mockRejectedValueOnce(
    Object.assign(new Error("acknowledgement required"), {
      response: {
        status: 422,
        code: "ACKNOWLEDGEMENT_REQUIRED",
        acknowledgementRequired: [
          {
            analysisId: "20",
            componentId: "primary",
            kind: "CRITICAL",
            value: "12",
            testName: "MTB",
          },
        ],
      },
    }),
  );
  show(api);
  await openEditor();
  enter("MTB", "12");
  enter("Rifampicin", "34");
  fireEvent.click(screen.getByRole("button", { name: "Save results" }));
  const confirm = await screen.findByRole("button", {
    name: /Acknowledge and save$/,
  });
  fireEvent.click(confirm);
  await waitFor(() =>
    expect(api.saveResults).toHaveBeenLastCalledWith(
      "case-1",
      "20",
      expect.objectContaining({
        components: [
          expect.objectContaining({
            componentId: "primary",
            criticalAcknowledged: true,
          }),
          expect.objectContaining({
            componentId: "rif",
            criticalAcknowledged: false,
          }),
        ],
      }),
    ),
  );
});

// Real workspace + picker + culture tree; HTTP collaborators are stubbed.
// Guards the UI wiring and source selection, not persistence or access policy.
describe("culture test chooser", () => {
  const cultureApi = () => {
    const api = service();
    api.getCultures = vi.fn().mockResolvedValue([
      {
        id: "culture-1",
        sourceSampleItemId: "sample-1",
        containerIdentifier: "PLATE-1",
        mediumName: "Blood agar",
        readings: [],
        extensions: [],
        proposals: [],
      },
    ]);
    api.getCultureOptions = vi.fn().mockResolvedValue({
      sources: detail.samples,
      media: [],
      mediaLinks: [],
      atmospheres: [],
      readings: [],
      quantities: [],
      extensionReasons: [],
      gramStainTest: { id: "30", value: "Follow-up test" },
      gramStainSampleTypeIds: ["type-1"],
    });
    return api;
  };
  const openCulture = async (api) => {
    show(api, {
      ...detail,
      samples: [
        ...detail.samples,
        {
          sampleItemId: "sample-2",
          sampleTypeId: "type-2",
          specimenType: "Blood",
        },
      ],
    });
    await screen.findByText("Two-component assay");
    fireEvent.click(document.querySelector("#case-scope-CULTURE button"));
    await screen.findByRole("heading", { name: /PLATE-1/ });
  };
  test("Gram shortcut adds the test under its culture and opens its result editor", async () => {
    const api = cultureApi();
    api.addTests.mockResolvedValue([
      assay,
      {
        ...assay,
        analysisId: "21",
        testId: "30",
        testName: "Follow-up test",
        placement: "CULTURE",
        cultureId: "culture-1",
        components: [
          { ...component("gram", "Gram morphology"), analysisId: "21" },
        ],
      },
    ]);
    await openCulture(api);
    fireEvent.click(
      screen.getByRole("button", {
        name: messages["microbiology.culture.gramStain"],
      }),
    );
    await waitFor(() =>
      expect(api.addTests).toHaveBeenCalledWith("case-1", {
        placement: "CULTURE",
        cultureId: "culture-1",
        sampleItemId: "sample-1",
        testIds: ["30"],
        panelIds: [],
      }),
    );
    expect(await screen.findByLabelText(/Gram morphology/)).toBeInTheDocument();
  });
  test("manual selection updates the selected culture picker and becomes saveable", async () => {
    const api = cultureApi();
    await openCulture(api);
    fireEvent.click(
      screen.getByRole("button", {
        name: messages["microbiology.culture.testOnCulture"],
      }),
    );
    const chooser = document.getElementById("culture-test-chooser");
    expect(
      within(chooser).getByRole("heading", {
        name: "Add test or panel on culture PLATE-1",
      }),
    ).toBeInTheDocument();
    fireEvent.click(within(chooser).getByRole("button", { name: /Sputum.*0/ }));
    fireEvent.click(
      await within(chooser).findByRole("button", { name: "Follow-up test" }),
    );
    fireEvent.click(screen.getByRole("button", { name: "Add selected tests" }));
    await waitFor(() =>
      expect(api.addTests).toHaveBeenCalledWith(
        "case-1",
        expect.objectContaining({
          cultureId: "culture-1",
          sampleItemId: "sample-1",
          testIds: ["30"],
        }),
      ),
    );
  });
  test("keeps Add selected tests disabled while the browser is offline", async () => {
    const onLine = vi
      .spyOn(window.navigator, "onLine", "get")
      .mockReturnValue(false);
    try {
      await openCulture(cultureApi());
      fireEvent.click(
        screen.getByRole("button", {
          name: messages["microbiology.culture.testOnCulture"],
        }),
      );
      const chooser = document.getElementById("culture-test-chooser");
      fireEvent.click(
        within(chooser).getByRole("button", { name: /Sputum.*0/ }),
      );
      fireEvent.click(
        await within(chooser).findByRole("button", { name: "Follow-up test" }),
      );
      expect(
        screen.getByRole("button", { name: "Add selected tests" }),
      ).toBeDisabled();
    } finally {
      onLine.mockRestore();
    }
  });
  test("keeps the Gram stain shortcut disabled while the browser is offline", async () => {
    const onLine = vi
      .spyOn(window.navigator, "onLine", "get")
      .mockReturnValue(false);
    try {
      await openCulture(cultureApi());
      expect(
        screen.getByRole("button", {
          name: messages["microbiology.culture.gramStain"],
        }),
      ).toBeDisabled();
    } finally {
      onLine.mockRestore();
    }
  });
});

it("honors the worklist setup action through the shared chooser and records the selected row outcome", async () => {
  const api = service();
  const row = {
    id: "culture-1",
    sourceSampleItemId: "sample-1",
    containerIdentifier: "PLATE-1",
    inoculatedAt: "2026-01-01T10:00:00Z",
    duration: 48,
    durationUnit: "HOURS",
    readings: [],
    extensions: [],
    proposals: [],
  };
  api.getCultures = vi.fn().mockResolvedValue([row]);
  api.getCultureOptions = vi.fn().mockResolvedValue({
    sources: detail.samples,
    media: [],
    mediaLinks: [],
    atmospheres: [],
    readings: [],
    quantities: [],
    extensionReasons: [],
  });
  api.cultureAction = vi
    .fn()
    .mockResolvedValue([{ ...row, outcome: "GROWTH" }]);
  api.getTimeline.mockResolvedValueOnce([]).mockResolvedValue([
    {
      id: "culture-outcome",
      activityType: "CULTURE_OUTCOME",
      note: "Recorded growth",
      occurredAt: "2026-01-01T12:00:00Z",
      performedByDisplay: "Technician",
    },
  ]);
  const changed = vi.fn();
  const navigate = vi.fn();
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseTestingWorkspace
        detail={detail}
        service={api}
        scanSearch="?section=setup&action=mark-positive"
        onCaseChanged={changed}
        onScopeChange={navigate}
      />
    </IntlProvider>,
  );
  const dialog = await screen.findByRole("dialog");
  expect(document.querySelector("#case-scope-CULTURE button")).toHaveAttribute(
    "aria-expanded",
    "true",
  );
  expect(within(dialog).getByLabelText("Outcome")).toHaveValue("GROWTH");
  fireEvent.click(
    within(dialog).getByRole("button", { name: "Save", exact: true }),
  );
  await waitFor(() =>
    expect(api.cultureAction).toHaveBeenCalledWith(
      "case-1",
      "culture-1",
      "outcome",
      expect.objectContaining({ outcome: "GROWTH" }),
    ),
  );
  expect(changed).toHaveBeenCalledTimes(1);
  expect(navigate).toHaveBeenCalledWith("CULTURE");
  await waitFor(() => expect(api.getTimeline).toHaveBeenCalledTimes(2));
  fireEvent.click(screen.getByRole("button", { name: "Case timeline" }));
  expect(await screen.findByText(/Recorded growth/)).toBeVisible();
});

test("reviewed AST entry remains read-only for a writer and validator", async () => {
  const api = service();
  api.getAstWorkspace = vi.fn().mockResolvedValue({
    canEnter: true,
    canValidate: true,
    standards: [],
    dst: { drugs: [] },
    isolates: [
      {
        id: "i1",
        label: "ISO-1",
        assignments: [],
        panels: [],
        runs: [],
        choices: [],
      },
    ],
  });
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseTestingWorkspace
        detail={detail}
        service={api}
        scanSearch="?section=ast&astView=reviewed"
      />
    </IntlProvider>,
  );
  expect(await screen.findByText(/ISO-1/)).toBeVisible();
  expect(
    screen.queryByRole("button", {
      name: messages["microbiology.m6.action.start"],
    }),
  ).not.toBeInTheDocument();
  expect(
    screen.queryByRole("button", {
      name: messages["microbiology.m6.action.assign"],
    }),
  ).not.toBeInTheDocument();
});

test("cancelling an AST run refreshes the case timeline", async () => {
  const api = service();
  const ast = {
    canEnter: true,
    canValidate: true,
    standards: [],
    dst: { classification: "NOT_APPLICABLE", drugs: [] },
    isolates: [
      {
        id: "i1",
        label: "ISO-1",
        assignments: [],
        panels: [],
        choices: [],
        runs: [
          {
            id: "run",
            status: "AWAITING_RESULTS",
            technique: "BROTH_MICRODILUTION",
            breakpointVersion: "2026",
            orderedAntibiotics: [],
            readings: [],
          },
        ],
      },
    ],
  };
  api.getAstWorkspace = vi.fn().mockResolvedValue(ast);
  api.astAction = vi.fn().mockResolvedValue(ast);
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseTestingWorkspace
        detail={detail}
        service={api}
        scanSearch="?section=ast"
      />
    </IntlProvider>,
  );
  fireEvent.click(
    await screen.findByRole("button", {
      name: messages["microbiology.m6.action.cancel"],
    }),
  );
  const modal = screen.getByRole("dialog");
  fireEvent.change(
    within(modal).getByLabelText(messages["microbiology.m6.reason"], {
      exact: false,
    }),
    { target: { value: "Started on the wrong isolate" } },
  );
  const fetched = api.getTimeline.mock.calls.length;
  fireEvent.click(
    within(modal).getByRole("button", {
      name: messages["microbiology.m6.action.cancel"],
    }),
  );
  await waitFor(() => expect(api.astAction).toHaveBeenCalledTimes(1));
  await waitFor(() =>
    expect(api.getTimeline.mock.calls.length).toBeGreaterThan(fetched),
  );
});

test("cancelling an amendment refreshes the case timeline", async () => {
  const api = service();
  api.getCaseAmendments = vi.fn().mockResolvedValue([]);
  api.getCaseReportVersions = vi.fn().mockResolvedValue([]);
  api.cancelCaseAmendment = vi.fn().mockResolvedValue({});
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseTestingWorkspace
        detail={{
          ...detail,
          canAmend: true,
          finalReleaseState: "AMENDMENT_IN_PROGRESS",
        }}
        service={api}
        scanSearch="?scope=AMENDMENT"
      />
    </IntlProvider>,
  );
  fireEvent.change(
    await screen.findByLabelText(
      messages["microbiology.amendment.cancelReason"],
    ),
    { target: { value: "Withdraw the correction" } },
  );
  const fetched = api.getTimeline.mock.calls.length;
  fireEvent.click(
    screen.getByRole("button", {
      name: new RegExp(messages["microbiology.amendment.cancel"]),
    }),
  );
  await waitFor(() => expect(api.cancelCaseAmendment).toHaveBeenCalledTimes(1));
  await waitFor(() =>
    expect(api.getTimeline.mock.calls.length).toBeGreaterThan(fetched),
  );
});

test("a locked case still lets results users log a critical call", async () => {
  const api = service();
  api.getCriticalCommunications = vi.fn().mockResolvedValue([]);
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseTestingWorkspace
        detail={{ ...detail, canWrite: false, canLogCritical: true }}
        service={api}
        scanSearch="?scope=CRITICAL"
      />
    </IntlProvider>,
  );
  expect(
    await screen.findByRole("button", { name: "Log communication" }),
  ).toBeInTheDocument();
});

test("offers the case's results as critical call targets by name", async () => {
  const api = service();
  api.getTests.mockResolvedValue([
    {
      ...assay,
      components: [
        {
          ...component("primary", "Two-component assay - MTB"),
          resultId: "result-1",
        },
        {
          ...component("rif", "Two-component assay - Rifampicin"),
          resultId: "result-2",
        },
      ],
    },
  ]);
  api.getCriticalCommunications = vi.fn().mockResolvedValue([]);
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseTestingWorkspace
        detail={detail}
        service={api}
        scanSearch="?scope=CRITICAL"
      />
    </IntlProvider>,
  );
  await screen.findByRole("option", { name: "Result" });
  fireEvent.change(screen.getByLabelText("Critical result target"), {
    target: { value: "RESULT" },
  });
  expect(
    screen.getByRole("option", { name: "Two-component assay - MTB" }),
  ).toHaveValue("result-1");
  expect(
    screen.getByRole("option", { name: "Two-component assay - Rifampicin" }),
  ).toHaveValue("result-2");
});

test("re-identifying from the Isolates section refreshes the case timeline", async () => {
  const api = service();
  const identified = {
    id: "i1",
    label: "ISO-1",
    cultureId: "r1",
    cultureLabel: "PLATE-1",
    significance: "UNKNOWN",
    status: "FINAL",
    organismId: "o1",
    method: "Biochemical identification",
    sourceSampleItemId: "sample-1",
    canIdentify: false,
    canReidentify: true,
    canAcknowledge: false,
    version: "v1",
    history: [],
  };
  const isolates = { isolates: [identified], referrals: [], referred: false };
  api.getIsolates = vi.fn().mockResolvedValue(isolates);
  api.getIsolateOptions = vi.fn().mockResolvedValue({
    methods: [{ id: "m1", value: "Biochemical identification" }],
    organisms: [{ id: "o1", value: "Escherichia coli" }],
    sampleTypes: [],
    sources: [{ id: "sample-1", value: "SOURCE-1", sampleTypeId: "type-1" }],
    tests: [],
    organizations: [],
    referralOrganizations: [],
    reasons: [],
  });
  api.getCultures = vi.fn().mockResolvedValue([]);
  api.isolateAction = vi.fn().mockResolvedValue(isolates);
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseTestingWorkspace
        detail={detail}
        service={api}
        scanSearch="?scope=ISOLATES"
      />
    </IntlProvider>,
  );
  fireEvent.click(
    await screen.findByRole("button", { name: "Reidentify", exact: true }),
  );
  const dialog = screen.getByRole("dialog");
  fireEvent.change(within(dialog).getByLabelText(/Re-identification reason/), {
    target: { value: "Corrected after confirmatory panel" },
  });
  const fetched = api.getTimeline.mock.calls.length;
  fireEvent.click(
    within(dialog).getByRole("button", { name: "Save", exact: true }),
  );
  await waitFor(() => expect(api.isolateAction).toHaveBeenCalledTimes(1));
  await waitFor(() =>
    expect(api.getTimeline.mock.calls.length).toBeGreaterThan(fetched),
  );
});

test("a critical call on the specimen targets the case's own specimen, not the first one listed", async () => {
  const api = service();
  api.getCriticalCommunications = vi.fn().mockResolvedValue([]);
  api.logCriticalCommunication = vi
    .fn()
    .mockResolvedValue({ id: "communication-1" });
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseTestingWorkspace
        detail={{
          ...detail,
          sampleItemId: "sample-2",
          samples: [
            detail.samples[0],
            { ...detail.samples[0], sampleItemId: "sample-2" },
          ],
        }}
        service={api}
        scanSearch="?scope=CRITICAL"
      />
    </IntlProvider>,
  );
  fireEvent.change(await screen.findByLabelText("Critical result target"), {
    target: { value: "SAMPLE_ITEM" },
  });
  fireEvent.change(screen.getByLabelText("Recipient"), {
    target: { value: "Provider" },
  });
  fireEvent.change(screen.getByLabelText("Call outcome"), {
    target: { value: "CONFIRMED" },
  });
  fireEvent.change(screen.getByLabelText("Message"), {
    target: { value: "Critical result called" },
  });
  fireEvent.click(screen.getByRole("button", { name: "Log communication" }));
  await waitFor(() =>
    expect(api.logCriticalCommunication).toHaveBeenCalledWith(
      "case-1",
      expect.objectContaining({
        targetType: "SAMPLE_ITEM",
        targetId: "sample-2",
      }),
    ),
  );
});

test("a result offered for a critical call names its specimen when the case has more than one", async () => {
  const api = service();
  api.getCriticalCommunications = vi.fn().mockResolvedValue([]);
  const placed = (analysisId, sampleItemId, resultId) => ({
    ...assay,
    analysisId,
    sampleItemId,
    components: [{ ...component("primary", "MTB"), analysisId, resultId }],
  });
  api.getTests.mockResolvedValue([
    placed("20", "sample-1", "result-1"),
    placed("21", "sample-2", "result-2"),
  ]);
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseTestingWorkspace
        detail={{
          ...detail,
          samples: [
            detail.samples[0],
            {
              ...detail.samples[0],
              sampleItemId: "sample-2",
              label: "Sputum sample 2",
            },
          ],
        }}
        service={api}
        scanSearch="?scope=CRITICAL"
      />
    </IntlProvider>,
  );
  await screen.findByRole("option", { name: "Result" });
  fireEvent.change(screen.getByLabelText("Critical result target"), {
    target: { value: "RESULT" },
  });
  expect(
    within(screen.getByLabelText("Target record"))
      .getAllByRole("option")
      .map((option) => option.textContent),
  ).toEqual(["MTB (Sputum sample 1)", "MTB (Sputum sample 2)"]);
});

test("consumes a critical communication target after saving and unlocks the next entry", async () => {
  const api = service();
  api.getCriticalCommunications = vi.fn().mockResolvedValue([]);
  api.logCriticalCommunication = vi
    .fn()
    .mockResolvedValue({ id: "communication-1" });
  const navigate = vi.fn();
  const view = (search) => (
    <IntlProvider locale="en" messages={messages}>
      <CaseTestingWorkspace
        detail={detail}
        service={api}
        scanSearch={search}
        onScopeChange={navigate}
      />
    </IntlProvider>
  );
  const { rerender } = render(
    view(
      "?scope=CRITICAL&action=log-critical&targetType=SAMPLE_ITEM&targetId=sample-1",
    ),
  );
  expect(await screen.findByLabelText("Critical result target")).toBeDisabled();
  fireEvent.change(screen.getByLabelText("Recipient"), {
    target: { value: "Provider" },
  });
  fireEvent.change(screen.getByLabelText("Call outcome"), {
    target: { value: "CONFIRMED" },
  });
  fireEvent.change(screen.getByLabelText("Message"), {
    target: { value: "Critical result called" },
  });
  fireEvent.click(screen.getByRole("button", { name: "Log communication" }));
  await waitFor(() => expect(navigate).toHaveBeenCalledWith("CRITICAL"));
  expect(api.logCriticalCommunication).toHaveBeenCalledWith(
    "case-1",
    expect.objectContaining({
      targetType: "SAMPLE_ITEM",
      targetId: "sample-1",
    }),
  );
  rerender(view("?scope=CRITICAL"));
  expect(await screen.findByLabelText("Critical result target")).toBeEnabled();
  expect(screen.getByLabelText("Critical result target")).toHaveValue("CASE");
});

test("a case bar jump scrolls to its section and focuses the heading on every jump", async () => {
  const scroll = vi.spyOn(Element.prototype, "scrollIntoView");
  const api = service();
  const view = (jump) => (
    <IntlProvider locale="en" messages={messages}>
      <CaseTestingWorkspace
        detail={detail}
        service={api}
        scanSearch="?scope=ADDITIONAL"
        jump={jump}
      />
    </IntlProvider>
  );
  const { rerender } = render(view({ scope: "ADDITIONAL" }));
  const heading = await screen.findByRole("button", {
    name: messages["microbiology.testing.additional"],
    expanded: true,
  });
  await waitFor(() => expect(heading).toHaveFocus());
  expect(scroll.mock.contexts.filter((el) => el === heading)).toHaveLength(1);
  heading.blur();
  rerender(view({ scope: "ADDITIONAL" }));
  await waitFor(() => expect(heading).toHaveFocus());
  expect(scroll.mock.contexts.filter((el) => el === heading)).toHaveLength(2);
  scroll.mockRestore();
});
test("a case bar jump reopens a section the user collapsed", async () => {
  const api = service();
  const view = (jump) => (
    <IntlProvider locale="en" messages={messages}>
      <CaseTestingWorkspace
        detail={detail}
        service={api}
        scanSearch="?scope=ADDITIONAL"
        jump={jump}
      />
    </IntlProvider>
  );
  const { rerender } = render(view(null));
  fireEvent.click(
    await screen.findByRole("button", {
      name: messages["microbiology.testing.additional"],
      expanded: true,
    }),
  );
  const heading = await screen.findByRole("button", {
    name: messages["microbiology.testing.additional"],
    expanded: false,
  });
  rerender(view({ scope: "ADDITIONAL" }));
  await waitFor(() => expect(heading).toHaveAttribute("aria-expanded", "true"));
  await waitFor(() => expect(heading).toHaveFocus());
});
test("a case bar jump to the timeline scrolls to and focuses its heading on every jump", async () => {
  const scroll = vi.spyOn(Element.prototype, "scrollIntoView");
  const api = service();
  const view = (jump) => (
    <IntlProvider locale="en" messages={messages}>
      <CaseTestingWorkspace
        detail={detail}
        service={api}
        scanSearch="?scope=HISTORY"
        jump={jump}
      />
    </IntlProvider>
  );
  const { rerender } = render(view({ scope: "HISTORY" }));
  const heading = await screen.findByRole("button", {
    name: messages["microbiology.case.timeline"],
    expanded: true,
  });
  await waitFor(() => expect(heading).toHaveFocus());
  expect(scroll.mock.contexts.filter((el) => el === heading)).toHaveLength(1);
  heading.blur();
  rerender(view({ scope: "HISTORY" }));
  await waitFor(() => expect(heading).toHaveFocus());
  expect(scroll.mock.contexts.filter((el) => el === heading)).toHaveLength(2);
  scroll.mockRestore();
});
test("pending AST links focus the requested isolate after loading and navigation", async () => {
  const api = service();
  api.getAstWorkspace = vi.fn().mockResolvedValue({
    canEnter: true,
    canValidate: true,
    standards: [],
    dst: { drugs: [] },
    isolates: ["i1", "i2"].map((id) => ({
      id,
      label: id,
      assignments: [],
      panels: [],
      runs: [],
      choices: [],
    })),
  });
  const view = (id) => (
    <IntlProvider locale="en" messages={messages}>
      <CaseTestingWorkspace
        detail={detail}
        service={api}
        scanSearch={`?section=ast&astIsolateId=${id}`}
      />
    </IntlProvider>
  );
  const { rerender } = render(view("i2"));
  const target = await screen.findByTestId("ast-isolate-i2");
  await waitFor(() => expect(target).toHaveFocus());
  expect(document.querySelector("#case-scope-AST button")).toHaveAttribute(
    "aria-expanded",
    "true",
  );
  expect(screen.getByTestId("ast-isolate-i1")).not.toHaveFocus();
  rerender(view("i1"));
  await waitFor(() =>
    expect(screen.getByTestId("ast-isolate-i1")).toHaveFocus(),
  );
});
test("keeps Save note disabled while the browser is offline", async () => {
  const onLine = vi
    .spyOn(window.navigator, "onLine", "get")
    .mockReturnValue(false);
  try {
    show(service());
    fireEvent.change(await screen.findByLabelText("New note"), {
      target: { value: "Follow up" },
    });
    expect(screen.getByRole("button", { name: "Save note" })).toBeDisabled();
  } finally {
    onLine.mockRestore();
  }
});
test("keeps the result editor's saves disabled while the browser is offline", async () => {
  const onLine = vi
    .spyOn(window.navigator, "onLine", "get")
    .mockReturnValue(false);
  try {
    show(service());
    await openEditor();
    enter("MTB", "12");
    expect(screen.getByRole("button", { name: "Save results" })).toBeDisabled();
    expect(
      screen.getByRole("button", { name: "Save provenance" }),
    ).toBeDisabled();
  } finally {
    onLine.mockRestore();
  }
});
test("keeps Validate disabled while the browser is offline", async () => {
  const onLine = vi
    .spyOn(window.navigator, "onLine", "get")
    .mockReturnValue(false);
  try {
    const api = service();
    api.getTests.mockResolvedValue([
      { ...assay, canValidate: true, status: "TechnicalAcceptance" },
    ]);
    render(
      <UserSessionDetailsContext.Provider
        value={{ userSessionDetails: { userId: "1" } }}
      >
        <IntlProvider locale="en" messages={messages}>
          <CaseTestingWorkspace detail={detail} service={api} />
        </IntlProvider>
      </UserSessionDetailsContext.Provider>,
    );
    expect(
      await screen.findByRole("button", { name: "Validate" }),
    ).toBeDisabled();
  } finally {
    onLine.mockRestore();
  }
});
test("says testing data could not be loaded and clears it after a later load", async () => {
  const api = service();
  api.getCriticalCommunications = vi.fn().mockResolvedValue([]);
  api.getNceCategories = vi.fn().mockResolvedValue([]);
  api.getNceReportingUnits = vi.fn().mockResolvedValue([]);
  api.getIsolates = vi
    .fn()
    .mockRejectedValueOnce(new Error("offline"))
    .mockResolvedValue({ isolates: [], referrals: [] });
  const workspaceAt = (search) => (
    <IntlProvider locale="en" messages={messages}>
      <CaseTestingWorkspace detail={detail} service={api} scanSearch={search} />
    </IntlProvider>
  );
  const { rerender } = render(workspaceAt("?section=critical-communication"));
  expect(
    await screen.findByText(messages["microbiology.case.loadError"]),
  ).toBeInTheDocument();
  expect(
    screen.queryByText(messages["microbiology.testing.saveError"]),
  ).toBeNull();
  rerender(workspaceAt("?section=nonconformance"));
  await waitFor(() => expect(api.getIsolates).toHaveBeenCalledTimes(2));
  await waitFor(() =>
    expect(
      screen.queryByText(messages["microbiology.case.loadError"]),
    ).toBeNull(),
  );
});
test("prints the date a test was performed in the site's date format", async () => {
  const api = service();
  api.getTests.mockResolvedValue([
    { ...assay, performedAt: "2026-10-05", performedByDisplay: "Tech" },
  ]);
  render(
    <ConfigurationContext.Provider
      value={{ configurationProperties: { DEFAULT_DATE_LOCALE: "fr-FR" } }}
    >
      <IntlProvider locale="en" messages={messages}>
        <CaseTestingWorkspace detail={detail} service={api} />
      </IntlProvider>
    </ConfigurationContext.Provider>,
  );
  expect(await screen.findByText("05/10/2026")).toBeInTheDocument();
});
test("a note sent with the result leaves the next case note internal", async () => {
  const api = service();
  api.addNote
    .mockResolvedValueOnce({ id: "n1" })
    .mockResolvedValueOnce({ id: "n2" });
  show(api);
  await screen.findByText("Two-component assay");
  const send = screen.getByLabelText("Send with Result");
  fireEvent.change(screen.getByLabelText("New note"), {
    target: { value: "Report this" },
  });
  fireEvent.click(send);
  fireEvent.click(screen.getByRole("button", { name: "Save note" }));
  await waitFor(() =>
    expect(screen.getByLabelText("New note")).toHaveValue(""),
  );
  expect(api.addNote).toHaveBeenLastCalledWith("case-1", "Report this", true);
  expect(send).not.toBeChecked();
  fireEvent.change(screen.getByLabelText("New note"), {
    target: { value: "Internal only" },
  });
  fireEvent.click(screen.getByRole("button", { name: "Save note" }));
  await waitFor(() =>
    expect(api.addNote).toHaveBeenLastCalledWith(
      "case-1",
      "Internal only",
      false,
    ),
  );
});
test("an external laboratory search asks for reference laboratories", async () => {
  show(service());
  await openEditor();
  fireEvent.click(screen.getByLabelText("Tested elsewhere"));
  fireEvent.change(
    screen.getByLabelText(messages["microbiology.testing.performerType"]),
    { target: { value: "lab" } },
  );
  fireEvent.change(screen.getByRole("combobox", { name: "Performed by" }), {
    target: { value: "Central" },
  });
  await waitFor(() =>
    expect(getFromOpenElisServer).toHaveBeenLastCalledWith(
      "/rest/organization/search?search=Central&type=referralLab",
      expect.any(Function),
    ),
  );
});
test("an attached note sent with the result shows in its dialog and leaves the next one internal", async () => {
  const api = service();
  api.addNote.mockImplementation((caseId, text, external, type, id) =>
    Promise.resolve({
      id: `note-${text}`,
      activityType: "MANUAL_NOTE",
      note: text,
      structuredData: external ? "SEND_RESULT" : null,
      targetType: type,
      targetId: id,
    }),
  );
  show(api);
  await screen.findByText("Two-component assay");
  fireEvent.click(screen.getByRole("button", { name: "Notes (0)" }));
  const dialog = screen.getByRole("dialog");
  const send = within(dialog).getByLabelText("Send with Result");
  fireEvent.change(within(dialog).getByLabelText("New note"), {
    target: { value: "Plate checked" },
  });
  fireEvent.click(send);
  fireEvent.click(within(dialog).getByRole("button", { name: "Save note" }));
  expect(await within(dialog).findByText("Plate checked")).toBeInTheDocument();
  expect(send).not.toBeChecked();
  fireEvent.change(within(dialog).getByLabelText("New note"), {
    target: { value: "Bench only" },
  });
  fireEvent.click(within(dialog).getByRole("button", { name: "Save note" }));
  expect(await within(dialog).findByText("Bench only")).toBeInTheDocument();
  expect(api.addNote.mock.calls.map((call) => call[2])).toEqual([true, false]);
});
