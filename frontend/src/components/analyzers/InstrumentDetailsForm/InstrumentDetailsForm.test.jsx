import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import userEvent from "@testing-library/user-event";
import { vi } from "vitest";
import { IntlProvider } from "react-intl";
import InstrumentDetailsForm from "./InstrumentDetailsForm";
import {
  createInstrument,
  updateInstrumentDetails,
} from "../../../services/analyzerService";
import messages from "../../../languages/en.json";

vi.mock("../../../services/analyzerService", () => ({
  createInstrument: vi.fn(),
  updateInstrumentDetails: vi.fn(),
}));

const kinds = [
  { id: "501", code: "ANALYZER", label: "Analyzer", active: true },
  { id: "502", code: "BALANCE", label: "Analytical balance", active: true },
  { id: "503", code: "ASPIRATOR", label: "Aspirator", active: false },
];
const labUnits = [
  { id: "36", name: "Environmental" },
  { id: "37", name: "Chemistry" },
];
const testOptions = [
  { id: "9", value: "Lead(Water)" },
  { id: "10", value: "Cadmium(Water)" },
];

const renderForm = (props = {}) => {
  const onSaved = vi.fn();
  const onCancel = vi.fn();
  render(
    <IntlProvider locale="en" messages={messages}>
      <InstrumentDetailsForm
        instrument={null}
        kinds={kinds}
        labUnits={labUnits}
        testOptions={testOptions}
        onSaved={onSaved}
        onCancel={onCancel}
        {...props}
      />
    </IntlProvider>,
  );
  return { onSaved, onCancel };
};

const choose = async (user, label, option) => {
  await user.click(screen.getByRole("combobox", { name: label }));
  await user.click(await screen.findByRole("option", { name: option }));
};

describe("InstrumentDetailsForm", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  test("marks Name, Kind and Used for as required and says what is missing before saving", async () => {
    const user = userEvent.setup();
    renderForm();

    expect(screen.getByLabelText("Name (required)")).toBeInTheDocument();
    expect(
      screen.getByRole("combobox", { name: "Kind (required)" }),
    ).toBeInTheDocument();
    expect(screen.getByText("Used for (tests, required)")).toBeInTheDocument();

    await user.click(screen.getByTestId("instrument-form-save"));

    expect(screen.getByText("Enter a name.")).toBeInTheDocument();
    expect(screen.getByText("Choose a kind.")).toBeInTheDocument();
    expect(
      screen.getByText("Choose at least one test this instrument is used for."),
    ).toBeInTheDocument();
    expect(createInstrument).not.toHaveBeenCalled();
  });

  test("registers an instrument with what was entered and reports its name", async () => {
    const user = userEvent.setup();
    createInstrument.mockImplementation((_payload, callback) =>
      callback({ id: "77", name: "Balance B-03", status: "INACTIVE" }),
    );
    const { onSaved } = renderForm();

    await user.type(screen.getByLabelText("Name (required)"), "Balance B-03");
    await choose(user, "Kind (required)", "Analytical balance");
    await user.type(
      screen.getByLabelText("Manufacturer and model"),
      "Mettler Toledo XPR205",
    );
    await user.type(screen.getByLabelText("Serial number"), "B-2290117");
    await user.type(screen.getByLabelText("Asset tag"), "ENV-0091");
    await user.type(screen.getByLabelText("Location (room)"), "Weighing room");
    await choose(user, /^Lab units/, "Environmental");
    await user.keyboard("{Escape}");
    await choose(user, /^Used for \(tests, required\)/, "Lead(Water)");
    await user.keyboard("{Escape}");
    await user.click(screen.getByTestId("instrument-form-save"));

    expect(createInstrument).toHaveBeenCalledWith(
      {
        name: "Balance B-03",
        kindId: "502",
        makeModel: "Mettler Toledo XPR205",
        serialNumber: "B-2290117",
        assetTag: "ENV-0091",
        location: "Weighing room",
        labUnitIds: ["36"],
        usedForTestIds: ["9"],
      },
      expect.any(Function),
    );
    expect(onSaved).toHaveBeenCalledWith("Balance B-03");
  });

  test("shows the server's reason when the name is taken and stays open", async () => {
    const user = userEvent.setup();
    createInstrument.mockImplementation((_payload, callback) =>
      callback({
        error: "Another instrument in use is already named Balance B-03",
        messageKey: "analyzer.instrument.error.nameTaken",
        messageArgs: { name: "Balance B-03" },
        status: 400,
      }),
    );
    const { onSaved } = renderForm();

    await user.type(screen.getByLabelText("Name (required)"), "Balance B-03");
    await choose(user, "Kind (required)", "Analytical balance");
    await choose(user, /^Used for \(tests, required\)/, "Lead(Water)");
    await user.keyboard("{Escape}");
    await user.click(screen.getByTestId("instrument-form-save"));

    expect(screen.getByTestId("instrument-form-error")).toHaveTextContent(
      "Another instrument in use is already named Balance B-03.",
    );
    expect(onSaved).not.toHaveBeenCalled();
  });

  test("edits only a connected analyzer's kind and description", async () => {
    const user = userEvent.setup();
    updateInstrumentDetails.mockImplementation((_id, _payload, callback) =>
      callback({ id: "5", name: "Sysmex XN-550", status: "ACTIVE" }),
    );
    const { onSaved } = renderForm({
      instrument: {
        id: "5",
        name: "Sysmex XN-550",
        sendsResults: true,
        kindId: "501",
        testUnitIds: ["37"],
        location: "Haematology",
      },
    });

    expect(screen.getByText("Edit Sysmex XN-550")).toBeInTheDocument();
    expect(screen.getByLabelText("Name")).toHaveAttribute("readonly");
    expect(screen.queryByText("Used for (tests, required)")).toBeNull();
    expect(screen.queryByRole("combobox", { name: /^Lab units/ })).toBeNull();

    await user.clear(screen.getByLabelText("Location (room)"));
    await user.type(screen.getByLabelText("Location (room)"), "Bench 2");
    await user.click(screen.getByTestId("instrument-form-save"));

    expect(updateInstrumentDetails).toHaveBeenCalledWith(
      "5",
      {
        kindId: "501",
        makeModel: "",
        serialNumber: "",
        assetTag: "",
        location: "Bench 2",
      },
      expect.any(Function),
    );
    expect(onSaved).toHaveBeenCalledWith("Sysmex XN-550");
  });

  test("offers only active kinds, but keeps a deactivated kind an instrument already has", async () => {
    const user = userEvent.setup();
    renderForm();
    await user.click(screen.getByRole("combobox", { name: "Kind (required)" }));
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent)).toEqual([
      "Analyzer",
      "Analytical balance",
    ]);
  });

  test("an instrument with a deactivated kind still shows it", () => {
    renderForm({
      instrument: {
        id: "8",
        name: "Old aspirator",
        sendsResults: false,
        kindId: "503",
        usedForTestIds: ["9"],
      },
    });
    const kind = screen.getByRole("combobox", { name: "Kind (required)" });
    expect(kind).toHaveValue("Aspirator");
  });
});
