import React from "react";
import { act, fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { vi } from "vitest";
import "@testing-library/jest-dom";
import messages from "../../../languages/en.json";
import {
  getAnalyzerTypeDraft,
  getAnalyzerTypeTemplate,
  updateAnalyzerTypeDraft,
  getAnalyzerTypeControlRecognition,
  updateAnalyzerTypeControlRecognition,
  publishAnalyzerTypeDraft,
} from "../../../services/analyzerService";
import { MemoryRouter, Route, useLocation } from "react-router-dom";
import AnalyzerTypeDraftPage from "./AnalyzerTypeDraftPage";
import newFileProfile from "./__fixtures__/new-file-profile.json";
import ProfileDraftEditor from "./ProfileDraftEditor";
import fileProfile from "../../../../../tools/openelis-analyzer-bridge/contracts/analyzer/v1/fixtures/analyzer-profile-file.json";
import astmProfile from "../../../../../tools/openelis-analyzer-bridge/contracts/analyzer/v1/fixtures/analyzer-profile-astm.json";

vi.mock("../../../services/analyzerService", () => ({
  publishAnalyzerTypeDraft: vi.fn(),
  getAnalyzerTypeDraft: vi.fn(),
  getAnalyzerTypeTemplate: vi.fn(),
  updateAnalyzerTypeDraft: vi.fn(),
  getAnalyzerTypeControlRecognition: vi.fn(),
  updateAnalyzerTypeControlRecognition: vi.fn(),
}));
const clone = (value) => JSON.parse(JSON.stringify(value));
const compactAstmProfile = () => {
  const profile = clone(astmProfile);
  profile.default_test_mappings = [
    {
      ...profile.default_test_mappings[0],
      values: profile.default_test_mappings[0].values.slice(0, 1),
    },
  ];
  return profile;
};
let stored;
const recognition = () => ({
  draftId: stored.draftId,
  validationIssues: stored.validationIssues,
  recognition: {
    mode: "RULES",
    affirmedNoControlResults: false,
    conditions: [
      {
        key: "control",
        kind: "SPECIMEN_ID_STARTS_WITH",
        value: "QC-",
        editable: true,
      },
    ],
    availableSources: [],
  },
});
const mount = (profile = fileProfile) => {
  stored = {
    draftId: "draft-file",
    kind: "DUPLICATE",
    profile: clone(profile),
    validationIssues: [],
  };
  delete stored.profile.catalog;
  const onStateChange = vi.fn();
  const view = render(
    <IntlProvider locale="en" messages={messages}>
      <ProfileDraftEditor draft={clone(stored)} onStateChange={onStateChange} />
    </IntlProvider>,
  );
  return { ...view, onStateChange };
};
const replace = async (name, value) => {
  const input = screen.getByRole("textbox", { name });
  const user = userEvent.setup();
  await user.clear(input);
  await user.paste(value);
};
const changeText = (input, value) =>
  fireEvent.change(input, { target: { value } });
const save = async () =>
  userEvent.click(
    screen.getByRole("button", { name: "Save and validate settings" }),
  );

beforeEach(() => {
  vi.clearAllMocks();
  getAnalyzerTypeDraft.mockImplementation((id, callback) =>
    callback(clone(stored)),
  );
  getAnalyzerTypeTemplate.mockImplementation((protocol, callback) =>
    callback(clone(starterProfiles[protocol])),
  );
  updateAnalyzerTypeDraft.mockImplementation((id, profile, callback) => {
    stored = { ...stored, profile: clone(profile) };
    callback(clone(stored));
  });
  getAnalyzerTypeControlRecognition.mockImplementation((id, callback) =>
    callback(recognition()),
  );
});

const preservationCases = [
  [
    "FluoroCycler FILE",
    fileProfile,
    "Filename pattern",
    "*.{ods,ODS,xlsx,XLSX,xls,XLS,csv}",
    ["configDefaults", "filePattern"],
  ],
  [
    "GeneXpert ASTM",
    astmProfile,
    "Protocol version",
    "E-1394-97-site",
    ["protocol", "version"],
  ],
];

it.each(preservationCases)(
  "preserves the unabridged %s profile when editing one setting",
  async (_, original, label, value, path) => {
    const authored = clone(original);
    delete authored.catalog;
    const { onStateChange } = mount(authored);
    changeText(screen.getByLabelText(label), value);
    expect(onStateChange).toHaveBeenLastCalledWith(
      expect.objectContaining({ dirty: true, publishable: false }),
    );
    await save();
    const expected = clone(authored);
    expected[path[0]][path[1]] = value;
    expect(updateAnalyzerTypeDraft).toHaveBeenCalledWith(
      "draft-file",
      expected,
      expect.any(Function),
      null,
    );
    await screen.findByText("Settings saved");
    expect(onStateChange).toHaveBeenLastCalledWith(
      expect.objectContaining({ dirty: false, publishable: true }),
    );
  },
);

it.each(preservationCases)(
  "reopens the saved %s setting without losing its value",
  (_, original, label, value, path) => {
    const saved = clone(original);
    delete saved.catalog;
    saved[path[0]][path[1]] = value;
    mount(saved);
    expect(screen.getByLabelText(label)).toHaveValue(value);
  },
);

it("retains edits after a save failure and retries the same complete profile", async () => {
  const { onStateChange } = mount();
  updateAnalyzerTypeDraft.mockImplementationOnce((id, profile, callback) =>
    callback({ status: 503 }),
  );
  await replace("Filename pattern", "*.{ods,xlsx,xls}");
  await save();
  expect(await screen.findByText(/Could not save the draft/)).toBeVisible();
  expect(screen.getByRole("textbox", { name: "Filename pattern" })).toHaveValue(
    "*.{ods,xlsx,xls}",
  );
  expect(onStateChange).toHaveBeenLastCalledWith(
    expect.objectContaining({ publishable: false }),
  );
  await save();
  expect(updateAnalyzerTypeDraft).toHaveBeenCalledTimes(2);
  expect(updateAnalyzerTypeDraft.mock.calls[1][1]).toEqual(
    updateAnalyzerTypeDraft.mock.calls[0][1],
  );
  expect(await screen.findByText("Settings saved")).toBeVisible();
});

it("shows Bridge validation failures after saving and keeps publication blocked", async () => {
  const { onStateChange } = mount();
  updateAnalyzerTypeDraft.mockImplementation((id, profile, callback) => {
    stored = {
      ...stored,
      profile,
      validationIssues: ["Filename pattern does not match .xlsx"],
    };
    callback(clone(stored));
  });
  await replace("Filename pattern", "*.csv");
  await save();
  expect(updateAnalyzerTypeDraft).toHaveBeenCalledTimes(1);
  expect(
    await screen.findByText("Filename pattern does not match .xlsx"),
  ).toBeVisible();
  expect(onStateChange).toHaveBeenLastCalledWith(
    expect.objectContaining({ dirty: false, publishable: false }),
  );
});

it("does not overwrite a draft changed by another editor", async () => {
  const { onStateChange } = mount();
  await replace("Filename pattern", "*.csv");
  stored.profile.controlResultRecognition.rules["new-control"] = {
    ruleType: "SPECIMEN_ID_PREFIX",
    operand: "CONTROL-",
  };
  await save();
  expect(
    await screen.findByText(/The draft changed since it was opened/),
  ).toBeVisible();
  expect(updateAnalyzerTypeDraft).not.toHaveBeenCalled();
  expect(screen.getByRole("textbox", { name: "Filename pattern" })).toHaveValue(
    "*.csv",
  );
  expect(onStateChange).toHaveBeenLastCalledWith(
    expect.objectContaining({ publishable: false }),
  );
  await userEvent.click(
    screen.getByRole("button", {
      name: "Reload saved draft and discard local edits",
    }),
  );
  expect(screen.getByRole("textbox", { name: "Filename pattern" })).toHaveValue(
    fileProfile.configDefaults.filePattern,
  );
});

it("does not collapse duplicate file column names into a silently truncated mapping", async () => {
  mount();
  await userEvent.click(screen.getByRole("button", { name: "Add column" }));
  const rows = screen.getAllByRole("group", { name: /File column \d+/ });
  const added = within(rows[rows.length - 1]);
  await userEvent.type(
    added.getByRole("textbox", { name: "Column name in the file" }),
    "Sample ID",
  );
  await userEvent.selectOptions(
    added.getByLabelText("Meaning of the column"),
    "testCode",
  );
  expect(
    screen.getByText("Each column needs a unique name and a selected meaning."),
  ).toBeVisible();
  expect(
    screen.getByRole("button", { name: "Save and validate settings" }),
  ).toBeDisabled();
  expect(updateAnalyzerTypeDraft).not.toHaveBeenCalled();
});

it("reloads saved recognition before a subsequent full-profile edit", async () => {
  mount();
  updateAnalyzerTypeControlRecognition.mockImplementation(
    (id, update, callback) => {
      stored.profile.controlResultRecognition = {
        mode: "RULES",
        rules: {
          "new-prefix": { ruleType: "SPECIMEN_ID_PREFIX", operand: "CONTROL-" },
        },
      };
      callback(recognition());
    },
  );
  changeText(screen.getByLabelText("Sample ID prefix"), "CONTROL-");
  expect(screen.getByLabelText("Filename pattern")).toBeDisabled();
  await userEvent.click(
    screen.getByRole("button", { name: "Save control recognition" }),
  );
  await waitFor(() =>
    expect(screen.getByLabelText("Filename pattern")).toBeEnabled(),
  );
  changeText(screen.getByLabelText("Filename pattern"), "*.{ods,xlsx,xls}");
  await save();
  expect(
    updateAnalyzerTypeDraft.mock.calls[0][1].controlResultRecognition,
  ).toEqual({
    mode: "RULES",
    rules: {
      "new-prefix": { ruleType: "SPECIMEN_ID_PREFIX", operand: "CONTROL-" },
    },
  });
});

it("creates, saves, reopens, recognizes controls and explicitly publishes a new FILE profile", async () => {
  const empty = {
    $schema: newFileProfile.$schema,
    schemaVersion: "2.0",
    profileMeta: {
      id: "site.synthetic-file",
      displayName: "Synthetic CSV analyzer",
    },
  };
  stored = {
    draftId: "new-file",
    kind: "CREATE",
    profile: empty,
    validationIssues: ["Type settings are incomplete"],
  };
  getAnalyzerTypeControlRecognition.mockImplementation((id, callback) =>
    callback({
      draftId: id,
      validationIssues: stored.validationIssues,
      recognition: {
        mode: stored.profile.controlResultRecognition?.mode,
        conditions: stored.profile.controlResultRecognition
          ? [
              {
                key: "specimen-prefix",
                kind: "SPECIMEN_ID_STARTS_WITH",
                value: "QC-",
                editable: true,
              },
            ]
          : [],
        availableSources: [],
      },
    }),
  );
  updateAnalyzerTypeDraft.mockImplementation((id, profile, callback) => {
    stored = {
      ...stored,
      profile: clone(profile),
      validationIssues: ["Save control recognition before publishing."],
    };
    callback(clone(stored));
  });
  updateAnalyzerTypeControlRecognition.mockImplementation(
    (id, update, callback) => {
      expect(update).toEqual({
        mode: "RULES",
        affirmedNoControlResults: false,
        conditions: [
          {
            key: null,
            kind: "SPECIMEN_ID_STARTS_WITH",
            sourceKey: null,
            value: "QC-",
            controlLevel: null,
            controlType: null,
          },
        ],
      });
      stored.profile.controlResultRecognition = clone(
        newFileProfile.controlResultRecognition,
      );
      stored.validationIssues = [];
      getAnalyzerTypeControlRecognition(id, callback);
    },
  );
  publishAnalyzerTypeDraft.mockImplementation((id, callback) =>
    callback({
      profile: {
        ...clone(stored.profile),
        catalog: { revision: 1, source: "SITE", status: "ACTIVE" },
      },
    }),
  );
  // Where publishing the draft's page leads, and what it says it did.
  const Published = () => {
    const location = useLocation();
    return (
      <p data-testid="published">
        {`${location.pathname} ${location.state?.analyzerTypeNotice}`}
      </p>
    );
  };
  const editor = () => (
    <MemoryRouter
      initialEntries={[
        "/analyzers/types/drafts/new-file?returnTo=%2Fanalyzers%2Ftypes",
      ]}
    >
      <IntlProvider locale="en" messages={messages}>
        <Route path="/analyzers/types/drafts/:draftId">
          <AnalyzerTypeDraftPage />
        </Route>
        <Route path="/analyzers/types" exact>
          <Published />
        </Route>
      </IntlProvider>
    </MemoryRouter>
  );
  const view = render(editor());
  const choose = async (name, value) =>
    userEvent.selectOptions(screen.getByRole("combobox", { name }), value);
  changeText(screen.getByRole("textbox", { name: "Type version" }), "1.0");
  await choose("Evidence confidence", "LOW");
  await choose("Laboratory discipline", "MOLECULAR");
  await choose("Protocol", "FILE");
  await choose("Sends orders to the analyzer", "false");
  await choose("File format", "CSV");
  await choose("Default file format", "CSV");
  changeText(
    screen.getByRole("textbox", { name: "Filename pattern" }),
    "*.csv",
  );
  changeText(screen.getByRole("textbox", { name: "Column delimiter" }), ",");
  const extensions = within(
    screen.getByRole("group", { name: "Supported file extensions" }),
  );
  await userEvent.click(extensions.getByRole("button", { name: "Add value" }));
  changeText(extensions.getByRole("textbox"), ".csv");
  for (const [source, field] of Object.entries(newFileProfile.column_mapping)) {
    await userEvent.click(screen.getByRole("button", { name: "Add column" }));
    const rows = screen.getAllByRole("group", { name: /File column \d+/ });
    const row = within(rows[rows.length - 1]);
    changeText(
      row.getByRole("textbox", { name: "Column name in the file" }),
      source,
    );
    await userEvent.selectOptions(
      row.getByLabelText("Meaning of the column"),
      field,
    );
  }
  const preference = within(
    screen.getByRole("group", {
      name: "Result value preference (first available value wins)",
    }),
  );
  await userEvent.click(preference.getByRole("button", { name: "Add value" }));
  await userEvent.selectOptions(preference.getByRole("combobox"), "result");
  await userEvent.click(
    screen.getByRole("button", { name: "Add connection field" }),
  );
  const field = within(
    screen.getByRole("group", { name: "Connection field 1" }),
  );
  changeText(field.getByRole("textbox", { name: "Setting name" }), "directory");
  changeText(
    field.getByRole("textbox", { name: "Label translation key" }),
    "analyzer.connection.field.directory",
  );
  await userEvent.selectOptions(
    field.getByLabelText("Input type"),
    "FILE_PATH",
  );
  await userEvent.selectOptions(
    field.getByLabelText("Required during connection setup"),
    "true",
  );
  await userEvent.click(
    screen.getByRole("button", { name: "Add analyzer test" }),
  );
  const testRow = within(
    screen.getByRole("group", { name: "Analyzer test 1" }),
  );
  for (const [label, value] of [
    ["Analyzer test code", "TEST_VL"],
    ["Suggested test name", "Synthetic viral load"],
    ["LOINC code", "20447-9"],
    ["Reported units", "copies/mL"],
  ]) {
    changeText(testRow.getByRole("textbox", { name: label }), value);
  }
  await userEvent.selectOptions(
    testRow.getByRole("combobox", { name: "Reported value type" }),
    "quantitative",
  );
  expect(screen.getByRole("button", { name: "Publish type" })).toBeDisabled();
  await save();
  const settings = clone(newFileProfile);
  delete settings.controlResultRecognition;
  expect(updateAnalyzerTypeDraft).toHaveBeenCalledWith(
    "new-file",
    settings,
    expect.any(Function),
    null,
  );
  expect(
    await screen.findByText("Save control recognition before publishing."),
  ).toBeVisible();
  expect(
    screen.getAllByText("Save control recognition before publishing."),
  ).toHaveLength(1);
  expect(publishAnalyzerTypeDraft).not.toHaveBeenCalled();
  view.unmount();
  render(editor());
  expect(screen.getByRole("textbox", { name: "Filename pattern" })).toHaveValue(
    "*.csv",
  );
  expect(
    screen.getAllByRole("group", { name: /File column \d+/ }),
  ).toHaveLength(4);
  await userEvent.click(
    screen.getByRole("radio", {
      name: messages["analyzerType.recognition.mode.rules"],
    }),
  );
  await userEvent.selectOptions(
    screen.getByLabelText(
      messages["analyzerType.recognition.condition.select"],
    ),
    "SPECIMEN_ID_STARTS_WITH|",
  );
  await userEvent.click(
    screen.getByRole("button", {
      name: messages["analyzerType.recognition.condition.add"],
    }),
  );
  changeText(screen.getByRole("textbox", { name: "Sample ID prefix" }), "QC-");
  expect(
    screen.queryByText("Save control recognition before publishing."),
  ).toBeNull();
  await userEvent.click(
    screen.getByRole("button", { name: "Save control recognition" }),
  );
  expect(stored.profile).toEqual(newFileProfile);
  expect(
    screen.queryByText("Save control recognition before publishing."),
  ).toBeNull();
  const publish = screen.getByRole("button", { name: "Publish type" });
  await waitFor(() => expect(publish).toBeEnabled());
  await userEvent.click(publish);
  expect(publishAnalyzerTypeDraft).toHaveBeenCalledExactlyOnceWith(
    "new-file",
    expect.any(Function),
    null,
  );
  expect(await screen.findByTestId("published")).toHaveTextContent(
    "/analyzers/types create",
  );
}, 15000);

it("edits test definitions without losing aliases, named results or unrelated profile behavior", async () => {
  const authored = compactAstmProfile();
  delete authored.catalog;
  authored.default_test_mappings[0].aliases = ["MTB", "MTB_ALT"];
  mount(authored);
  const row = within(screen.getByRole("group", { name: "Analyzer test 1" }));
  const name = row.getByRole("textbox", { name: "Suggested test name" });
  changeText(name, "Site tuberculosis assay");
  expect(
    row.queryByRole("textbox", { name: "Suggested specimen type" }),
  ).not.toBeInTheDocument();
  const namedValues = within(
    row.getByRole("group", { name: "Result values reported by this test" }),
  );
  await userEvent.click(namedValues.getByRole("button", { name: "Add value" }));
  const inputs = namedValues.getAllByRole("textbox");
  changeText(inputs[inputs.length - 1], "SITE REVIEW REQUIRED");
  expect(
    row.queryByRole("textbox", {
      name: "Suggested clinical answer for SITE REVIEW REQUIRED",
    }),
  ).not.toBeInTheDocument();
  await save();
  const expected = clone(authored);
  expected.default_test_mappings[0].test_name_hint = "Site tuberculosis assay";
  expected.default_test_mappings[0].values.push("SITE REVIEW REQUIRED");
  expect(updateAnalyzerTypeDraft).toHaveBeenCalledWith(
    "draft-file",
    expected,
    expect.any(Function),
    null,
  );
});

it("authors typed choices and visibility without changing other profile content", async () => {
  mount(compactAstmProfile());
  const original = clone(stored.profile);
  const transportIndex = original.connectionFields.findIndex(
    (field) => field.key === "transport",
  );
  const group = within(
    screen.getByRole("group", {
      name: `Connection field ${transportIndex + 1}`,
    }),
  );
  await userEvent.click(group.getByRole("button", { name: "Add choice" }));
  const choice = within(group.getByRole("group", { name: "Choice 3" }));
  await userEvent.type(
    choice.getByLabelText("Label translation key"),
    "analyzer.connection.transport.TCP/IP",
  );
  await userEvent.selectOptions(choice.getByLabelText("Value type"), "number");
  await userEvent.clear(choice.getByLabelText("Choice value"));
  await userEvent.type(choice.getByLabelText("Choice value"), "7");
  const roleIndex = original.connectionFields.findIndex(
    (field) => field.key === "connectionRole",
  );
  const role = within(
    screen.getByRole("group", { name: `Connection field ${roleIndex + 1}` }),
  );
  await userEvent.selectOptions(role.getByLabelText("Comparison"), "EQUALS");
  await userEvent.selectOptions(
    within(
      role.getByRole("group", { name: "Show this connection field when" }),
    ).getByLabelText("Value type"),
    "number",
  );
  await userEvent.clear(role.getByLabelText("Comparison value"));
  await userEvent.type(role.getByLabelText("Comparison value"), "7");
  await save();
  original.connectionFields[transportIndex].choices.push({
    value: 7,
    labelKey: "analyzer.connection.transport.TCP/IP",
  });
  original.connectionFields[roleIndex].visibleWhen = {
    fieldKey: "transport",
    operator: "EQUALS",
    value: 7,
  };
  expect(updateAnalyzerTypeDraft).toHaveBeenLastCalledWith(
    "draft-file",
    original,
    expect.any(Function),
    null,
  );
  expect(
    within(group.getByRole("group", { name: "Choice 3" })).getByLabelText(
      "Choice value",
    ),
  ).toHaveValue("7");
}, 15000);

it("keeps invalid typed input visible and blocks saving instead of discarding it", async () => {
  const { onStateChange } = mount(astmProfile);
  const original = clone(stored.profile);
  const index = original.connectionFields.findIndex(
    (field) => field.key === "connectionRole",
  );
  const role = within(
    screen.getByRole("group", { name: `Connection field ${index + 1}` }),
  );
  await userEvent.selectOptions(
    within(
      role.getByRole("group", { name: "Show this connection field when" }),
    ).getByLabelText("Value type"),
    "array",
  );
  const value = role.getByLabelText("Comparison value");
  await userEvent.clear(value);
  await userEvent.type(value, "[[");
  expect(value).toHaveValue("[");
  expect(
    screen.getByRole("button", { name: "Save and validate settings" }),
  ).toBeDisabled();
  expect(onStateChange).toHaveBeenLastCalledWith(
    expect.objectContaining({ dirty: true, publishable: false }),
  );
  expect(updateAnalyzerTypeDraft).not.toHaveBeenCalled();
  await userEvent.clear(value);
  await userEvent.type(value, '[["TCP/IP","RS-232"]');
  await userEvent.selectOptions(role.getByLabelText("Comparison"), "IN");
  await save();
  original.connectionFields[index].visibleWhen = {
    fieldKey: "transport",
    operator: "IN",
    value: ["TCP/IP", "RS-232"],
  };
  expect(stored.profile).toEqual(original);
});

it("removes visibility conditions explicitly without changing profile defaults", async () => {
  mount(astmProfile);
  const original = clone(stored.profile);
  const index = original.connectionFields.findIndex(
    (field) => field.key === "connectionRole",
  );
  const role = within(
    screen.getByRole("group", { name: `Connection field ${index + 1}` }),
  );
  await userEvent.click(
    role.getByRole("button", { name: "Remove visibility condition" }),
  );
  await save();
  delete original.connectionFields[index].visibleWhen;
  expect(stored.profile).toEqual(original);
});

it("creates a connection choice list and a Boolean visibility condition for a FILE profile", async () => {
  mount(newFileProfile);
  const original = clone(stored.profile);
  await userEvent.click(
    screen.getByRole("button", { name: "Add connection field" }),
  );
  const added = within(
    screen.getByRole("group", { name: "Connection field 2" }),
  );
  await userEvent.type(added.getByLabelText("Setting name"), "enabled");
  await userEvent.type(
    added.getByLabelText("Label translation key"),
    "analyzer.connection.field.enabled",
  );
  await userEvent.selectOptions(added.getByLabelText("Input type"), "SELECT");
  await userEvent.selectOptions(
    added.getByLabelText("Required during connection setup"),
    "false",
  );
  await userEvent.click(added.getByRole("button", { name: "Add choice" }));
  const choice = within(added.getByRole("group", { name: "Choice 1" }));
  await userEvent.type(
    choice.getByLabelText("Label translation key"),
    "label.no",
  );
  await userEvent.selectOptions(choice.getByLabelText("Value type"), "boolean");
  const directory = within(
    screen.getByRole("group", { name: "Connection field 1" }),
  );
  await userEvent.click(
    directory.getByRole("button", { name: "Add visibility condition" }),
  );
  await userEvent.selectOptions(
    directory.getByLabelText("Controlling setting"),
    "enabled",
  );
  await userEvent.selectOptions(
    directory.getByLabelText("Comparison"),
    "EQUALS",
  );
  await userEvent.selectOptions(
    directory.getByLabelText("Value type"),
    "boolean",
  );
  await save();
  original.connectionFields.push({
    key: "enabled",
    labelKey: "analyzer.connection.field.enabled",
    inputKind: "SELECT",
    required: false,
    choices: [{ value: false, labelKey: "label.no" }],
  });
  original.connectionFields[0].visibleWhen = {
    fieldKey: "enabled",
    operator: "EQUALS",
    value: false,
  };
  expect(stored.profile).toEqual(original);
});

it("clears local validation when an invalid visibility condition is explicitly removed", async () => {
  mount(astmProfile);
  const original = clone(stored.profile);
  const index = original.connectionFields.findIndex(
    (field) => field.key === "connectionRole",
  );
  const role = within(
    screen.getByRole("group", { name: `Connection field ${index + 1}` }),
  );
  const visibility = within(
    role.getByRole("group", { name: "Show this connection field when" }),
  );
  await userEvent.selectOptions(
    visibility.getByLabelText("Value type"),
    "number",
  );
  await userEvent.clear(visibility.getByLabelText("Comparison value"));
  await userEvent.type(
    visibility.getByLabelText("Comparison value"),
    "invalid",
  );
  expect(
    screen.getByRole("button", { name: "Save and validate settings" }),
  ).toBeDisabled();
  await userEvent.click(
    role.getByRole("button", { name: "Remove visibility condition" }),
  );
  await save();
  delete original.connectionFields[index].visibleWhen;
  expect(stored.profile).toEqual(original);
});

it.each(["ASTM", "HL7"])(
  "creates %s communication settings from an empty draft without inventing a port",
  async (protocol) => {
    mount({
      $schema: newFileProfile.$schema,
      schemaVersion: "2.0",
      profileMeta: {
        id: "site.synthetic-socket",
        displayName: "Synthetic socket analyzer",
      },
    });
    const choose = async (name, value) =>
      userEvent.selectOptions(screen.getByLabelText(name), value);
    await replace("Type version", "1.0");
    await choose("Evidence confidence", "LOW");
    await choose("Laboratory discipline", "MOLECULAR");
    await choose("Protocol", protocol);
    await choose("Sends orders to the analyzer", "false");
    await replace("Manufacturer", "Synthetic manufacturer");
    await replace("Analyzer identifier pattern", "^SYNTHETIC$");
    await replace(
      "Protocol version",
      protocol === "ASTM" ? "LIS02-A2" : "2.5.1",
    );
    if (protocol === "ASTM") {
      await choose("ASTM framing version", "LIS01_A");
      await choose("Result records to parse", "ALL");
    }
    await userEvent.click(screen.getByLabelText("Support TCP/IP"));
    await choose("Who starts communication", "ANALYZER_INITIATED");
    await choose(
      "Allows the laboratory system to start communication",
      "false",
    );
    await choose("Default connection role", "SERVER");
    await choose("Default transport", "TCP/IP");
    await userEvent.click(
      screen.getByRole("button", { name: "Add connection field" }),
    );
    const field = within(
      screen.getByRole("group", { name: "Connection field 1" }),
    );
    await userEvent.type(field.getByLabelText("Setting name"), "host");
    await userEvent.type(
      field.getByLabelText("Label translation key"),
      "analyzer.connection.field.host",
    );
    await userEvent.selectOptions(field.getByLabelText("Input type"), "TEXT");
    await userEvent.selectOptions(
      field.getByLabelText("Required during connection setup"),
      "false",
    );
    await save();
    expect(stored.profile).toEqual({
      $schema: newFileProfile.$schema,
      schemaVersion: "2.0",
      profileMeta: {
        id: "site.synthetic-socket",
        displayName: "Synthetic socket analyzer",
        version: "1.0",
        confidence: "LOW",
      },
      manufacturer: "Synthetic manufacturer",
      category: "MOLECULAR",
      identifier_pattern: "^SYNTHETIC$",
      protocol:
        protocol === "ASTM"
          ? { name: "ASTM", version: "LIS02-A2", lowerLayerVersion: "LIS01_A" }
          : { name: "HL7", version: "2.5.1" },
      capabilities: {
        outboundOrders: false,
      },
      transport: ["TCP/IP"],
      transport_config: { "TCP/IP": {} },
      communication: {
        mode: "ANALYZER_INITIATED",
        supports_lis_initiated: false,
      },
      configDefaults: {
        connectionRole: "SERVER",
        transport: "TCP/IP",
        extractionOverrides:
          starterProfiles[protocol].configDefaults.extractionOverrides,
      },
      connectionFields: [
        {
          key: "host",
          labelKey: "analyzer.connection.field.host",
          inputKind: "TEXT",
          required: false,
          choices: [],
        },
      ],
      default_test_mappings: [],
    });
    expect(stored.profile.configDefaults).not.toHaveProperty("port");
    expect(stored.profile.transport_config["TCP/IP"]).not.toHaveProperty(
      "default_port",
    );
  },
);

it("edits serial settings and transport ports while retaining the complete existing profile", async () => {
  mount(astmProfile);
  const expected = clone(stored.profile);
  await userEvent.clear(
    screen.getByLabelText("Serial read timeout (milliseconds)"),
  );
  await userEvent.type(
    screen.getByLabelText("Serial read timeout (milliseconds)"),
    "1500",
  );
  await userEvent.selectOptions(screen.getByLabelText("Enable RTS"), "false");
  const tcp = within(screen.getByRole("group", { name: "TCP/IP settings" }));
  await userEvent.type(
    tcp.getByLabelText("Default outbound port (optional)"),
    "6001",
  );
  await userEvent.click(screen.getByLabelText("Support RS-232"));
  await userEvent.click(screen.getByLabelText("Support RS-232"));
  expect(
    screen.getByLabelText("Serial read timeout (milliseconds)"),
  ).toHaveValue(1500);
  await save();
  expected.transport = expected.transport
    .filter((value) => value !== "RS-232")
    .concat("RS-232");
  expected.transport_config["RS-232"].read_timeout_ms = 1500;
  expected.transport_config["RS-232"].rts_enabled = false;
  expected.transport_config["TCP/IP"].default_port = 6001;
  expect(stored.profile).toEqual(expected);
});

it("requires confirmation before clearing settings when changing an unsaved protocol", async () => {
  mount({
    $schema: newFileProfile.$schema,
    schemaVersion: "2.0",
    profileMeta: { id: "site.switch", displayName: "Synthetic switch" },
  });
  await userEvent.selectOptions(screen.getByLabelText("Protocol"), "FILE");
  await userEvent.selectOptions(screen.getByLabelText("File format"), "CSV");
  await replace("Filename pattern", "*.csv");
  await userEvent.selectOptions(screen.getByLabelText("Protocol"), "ASTM");
  expect(
    screen.getByRole("button", { name: "Save and validate settings" }),
  ).toBeDisabled();
  expect(screen.getByLabelText("Filename pattern")).toHaveValue("*.csv");
  await userEvent.click(
    screen.getByRole("button", { name: "Keep the current protocol" }),
  );
  expect(screen.getByLabelText("Protocol")).toHaveValue("FILE");
  await userEvent.selectOptions(screen.getByLabelText("Protocol"), "ASTM");
  await userEvent.click(
    screen.getByRole("button", {
      name: /Switch protocol and clear its settings/,
    }),
  );
  expect(screen.queryByLabelText("Filename pattern")).not.toBeInTheDocument();
  expect(screen.getByLabelText("Protocol")).toHaveValue("ASTM");
  await save();
  expect(stored.profile.protocol).toEqual({ name: "ASTM" });
  expect(stored.profile.configDefaults).toEqual({
    extractionOverrides:
      starterProfiles.ASTM.configDefaults.extractionOverrides,
  });
  expect(stored.profile.profileMeta.displayName).toBe("Synthetic switch");
  expect(screen.getByLabelText("Protocol")).toBeDisabled();
});

const starterProfiles = {
  ASTM: {
    protocol: { name: "ASTM" },
    identifier_pattern: "SENDER-NAME|MODEL",
    configDefaults: {
      connectionRole: "CLIENT",
      extractionOverrides: {
        resultRecordSelection: { mode: "ALL" },
        resultParts: {
          testCode: "R.3.4",
          call: "R.4",
          number: "R.4",
          unit: "R.5",
        },
      },
    },
  },
  HL7: {
    protocol: { name: "HL7" },
    configDefaults: {
      extractionOverrides: {
        resultRecordSelection: { mode: "ALL" },
        resultParts: { testCode: "OBX.3.1", value: "OBX.5", unit: "OBX.6.1" },
      },
    },
  },
};

describe("where each part of a result sits", () => {
  const emptyDraft = {
    $schema: newFileProfile.$schema,
    schemaVersion: "2.0",
    profileMeta: { id: "site.new-socket", displayName: "New socket analyzer" },
  };
  const parts = () =>
    within(
      screen.getByRole("group", { name: "Where each part of a result sits" }),
    );
  const part = (name) => parts().getByRole("textbox", { name });
  const move = async (name, value) => {
    const user = userEvent.setup();
    await user.clear(part(name));
    await user.paste(value);
  };

  it("starts a new ASTM type from the Bridge's starter profile and takes nothing else from it", async () => {
    mount(emptyDraft);

    await userEvent.selectOptions(screen.getByLabelText("Protocol"), "ASTM");

    expect(getAnalyzerTypeTemplate).toHaveBeenCalledWith(
      "ASTM",
      expect.any(Function),
      null,
    );
    expect(part("Test code")).toHaveValue("R.3.4");
    expect(part("Answer")).toHaveValue("R.4");
    expect(part("Number")).toHaveValue("R.4");
    expect(part("Unit")).toHaveValue("R.5");
    expect(part("Reference range")).toHaveValue("");
    await save();
    expect(stored.profile.configDefaults).toEqual({
      extractionOverrides:
        starterProfiles.ASTM.configDefaults.extractionOverrides,
    });
    expect(stored.profile.identifier_pattern).toBeUndefined();
  });

  it("lets the author move a part and leave one out", async () => {
    mount(emptyDraft);
    await userEvent.selectOptions(screen.getByLabelText("Protocol"), "HL7");

    await move("Unit", "OBX.6");
    await userEvent.clear(part("Value"));
    await move("Reference range", "OBX.7");
    await save();

    expect(
      stored.profile.configDefaults.extractionOverrides.resultParts,
    ).toEqual({ testCode: "OBX.3.1", unit: "OBX.6", range: "OBX.7" });
  });

  it("lets an ASTM author name the order field that carries the specimen ID", async () => {
    mount(emptyDraft);
    await userEvent.selectOptions(screen.getByLabelText("Protocol"), "ASTM");

    expect(part("Specimen ID")).toHaveValue("");
    expect(
      parts().getByText(
        "Left empty, the specimen ID is read from O.3. Name another order field, such as O.4.3, if the instrument puts it there.",
      ),
    ).toBeInTheDocument();
    await move("Specimen ID", "O.4.3");
    await save();

    expect(
      stored.profile.configDefaults.extractionOverrides.resultParts,
    ).toEqual({
      ...starterProfiles.ASTM.configDefaults.extractionOverrides.resultParts,
      specimenId: "O.4.3",
    });
  });

  it("offers no specimen ID part for an HL7 type, whose message names its specimen elsewhere", async () => {
    mount(emptyDraft);
    await userEvent.selectOptions(screen.getByLabelText("Protocol"), "HL7");

    expect(part("Test code")).toHaveValue("OBX.3.1");
    expect(
      parts().queryByRole("textbox", { name: "Specimen ID" }),
    ).not.toBeInTheDocument();
  });

  it("shows the parts of a type that already has them without asking the Bridge again", () => {
    mount(astmProfile);

    expect(getAnalyzerTypeTemplate).not.toHaveBeenCalled();
    expect(part("Test code")).toHaveValue(
      astmProfile.configDefaults.extractionOverrides.resultParts.testCode,
    );
  });

  it("offers no result parts for a file type", () => {
    mount(newFileProfile);

    expect(
      screen.queryByRole("group", { name: "Where each part of a result sits" }),
    ).not.toBeInTheDocument();
  });

  it("holds the form until the starter profile has arrived", async () => {
    let deliver;
    getAnalyzerTypeTemplate.mockImplementation((protocol, callback) => {
      deliver = () => callback(clone(starterProfiles[protocol]));
    });
    mount(emptyDraft);

    await userEvent.selectOptions(screen.getByLabelText("Protocol"), "ASTM");

    expect(part("Test code")).toBeDisabled();
    act(() => deliver());
    expect(part("Test code")).toBeEnabled();
    expect(part("Test code")).toHaveValue("R.3.4");
  });

  it("says so when the starter profile cannot be read", async () => {
    getAnalyzerTypeTemplate.mockImplementation((protocol, callback) =>
      callback(undefined),
    );
    mount(emptyDraft);

    await userEvent.selectOptions(screen.getByLabelText("Protocol"), "ASTM");

    expect(
      screen.getByText(
        "The Bridge's starter profile for this protocol could not be read. Enter where each part of a result sits.",
      ),
    ).toBeInTheDocument();
  });
});

describe("settings the Bridge does not act on", () => {
  it.each([
    ["a file profile", newFileProfile],
    ["a socket profile", astmProfile],
  ])("are not offered for %s", (_name, draftProfile) => {
    mount(draftProfile);

    for (const name of [
      "Receives analyzer results",
      "Supports a connection test",
      "First row contains column names",
      "Text encoding",
      "Sheet number (starting at zero)",
      "Analyzer name in messages",
      "Sending application pattern",
      "Result grouping",
      "Result grouping window in seconds",
    ])
      expect(screen.queryByLabelText(name)).not.toBeInTheDocument();
    expect(
      screen.getByLabelText("Sends orders to the analyzer"),
    ).toBeInTheDocument();
  });
});

describe("keyboard use of the file column rows", () => {
  const columnRows = () =>
    screen.getAllByRole("group", { name: /File column \d+/ });
  const nameInput = (row) =>
    within(row).getByRole("textbox", { name: "Column name in the file" });

  it("moves focus to the name field of a column that was just added", async () => {
    mount();
    await userEvent.click(screen.getByRole("button", { name: "Add column" }));
    const rows = columnRows();
    expect(nameInput(rows[rows.length - 1])).toHaveFocus();
  });

  it("keeps focus in the column list when a column is removed", async () => {
    mount();
    const before = columnRows().length;
    const second = columnRows()[1];
    await userEvent.click(
      within(second).getByRole("button", { name: "Remove column" }),
    );
    expect(columnRows()).toHaveLength(before - 1);
    // the row that took the removed row's place receives focus
    expect(nameInput(columnRows()[1])).toHaveFocus();
  });

  it("moves focus to Add column when the last remaining column is removed", async () => {
    mount();
    while (columnRows().length > 1) {
      await userEvent.click(
        within(columnRows()[0]).getByRole("button", { name: "Remove column" }),
      );
    }
    await userEvent.click(
      within(columnRows()[0]).getByRole("button", { name: "Remove column" }),
    );
    expect(screen.getByRole("button", { name: "Add column" })).toHaveFocus();
  });

  it("marks a repeated column name as invalid on the field itself", async () => {
    mount();
    await userEvent.click(screen.getByRole("button", { name: "Add column" }));
    const rows = columnRows();
    const added = nameInput(rows[rows.length - 1]);
    await userEvent.type(added, "Sample ID");
    expect(added).toBeInvalid();
    expect(added).toHaveAccessibleDescription(
      "This column name is already used.",
    );
    // the first occurrence is not the one at fault
    expect(nameInput(rows[0])).toBeValid();
    await userEvent.clear(added);
    await userEvent.type(added, "Another column");
    expect(added).toBeValid();
  });
});

describe("keyboard use of the connection field rows", () => {
  const fieldRows = () =>
    screen.getAllByRole("group", { name: /Connection field \d+/ });
  const settingName = (row) =>
    within(row).getByRole("textbox", { name: "Setting name" });
  const choiceRows = (row) =>
    within(row).getAllByRole("group", { name: /Choice \d+/ });
  const choiceLabel = (choice) =>
    within(choice).getByRole("textbox", { name: "Label translation key" });
  const addField = () =>
    screen.getByRole("button", { name: "Add connection field" });
  const removeField = (row) =>
    within(row).getByRole("button", { name: "Remove connection field" });
  const astmFields = astmProfile.connectionFields.map((field) => field.key);

  it("moves focus to the setting name of a connection field that was just added", async () => {
    mount();
    await userEvent.click(addField());
    const rows = fieldRows();
    expect(settingName(rows[rows.length - 1])).toHaveFocus();
  });

  it("keeps focus in the connection fields when one in the middle is removed", async () => {
    mount(astmProfile);
    await userEvent.click(removeField(fieldRows()[1]));
    expect(fieldRows()).toHaveLength(astmFields.length - 1);
    // the field that took the removed one's place receives focus
    expect(settingName(fieldRows()[1])).toHaveFocus();
    expect(settingName(fieldRows()[1])).toHaveValue(astmFields[2]);
  });

  it("moves focus to the previous connection field when the last one is removed", async () => {
    mount(astmProfile);
    const rows = fieldRows();
    await userEvent.click(removeField(rows[rows.length - 1]));
    const left = fieldRows();
    expect(settingName(left[left.length - 1])).toHaveFocus();
    expect(settingName(left[left.length - 1])).toHaveValue(
      astmFields[astmFields.length - 2],
    );
  });

  it("moves focus to Add connection field when the only connection field is removed", async () => {
    mount();
    while (fieldRows().length > 1) {
      await userEvent.click(removeField(fieldRows()[0]));
    }
    await userEvent.click(removeField(fieldRows()[0]));
    expect(addField()).toHaveFocus();
  });

  describe("choices", () => {
    const withChoices = (...labels) => {
      const profile = clone(fileProfile);
      Object.assign(profile.connectionFields[0], {
        inputKind: "SELECT",
        choices: labels.map((labelKey) => ({ value: labelKey, labelKey })),
      });
      return profile;
    };
    const addChoice = () =>
      within(fieldRows()[0]).getByRole("button", { name: "Add choice" });
    const removeChoice = (choice) =>
      within(choice).getByRole("button", { name: "Remove choice" });

    it("moves focus to the label of a choice that was just added", async () => {
      mount(withChoices("first"));
      await userEvent.click(addChoice());
      const choices = choiceRows(fieldRows()[0]);
      expect(choices).toHaveLength(2);
      expect(choiceLabel(choices[1])).toHaveFocus();
    });

    it("keeps focus in the choices when the first of two is removed", async () => {
      mount(withChoices("first", "second"));
      await userEvent.click(removeChoice(choiceRows(fieldRows()[0])[0]));
      const choices = choiceRows(fieldRows()[0]);
      expect(choices).toHaveLength(1);
      expect(choiceLabel(choices[0])).toHaveFocus();
      expect(choiceLabel(choices[0])).toHaveValue("second");
    });

    it("moves focus to the previous choice when the last one is removed", async () => {
      mount(withChoices("first", "second"));
      await userEvent.click(removeChoice(choiceRows(fieldRows()[0])[1]));
      const left = choiceRows(fieldRows()[0]);
      expect(left).toHaveLength(1);
      expect(choiceLabel(left[0])).toHaveFocus();
      expect(choiceLabel(left[0])).toHaveValue("first");
    });

    it("moves focus to Add choice when the only choice is removed", async () => {
      mount(withChoices("first"));
      await userEvent.click(removeChoice(choiceRows(fieldRows()[0])[0]));
      expect(addChoice()).toHaveFocus();
    });
  });

  describe("visibility condition", () => {
    it("moves focus to the controlling setting when a condition is added", async () => {
      mount();
      await userEvent.click(
        within(fieldRows()[1]).getByRole("button", {
          name: "Add visibility condition",
        }),
      );
      expect(
        within(fieldRows()[1]).getByLabelText("Controlling setting"),
      ).toHaveFocus();
    });

    it("moves focus to Add visibility condition when the condition is removed", async () => {
      mount();
      await userEvent.click(
        within(fieldRows()[1]).getByRole("button", {
          name: "Add visibility condition",
        }),
      );
      await userEvent.click(
        within(fieldRows()[1]).getByRole("button", {
          name: "Remove visibility condition",
        }),
      );
      expect(
        within(fieldRows()[1]).getByRole("button", {
          name: "Add visibility condition",
        }),
      ).toHaveFocus();
    });
  });
});

describe("keyboard use of the analyzer test rows", () => {
  const testRows = () =>
    screen.getAllByRole("group", { name: /Analyzer test \d+/ });
  const codeInput = (row) =>
    within(row).getByRole("textbox", { name: "Analyzer test code" });
  const removeButton = (row) =>
    within(row).getByRole("button", { name: "Remove analyzer test" });

  it("moves focus to the code field of a test that was just added", async () => {
    mount(astmProfile);
    const before = testRows().length;
    await userEvent.click(
      screen.getByRole("button", { name: "Add analyzer test" }),
    );
    const rows = testRows();
    expect(rows).toHaveLength(before + 1);
    expect(codeInput(rows[rows.length - 1])).toHaveFocus();
  });

  it("moves focus to the test that takes the removed test's place", async () => {
    mount(astmProfile);
    const before = testRows().length;
    const takenOver = codeInput(testRows()[2]).value;
    await userEvent.click(removeButton(testRows()[1]));
    expect(testRows()).toHaveLength(before - 1);
    // the row that moved up into the removed slot receives focus
    expect(codeInput(testRows()[1])).toHaveFocus();
    expect(codeInput(testRows()[1])).toHaveValue(takenOver);
  });

  it("moves focus to the previous test when the last test is removed", async () => {
    mount(astmProfile);
    const rows = testRows();
    const previous = codeInput(rows[rows.length - 2]).value;
    await userEvent.click(removeButton(rows[rows.length - 1]));
    const remaining = testRows();
    const last = codeInput(remaining[remaining.length - 1]);
    expect(last).toHaveFocus();
    expect(last).toHaveValue(previous);
  });

  it("moves focus to Add analyzer test when the only test is removed", async () => {
    mount(fileProfile);
    expect(testRows()).toHaveLength(1);
    await userEvent.click(removeButton(testRows()[0]));
    expect(
      screen.queryAllByRole("group", { name: /Analyzer test \d+/ }),
    ).toHaveLength(0);
    expect(
      screen.getByRole("button", { name: "Add analyzer test" }),
    ).toHaveFocus();
  });
});
