/**
 * OGC-1506 FR-E2: a rule that messages the patient sends the patient its
 * instruction, never the alert, so the editor asks for the instruction once
 * the patient is ticked and will not save a rule that would message the
 * patient without one.
 */

// ========== MOCKS (before imports) ==========
vi.mock("../../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServer: vi.fn(),
  putToOpenElisServerFullResponse: vi.fn(),
}));

// ========== IMPORTS ==========
import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import AlertRuleModal from "./AlertRuleModal";
import {
  getFromOpenElisServer,
  postToOpenElisServer,
  putToOpenElisServerFullResponse,
} from "../../../utils/Utils";
import messages from "../../../../languages/en.json";

const INSTRUCTION =
  "Please stay at home for 7 days and call 1800 200 for advice.";

const renderModal = (rule = null) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <AlertRuleModal
        open={true}
        onClose={() => {}}
        testId="300"
        rule={rule}
        onSaved={() => {}}
      />
    </IntlProvider>,
  );

const instructionField = () =>
  screen.queryByLabelText(
    messages["label.testCatalog.alerts.field.instruction"],
  );

const nameRule = () =>
  fireEvent.change(
    screen.getByLabelText(messages["label.testCatalog.alerts.field.name"]),
    { target: { value: "Positive" } },
  );

const tick = (key) => fireEvent.click(screen.getByLabelText(messages[key]));

const save = () =>
  fireEvent.click(
    screen.getByRole("button", { name: messages["button.save"] }),
  );

beforeEach(() => {
  vi.clearAllMocks();
  getFromOpenElisServer.mockImplementation((url, cb) => cb([]));
  postToOpenElisServer.mockImplementation((url, payload, cb) => cb(201));
  putToOpenElisServerFullResponse.mockImplementation((url, payload, cb) =>
    cb({ status: 200 }),
  );
});

describe("AlertRuleModal instruction to the patient", () => {
  it("asks for the instruction only once the patient is ticked", () => {
    renderModal();
    expect(instructionField()).toBeNull();

    tick("label.testCatalog.alerts.recipient.patient");

    expect(instructionField()).toBeInTheDocument();
    expect(
      screen.getByText(
        messages["label.testCatalog.alerts.field.instruction.helper"],
      ),
    ).toBeInTheDocument();
  });

  it("does not save a rule that would email the patient without an instruction", () => {
    renderModal();
    nameRule();
    tick("label.testCatalog.alerts.channel.email");
    tick("label.testCatalog.alerts.recipient.patient");

    save();

    expect(postToOpenElisServer).not.toHaveBeenCalled();
    expect(
      screen.getAllByText(
        messages["label.testCatalog.alerts.instructionRequired"],
      ).length,
    ).toBeGreaterThan(0);
    expect(instructionField()).toHaveAttribute("aria-invalid", "true");
  });

  const refuseForAMissingInstruction = () => {
    renderModal();
    nameRule();
    tick("label.testCatalog.alerts.channel.email");
    tick("label.testCatalog.alerts.recipient.patient");
    save();
    expect(
      screen.getAllByText(
        messages["label.testCatalog.alerts.instructionRequired"],
      ).length,
    ).toBeGreaterThan(0);
  };

  it("drops the instruction error once the patient is unticked", () => {
    refuseForAMissingInstruction();

    tick("label.testCatalog.alerts.recipient.patient");

    expect(
      screen.queryAllByText(
        messages["label.testCatalog.alerts.instructionRequired"],
      ),
    ).toHaveLength(0);
  });

  it("drops the instruction error once the instruction is typed", () => {
    refuseForAMissingInstruction();

    fireEvent.change(instructionField(), { target: { value: INSTRUCTION } });

    expect(
      screen.queryAllByText(
        messages["label.testCatalog.alerts.instructionRequired"],
      ),
    ).toHaveLength(0);
  });

  it("keeps a later error that is not about the instruction", () => {
    refuseForAMissingInstruction();
    fireEvent.change(
      screen.getByLabelText(messages["label.testCatalog.alerts.field.name"]),
      { target: { value: "" } },
    );
    save();

    tick("label.testCatalog.alerts.recipient.patient");

    expect(
      screen.getByText(messages["label.testCatalog.alerts.nameRequired"]),
    ).toBeInTheDocument();
  });

  it("saves the instruction typed for the patient", () => {
    renderModal();
    nameRule();
    tick("label.testCatalog.alerts.channel.sms");
    tick("label.testCatalog.alerts.recipient.patient");
    fireEvent.change(instructionField(), { target: { value: INSTRUCTION } });

    save();

    expect(postToOpenElisServer).toHaveBeenCalledTimes(1);
    const body = JSON.parse(postToOpenElisServer.mock.calls[0][1]);
    expect(body.notifyPatient).toBe(true);
    expect(body.patientInstruction).toBe(INSTRUCTION);
  });

  it("shows a rule's stored instruction when it is edited", () => {
    renderModal({
      id: "r1",
      version: "3",
      name: "Positive",
      triggerType: "ALL",
      notifySms: true,
      notifyPatient: true,
      patientInstruction: INSTRUCTION,
    });

    expect(instructionField()).toHaveValue(INSTRUCTION);
  });
});
