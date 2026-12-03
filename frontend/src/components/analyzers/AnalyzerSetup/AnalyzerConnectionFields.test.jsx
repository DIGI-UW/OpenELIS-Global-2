import React, { useState } from "react";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import AnalyzerConnectionFields, {
  initializeConnectionValues,
  isConnectionFieldVisible,
  serializeConnectionValues,
} from "./AnalyzerConnectionFields";

const choices = [
  { value: "  literal  ", labelKey: "test.choice.whitespace" },
  { value: "1", labelKey: "test.choice.text" },
  { value: 1, labelKey: "test.choice.number" },
  { value: false, labelKey: "test.choice.boolean" },
  { value: "false", labelKey: "test.choice.booleanText" },
  { value: [1, "2"], labelKey: "test.choice.array" },
  {
    value: { mode: "different", enabled: true },
    labelKey: "test.choice.otherObject",
  },
  {
    value: { mode: "synthetic", enabled: true },
    labelKey: "test.choice.object",
  },
];
const labels = {
  "test.choice.whitespace": "Exact text",
  "test.setting": "Synthetic setting",
  "test.choice.text": "Text one",
  "test.choice.number": "Numeric one",
  "test.choice.boolean": "Boolean false",
  "test.choice.booleanText": "Text false",
  "test.choice.array": "Array choice",
  "test.choice.otherObject": "Other object choice",
  "test.choice.object": "Object choice",
};
const field = {
  key: "syntheticSetting",
  labelKey: "test.setting",
  inputKind: "SELECT",
  required: true,
  choices,
};

function SetupFields({ fields, onSave, suggestions, submitAttempted = false }) {
  const [values, setValues] = useState(() =>
    initializeConnectionValues(fields),
  );
  return (
    <>
      <AnalyzerConnectionFields
        fields={fields}
        values={values}
        changedSecrets={new Set()}
        submitAttempted={submitAttempted}
        suggestions={suggestions}
        onChange={(changedField, value) =>
          setValues((previous) => ({ ...previous, [changedField.key]: value }))
        }
      />
      <button onClick={() => onSave(serializeConnectionValues(fields, values))}>
        Save settings
      </button>
    </>
  );
}

const renderFields = (fields, onSave = vi.fn(), suggestions) =>
  render(
    <IntlProvider locale="en" messages={{ ...messages, ...labels }}>
      <SetupFields fields={fields} onSave={onSave} suggestions={suggestions} />
    </IntlProvider>,
  );

describe("what the Bridge says about the saved value of a field", () => {
  // The Bridge reports a required field as missing whenever the saved
  // connection has no value for it, which is every field of a new draft.
  const directory = {
    key: "directory",
    labelKey: "analyzer.connection.field.directory",
    inputKind: "TEXT",
    required: true,
    validationErrors: ["analyzer.connection.validation.required"],
  };
  const renderDraft = (fields, submitAttempted = false) =>
    render(
      <IntlProvider locale="en" messages={{ ...messages, ...labels }}>
        <SetupFields
          fields={fields}
          onSave={vi.fn()}
          submitAttempted={submitAttempted}
        />
      </IntlProvider>,
    );
  const directoryInput = () =>
    screen.getByRole("textbox", { name: "Directory" });

  it("leaves an empty required field unmarked until the user tries to continue", () => {
    renderDraft([directory]);

    expect(directoryInput()).toBeValid();
    expect(
      screen.queryByText("This field is required."),
    ).not.toBeInTheDocument();
  });

  it("marks an empty required field once the user tries to continue", () => {
    renderDraft([directory], true);

    expect(directoryInput()).toBeInvalid();
    expect(screen.getByText("This field is required.")).toBeVisible();
  });

  it("stops calling a field required once it holds a value", async () => {
    renderDraft([directory], true);

    await userEvent.type(directoryInput(), "/data/analyzer-imports/qs5");

    expect(directoryInput()).toBeValid();
    expect(
      screen.queryByText("This field is required."),
    ).not.toBeInTheDocument();
  });

  it("shows a verdict on the saved value only while the field still holds it", async () => {
    renderDraft([
      {
        ...directory,
        currentValue: "imports/qs5",
        validationErrors: ["analyzer.connection.validation.invalid"],
      },
    ]);
    expect(directoryInput()).toBeInvalid();
    expect(screen.getByText("Check this value.")).toBeVisible();

    await userEvent.type(directoryInput(), "-incoming");

    expect(directoryInput()).toBeValid();
    expect(screen.queryByText("Check this value.")).not.toBeInTheDocument();
  });
});

