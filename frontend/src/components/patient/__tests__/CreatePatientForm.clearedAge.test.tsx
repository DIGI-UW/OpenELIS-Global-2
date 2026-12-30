import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import messages from "../../../languages/en.json";

vi.mock("../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn((url, callback) => {
    if (typeof callback === "function") {
      callback([]);
    }
  }),
  postToOpenElisServerJsonResponse: vi.fn(),
  resolveApiErrorMessage: vi.fn((err) => String(err)),
}));

vi.mock("../../layout/Layout", () => ({
  NotificationContext: React.createContext({
    notificationVisible: false,
    setNotificationVisible: () => {},
    addNotification: () => {},
  }),
  ConfigurationContext: React.createContext({ configurationProperties: {} }),
}));

vi.mock("../../common/CustomNotification", () => ({
  AlertDialog: () => null,
  NotificationKinds: { success: "success", error: "error" },
}));

vi.mock("../AddressSearch", () => ({ default: () => null }));
vi.mock("../photoManagement/uploadPhoto/PatientImageSelector", () => ({
  default: () => null,
}));
vi.mock("../IdentificationDocuments", () => ({ default: () => null }));
vi.mock("../PatientFormObserver", () => ({ default: () => null }));

vi.mock("../../common/CustomDatePicker", () => ({
  default: ({
    value,
    invalid,
    invalidText,
  }: {
    value?: string;
    invalid?: boolean;
    invalidText?: React.ReactNode;
  }) => (
    <>
      <output data-testid="birth-date">{value}</output>
      {invalid && <p>{invalidText}</p>}
    </>
  ),
}));

import CreatePatientForm from "../CreatePatientForm";

const birthDate = () => screen.getByTestId("birth-date").textContent;

const age = (part: string) => document.getElementById(part) as HTMLInputElement;

const type = (part: string, value: string) =>
  fireEvent.change(age(part), { target: { value } });

describe("CreatePatientForm age boxes", () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date("2027-06-15T10:00:00"));
    render(
      <IntlProvider locale="en" messages={messages}>
        <CreatePatientForm
          showActionsButton={true}
          selectedPatient={{}}
          onClear={() => {}}
        />
      </IntlProvider>,
    );
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  test.each(["years", "months", "days"])(
    "emptying the only age given, in %s, empties the date of birth",
    (part) => {
      type(part, "2");
      expect(birthDate()).not.toBe("");

      type(part, "");
      expect(age(part).value).toBe("");
      expect(birthDate()).toBe("");
    },
  );

  test("emptying one box keeps the age given in the others", () => {
    type("years", "2");
    type("months", "3");
    expect(birthDate()).toBe("03/15/2025");

    type("years", "");
    expect(age("years").value).toBe("");
    expect(birthDate()).toBe("03/15/2027");
  });

  test("a typed 0 still means born today", () => {
    type("days", "0");
    expect(age("days").value).toBe("0");
    expect(birthDate()).toBe("06/15/2027");
  });

  test("saving after the age is emptied asks for a date of birth or an age", async () => {
    type("years", "25");
    type("years", "");
    fireEvent.click(screen.getByText("Save"));

    expect(
      await screen.findByText(/Enter a date of birth or an age/),
    ).toBeInTheDocument();
  });
});
