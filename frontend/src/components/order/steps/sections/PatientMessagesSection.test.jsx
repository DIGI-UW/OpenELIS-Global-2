import React, { useState } from "react";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../../languages/en.json";
import { getFromOpenElisServer } from "../../../utils/Utils";
import PatientMessagesSection from "./PatientMessagesSection";

vi.mock("../../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
}));

const answerSettings = (settings) =>
  getFromOpenElisServer.mockImplementation((_url, callback) =>
    callback(settings),
  );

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
  beforeEach(() => {
    getFromOpenElisServer.mockReset();
    answerSettings({});
  });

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
      { testId: "5", sms: true, email: false, includeResult: false },
    ]);
    expect(screen.getByLabelText("Patient SMS, Amylase")).toBeChecked();
    expect(screen.getByTestId("patient-messages-summary")).toHaveTextContent(
      'The patient gets one "results ready" notice when every result on the order is released.',
    );

    await userEvent.click(screen.getByLabelText("Patient SMS, Amylase"));
    expect(onChange).toHaveBeenLastCalledWith([
      { testId: "5", sms: false, email: false, includeResult: false },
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

describe("PatientMessagesSection include the result (OGC-1506 FR-F3, FR-F4)", () => {
  beforeEach(() => {
    getFromOpenElisServer.mockReset();
  });

  it("asks for each test's setting once and shows it beside the test", () => {
    answerSettings({ 5: "NOTICE_ONLY", 6: "ON_REQUEST" });
    renderSection({ hasContact: true });

    expect(getFromOpenElisServer).toHaveBeenCalledTimes(1);
    expect(getFromOpenElisServer.mock.calls[0][0]).toBe(
      "/rest/order/patient-message-settings?testIds=5%2C6",
    );
    expect(screen.getByTestId("patient-messages-setting-5")).toHaveTextContent(
      "Ready notice only",
    );
    expect(screen.getByTestId("patient-messages-setting-6")).toHaveTextContent(
      "Result when the order asks for it",
    );
  });

  it("offers Include the result only beside a ticked box and unticks it with the last box", async () => {
    answerSettings({ 5: "ON_REQUEST", 6: "ON_REQUEST" });
    const onChange = vi.fn();
    renderSection({ hasContact: true, onChange });

    expect(screen.getByLabelText("Include the result, Amylase")).toBeDisabled();

    await userEvent.click(screen.getByLabelText("Patient SMS, Amylase"));
    expect(
      screen.getByLabelText("Include the result, Amylase"),
    ).not.toBeDisabled();

    await userEvent.click(screen.getByLabelText("Include the result, Amylase"));
    expect(onChange).toHaveBeenLastCalledWith([
      { testId: "5", sms: true, email: false, includeResult: true },
    ]);
    expect(
      screen.getByTestId("patient-messages-summary-results"),
    ).toHaveTextContent(
      "The patient gets 1 message with a result when that result is validated.",
    );
    expect(
      screen.getByTestId("patient-messages-summary-no-notice"),
    ).toHaveTextContent(
      "Every ticked test sends its own result, so no ready notice is planned. If a result is not sent this way, the patient gets the ready notice instead.",
    );
    expect(
      screen.queryByTestId("patient-messages-summary"),
    ).not.toBeInTheDocument();

    await userEvent.click(screen.getByLabelText("Patient SMS, Amylase"));
    expect(onChange).toHaveBeenLastCalledWith([
      { testId: "5", sms: false, email: false, includeResult: false },
    ]);
    expect(
      screen.getByLabelText("Include the result, Amylase"),
    ).not.toBeChecked();
  });

  it("still sends the ready notice for a ticked test without its result", async () => {
    answerSettings({ 5: "ON_REQUEST", 6: "ON_REQUEST" });
    renderSection({
      hasContact: true,
      initial: [
        { testId: "5", sms: true, email: false, includeResult: true },
        { testId: "6", sms: false, email: true, includeResult: false },
      ],
    });

    expect(
      screen.getByTestId("patient-messages-summary-results"),
    ).toHaveTextContent("The patient gets 1 message with a result");
    expect(screen.getByTestId("patient-messages-summary")).toBeInTheDocument();
    expect(
      screen.queryByTestId("patient-messages-summary-no-notice"),
    ).not.toBeInTheDocument();
  });

  it("does not allow the result of a ready notice only test", async () => {
    answerSettings({ 5: "NOTICE_ONLY", 6: "ON_REQUEST" });
    renderSection({
      hasContact: true,
      initial: [{ testId: "5", sms: true, email: false, includeResult: true }],
    });

    const include = screen.getByLabelText("Include the result, Amylase");
    expect(include).toBeDisabled();
    expect(include).not.toBeChecked();
    expect(
      screen.getByTestId("include-result-not-allowed-5"),
    ).toHaveTextContent("Not allowed");
    expect(
      screen.getByRole("button", {
        name: "This lab does not send this test's results to patients by message.",
      }),
    ).toBeInTheDocument();
    expect(
      screen.queryByTestId("include-result-not-allowed-6"),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByTestId("patient-messages-summary-results"),
    ).not.toBeInTheDocument();
    expect(screen.getByTestId("patient-messages-summary")).toBeInTheDocument();
  });

  it("starts a result by default test with SMS and its result for a patient with a phone", () => {
    answerSettings({ 5: "ON_REQUEST", 6: "BY_DEFAULT" });
    const onChange = vi.fn();
    renderSection({ hasContact: true, hasPhone: true, onChange });

    expect(onChange).toHaveBeenCalledTimes(1);
    expect(onChange).toHaveBeenLastCalledWith([
      { testId: "6", sms: true, email: false, includeResult: true },
    ]);
    expect(screen.getByLabelText("Patient SMS, Urea")).toBeChecked();
    expect(screen.getByLabelText("Include the result, Urea")).toBeChecked();
    expect(screen.getByLabelText("Patient SMS, Amylase")).not.toBeChecked();
  });

  it("starts nothing ticked for a patient without a phone", () => {
    answerSettings({ 5: "BY_DEFAULT", 6: "BY_DEFAULT" });
    const onChange = vi.fn();
    renderSection({ hasContact: true, hasPhone: false, onChange });

    expect(onChange).not.toHaveBeenCalled();
    expect(screen.getByLabelText("Patient SMS, Urea")).not.toBeChecked();
  });

  it("keeps an answer already given for a result by default test", async () => {
    answerSettings({ 5: "BY_DEFAULT", 6: "BY_DEFAULT" });
    const onChange = vi.fn();
    renderSection({
      hasContact: true,
      hasPhone: true,
      onChange,
      initial: [
        { testId: "5", sms: false, email: false, includeResult: false },
      ],
    });

    expect(onChange).toHaveBeenLastCalledWith([
      { testId: "5", sms: false, email: false, includeResult: false },
      { testId: "6", sms: true, email: false, includeResult: true },
    ]);
    expect(screen.getByLabelText("Patient SMS, Amylase")).not.toBeChecked();

    await userEvent.click(screen.getByLabelText("Patient SMS, Urea"));
    expect(onChange).toHaveBeenLastCalledWith([
      { testId: "5", sms: false, email: false, includeResult: false },
      { testId: "6", sms: false, email: false, includeResult: false },
    ]);
    expect(screen.getByLabelText("Patient SMS, Urea")).not.toBeChecked();
  });

  it("changes nothing on a read-only order", () => {
    answerSettings({ 5: "BY_DEFAULT", 6: "BY_DEFAULT" });
    const onChange = vi.fn();
    renderSection({
      hasContact: true,
      hasPhone: true,
      isReadOnly: true,
      onChange,
    });

    expect(onChange).not.toHaveBeenCalled();
    expect(screen.getByLabelText("Include the result, Urea")).toBeDisabled();
  });
});