describe("sender fields received from instruments", () => {
  it("fills the sender ID from a sender field the Bridge received", async () => {
    const onSave = vi.fn();
    const sender = {
      key: "senderId",
      labelKey: "analyzer.connection.field.senderId",
      inputKind: "TEXT",
      required: false,
    };
    renderFields([sender], onSave, {
      senderId: ["CPHL^GeneXpert^6.2", "CPHL^Sysmex^1.0"],
    });

    expect(screen.getByText("Received from instruments:")).toBeVisible();
    await userEvent.click(
      screen.getByRole("button", { name: "CPHL^GeneXpert^6.2" }),
    );
    await userEvent.click(
      screen.getByRole("button", { name: "Save settings" }),
    );

    expect(onSave).toHaveBeenCalledWith({ senderId: "CPHL^GeneXpert^6.2" });
  });
});

describe("profile-defined connection choices", () => {
  it.each(choices)(
    "preserves the JSON value for $labelKey when saving",
    async (choice) => {
      const onSave = vi.fn();
      renderFields([field], onSave);
      await userEvent.selectOptions(
        screen.getByLabelText("Synthetic setting"),
        screen.getByRole("option", { name: labels[choice.labelKey] }),
      );
      await userEvent.click(
        screen.getByRole("button", { name: "Save settings" }),
      );
      expect(onSave).toHaveBeenCalledWith({ syntheticSetting: choice.value });
    },
  );

  it("reopens a saved object choice by value regardless of object key order", () => {
    renderFields([
      { ...field, currentValue: { enabled: true, mode: "synthetic" } },
    ]);
    expect(screen.getByRole("option", { name: "Object choice" }).selected).toBe(
      true,
    );
  });

  it("does not display the first choice as selected when the saved value is absent from the profile", () => {
    renderFields([{ ...field, currentValue: "removed choice" }]);
    expect(screen.getByRole("option", { name: "Exact text" }).selected).toBe(
      false,
    );
    expect(screen.getByLabelText("Synthetic setting")).toHaveDisplayValue(
      "Select a value",
    );
  });

  it("reveals and saves dependent fields only for the matching typed choice", async () => {
    const onSave = vi.fn();
    renderFields(
      [
        field,
        {
          key: "dependentValue",
          labelKey: "analyzer.connection.field.host",
          inputKind: "TEXT",
          required: true,
          currentValue: "synthetic.invalid",
          visibleWhen: { fieldKey: field.key, operator: "EQUALS", value: 1 },
        },
      ],
      onSave,
    );
    await userEvent.selectOptions(
      screen.getByLabelText("Synthetic setting"),
      "Numeric one",
    );
    expect(screen.getByLabelText("Host")).toHaveValue("synthetic.invalid");
    await userEvent.click(
      screen.getByRole("button", { name: "Save settings" }),
    );
    expect(onSave).toHaveBeenLastCalledWith({
      syntheticSetting: 1,
      dependentValue: "synthetic.invalid",
    });
    await userEvent.selectOptions(
      screen.getByLabelText("Synthetic setting"),
      "Text one",
    );
    expect(screen.queryByLabelText("Host")).not.toBeInTheDocument();
    await userEvent.click(
      screen.getByRole("button", { name: "Save settings" }),
    );
    expect(onSave).toHaveBeenLastCalledWith({ syntheticSetting: "1" });
  });

  it.each([
    ["NOT_IN", "invalid non-array", 1, false],
    [
      "EQUALS",
      { enabled: true, mode: "synthetic" },
      { mode: "synthetic", enabled: true },
      true,
    ],
    [
      "NOT_EQUALS",
      { enabled: true, mode: "synthetic" },
      { mode: "synthetic", enabled: true },
      false,
    ],
    [
      "IN",
      [{ enabled: true, mode: "synthetic" }],
      { mode: "synthetic", enabled: true },
      true,
    ],
    [
      "NOT_IN",
      [{ enabled: true, mode: "synthetic" }],
      { mode: "synthetic", enabled: true },
      false,
    ],
    ["EQUALS", "1", 1, false],
    ["IN", ["1"], 1, false],
  ])(
    "matches %s visibility using JSON values (%j)",
    (operator, expected, actual, visible) => {
      expect(
        isConnectionFieldVisible(
          {
            key: "dependent",
            visibleWhen: {
              fieldKey: "syntheticSetting",
              operator,
              value: expected,
            },
          },
          { syntheticSetting: actual },
        ),
      ).toBe(visible);
    },
  );
});
