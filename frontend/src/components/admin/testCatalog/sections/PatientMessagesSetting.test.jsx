/**
 * OGC-1506 FR-F4: the test's Patient messages setting in the Test Catalog. It
 * shows the stored value, saves a change at once, and puts the stored value
 * back when the save is refused.
 */

// ========== MOCKS (before imports) ==========
vi.mock("../../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  putToOpenElisServerFullResponse: vi.fn(),
}));

// ========== IMPORTS ==========
import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import PatientMessagesSetting from "./PatientMessagesSetting";
import {
  getFromOpenElisServer,
  putToOpenElisServerFullResponse,
} from "../../../utils/Utils";
import messages from "../../../../languages/en.json";

const renderSetting = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <PatientMessagesSetting testId="300" />
    </IntlProvider>,
  );

const select = () =>
  screen.getByLabelText(messages["label.testCatalog.patientMessages"]);

beforeEach(() => {
  vi.clearAllMocks();
  getFromOpenElisServer.mockImplementation((url, cb) =>
    cb({ testId: "300", patientMessages: "ON_REQUEST" }),
  );
});

describe("PatientMessagesSetting", () => {
  it("shows the test's stored setting with the three choices", () => {
    renderSetting();

    expect(getFromOpenElisServer).toHaveBeenCalledWith(
      "/rest/test-catalog/300/patient-messages",
      expect.any(Function),
    );
    expect(select()).toHaveValue("ON_REQUEST");
    expect(
      screen.getByText(messages["label.testCatalog.patientMessages.helper"]),
    ).toBeInTheDocument();
    expect(
      screen
        .getAllByRole("option")
        .map((option) => [option.value, option.textContent]),
    ).toEqual([
      ["NOTICE_ONLY", messages["label.testCatalog.patientMessages.noticeOnly"]],
      ["ON_REQUEST", messages["label.testCatalog.patientMessages.onRequest"]],
      ["BY_DEFAULT", messages["label.testCatalog.patientMessages.byDefault"]],
    ]);
  });

  it("saves a change at once and says so", () => {
    putToOpenElisServerFullResponse.mockImplementation((url, payload, cb) =>
      cb({ status: 200 }),
    );
    renderSetting();

    fireEvent.change(select(), { target: { value: "BY_DEFAULT" } });

    expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(1);
    const [url, payload] = putToOpenElisServerFullResponse.mock.calls[0];
    expect(url).toBe("/rest/test-catalog/300/patient-messages");
    expect(JSON.parse(payload)).toEqual({ patientMessages: "BY_DEFAULT" });
    expect(select()).toHaveValue("BY_DEFAULT");
    expect(
      screen.getByText(messages["label.testCatalog.patientMessages.saved"]),
    ).toBeInTheDocument();
  });

  it("puts the stored setting back when the save is refused", () => {
    putToOpenElisServerFullResponse.mockImplementation((url, payload, cb) =>
      cb({ status: 400 }),
    );
    renderSetting();

    fireEvent.change(select(), { target: { value: "NOTICE_ONLY" } });

    expect(select()).toHaveValue("ON_REQUEST");
    expect(
      screen.getByText(messages["label.testCatalog.patientMessages.saveError"]),
    ).toBeInTheDocument();
  });

  it("says when the setting cannot be loaded and offers no choice", () => {
    getFromOpenElisServer.mockImplementation((url, cb) => cb(undefined));
    renderSetting();

    expect(
      screen.getByText(messages["label.testCatalog.patientMessages.loadError"]),
    ).toBeInTheDocument();
    expect(
      screen.queryByLabelText(messages["label.testCatalog.patientMessages"]),
    ).toBeNull();
  });
});
