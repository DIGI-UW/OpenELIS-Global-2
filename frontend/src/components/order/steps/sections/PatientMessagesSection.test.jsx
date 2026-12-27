import React, { useState } from "react";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { describe, expect, it, vi } from "vitest";
import messages from "../../../../languages/en.json";
import PatientMessagesSection from "./PatientMessagesSection";

const tests = [
  { id: "5", name: "Amylase" },
  { id: "6", name: "Urea" },
];

const Stateful = ({ initial = [], onChange = () => {}, ...props }) => {
  const [choices, setChoices] = useState(initial);
  return (
    <PatientMessagesSection
      tests={tests}
      choices={choices}
      onChange={(next) => {
        setChoices(next);
        onChange(next);
      }}
      {...props}
    />
  );
};

const renderSection = (props) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <Stateful {...props} />
    </IntlProvider>,
  );

describe("PatientMessagesSection (OGC-1506 FR-F1)", () => {
  it("shows each test with its patient SMS and email boxes under the consent label", () => {
    renderSection({ hasContact: true });

    expect(
      screen.getByText("Patient agreed to receive messages from the lab"),
    ).toBeInTheDocument();
    expect(screen.getByText("Amylase")).toBeInTheDocument();
    expect(screen.getByLabelText("Patient SMS, Amylase")).not.toBeChecked();
    expect(screen.getByLabelText("Patient email, Urea")).not.toBeChecked();
    expect(
      screen.queryByTestId("patient-messages-summary"),
    ).not.toBeInTheDocument();
  });

  it("ticks and unticks one box of one test", async () => {
    const onChange = vi.fn();
    renderSection({ hasContact: true, onChange });

    await userEvent.click(screen.getByLabelText("Patient SMS, Amylase"));
    expect(onChange).toHaveBeenLastCalledWith([
      { testId: "5", sms: true, email: false },
    ]);
    expect(screen.getByLabelText("Patient SMS, Amylase")).toBeChecked();
    expect(screen.getByTestId("patient-messages-summary")).toHaveTextContent(
      'The patient gets one "results ready" notice when every result on the order is released.',
    );

    await userEvent.click(screen.getByLabelText("Patient SMS, Amylase"));
    expect(onChange).toHaveBeenLastCalledWith([
      { testId: "5", sms: false, email: false },
    ]);
    expect(
      screen.queryByTestId("patient-messages-summary"),
    ).not.toBeInTheDocument();
  });

  it("shows the stored choices", () => {
    renderSection({
      hasContact: true,
      initial: [{ testId: "6", sms: false, email: true }],
    });

    expect(screen.getByLabelText("Patient email, Urea")).toBeChecked();
    expect(screen.getByLabelText("Patient SMS, Urea")).not.toBeChecked();
  });

  it("warns once a box is ticked for a patient with no phone number or email", async () => {
    renderSection({ hasContact: false });
    expect(
      screen.queryByTestId("patient-messages-no-contact"),
    ).not.toBeInTheDocument();

    await userEvent.click(screen.getByLabelText("Patient email, Urea"));

    expect(screen.getByTestId("patient-messages-no-contact")).toHaveTextContent(
      "The patient has no phone number or email. Add one in the patient record to send notices.",
    );
  });

  it("does not warn for a patient who can be reached", async () => {
    renderSection({ hasContact: true });

    await userEvent.click(screen.getByLabelText("Patient email, Urea"));

    expect(
      screen.queryByTestId("patient-messages-no-contact"),
    ).not.toBeInTheDocument();
  });

  it("locks the boxes on a read-only order", () => {
    renderSection({ hasContact: true, isReadOnly: true });

    expect(screen.getByLabelText("Patient SMS, Amylase")).toBeDisabled();
  });

  it("shows nothing for an order with no tests", () => {
    const { container } = render(
      <IntlProvider locale="en" messages={messages}>
        <PatientMessagesSection tests={[]} choices={[]} onChange={() => {}} />
      </IntlProvider>,
    );
    expect(container).toBeEmptyDOMElement();
  });
});
