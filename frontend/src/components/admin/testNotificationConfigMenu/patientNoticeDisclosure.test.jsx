/**
 * OGC-1503: Test Notifications warns when a message a patient receives for the
 * test names the test or carries its result, following the server's template
 * precedence, and stays quiet for the shipped notice and provider-only text.
 */
import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { IntlProvider } from "react-intl";
import { MemoryRouter, Route } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import { getFromOpenElisServer } from "../../utils/Utils";
import { NotificationContext } from "../../layout/Layout";
import TestNotificationConfigEdit from "./TestNotificationConfigEdit";
import { patientNoticeDiscloses } from "./patientNoticeDisclosure";

vi.mock("../../utils/Utils", async () => {
  const actual = await vi.importActual("../../utils/Utils");
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServerJsonResponse: vi.fn(),
  };
});

const SHIPPED = {
  subjectTemplate: "[labName]: your results are ready",
  messageTemplate:
    "[labName]: your results are ready. Please contact your clinician or the laboratory.",
};
const NAMES_TEST = { messageTemplate: "Your [testName] result is ready." };
const CARRIES_RESULT = { messageTemplate: "Result: [testResult]" };

const option = (payloadTemplate) => ({ active: true, payloadTemplate });

const config = (overrides = {}) => ({
  testId: "1",
  patientEmail: option(null),
  patientSMS: option(null),
  providerEmail: option(null),
  providerSMS: option(null),
  defaultPayloadTemplate: null,
  ...overrides,
});

describe("patientNoticeDiscloses", () => {
  it("is quiet for the shipped notice", () => {
    expect(
      patientNoticeDiscloses({ config: config(), systemDefault: SHIPPED }),
    ).toBe(false);
  });

  it("follows the system default, then the test default, then the patient's own template", () => {
    expect(
      patientNoticeDiscloses({ config: config(), systemDefault: NAMES_TEST }),
    ).toBe(true);
    expect(
      patientNoticeDiscloses({
        config: config({ defaultPayloadTemplate: SHIPPED }),
        systemDefault: NAMES_TEST,
      }),
      "a test default replaces the system default",
    ).toBe(false);
    expect(
      patientNoticeDiscloses({
        config: config({ defaultPayloadTemplate: CARRIES_RESULT }),
        systemDefault: SHIPPED,
      }),
    ).toBe(true);
    expect(
      patientNoticeDiscloses({
        config: config({
          defaultPayloadTemplate: CARRIES_RESULT,
          patientEmail: option(SHIPPED),
          patientSMS: option(SHIPPED),
        }),
        systemDefault: SHIPPED,
      }),
      "patient templates of their own replace the test default",
    ).toBe(false);
    expect(
      patientNoticeDiscloses({
        config: config({ defaultPayloadTemplate: { messageTemplate: "  " } }),
        systemDefault: NAMES_TEST,
      }),
      "a test default with no message is not used",
    ).toBe(true);
  });

  it("ignores provider templates and an SMS subject", () => {
    expect(
      patientNoticeDiscloses({
        config: config({
          providerEmail: option(CARRIES_RESULT),
          providerSMS: option(NAMES_TEST),
          patientEmail: option(SHIPPED),
          patientSMS: option({
            subjectTemplate: "[testName]",
            messageTemplate: "Your results are ready.",
          }),
        }),
        systemDefault: NAMES_TEST,
      }),
    ).toBe(false);
    expect(
      patientNoticeDiscloses({
        config: config({
          patientSMS: option(SHIPPED),
          patientEmail: option({
            subjectTemplate: "[testName] is ready",
            messageTemplate: "Your results are ready.",
          }),
        }),
        systemDefault: SHIPPED,
      }),
      "an email subject is read",
    ).toBe(true);
  });
});

const renderEdit = () =>
  render(
    <MemoryRouter
      initialEntries={["/MasterListsPage/testNotificationConfig?testId=1"]}
    >
      <NotificationContext.Provider
        value={{
          notificationVisible: false,
          setNotificationVisible: vi.fn(),
          addNotification: vi.fn(),
        }}
      >
        <IntlProvider locale="en" messages={messages}>
          <Route path="/MasterListsPage/testNotificationConfig">
            <TestNotificationConfigEdit />
          </Route>
        </IntlProvider>
      </NotificationContext.Provider>
    </MemoryRouter>,
  );

const serve = (systemDefaultPayloadTemplate) =>
  getFromOpenElisServer.mockImplementation((url, callback) => {
    if (url.startsWith("/rest/TestNotificationConfig")) {
      return callback({
        config: config(),
        systemDefaultPayloadTemplate: {
          id: "7",
          type: "TEST_RESULT",
          ...systemDefaultPayloadTemplate,
        },
      });
    }
    if (url.startsWith("/rest/test-list")) {
      return callback([{ id: "1", value: "Test One" }]);
    }
    return callback([]);
  });

describe("Test Notifications disclosure warning", () => {
  beforeEach(() => {
    getFromOpenElisServer.mockReset();
  });

  it("stays hidden for the shipped notice and appears once a patient message names the test", async () => {
    serve(SHIPPED);
    renderEdit();
    await screen.findByText("Test One", {}, { timeout: 10000 });
    expect(
      screen.queryByTestId("patient-notice-disclosure-warning"),
    ).not.toBeInTheDocument();
    expect(document.body).toHaveTextContent(
      "[labName] : Name of this laboratory",
    );

    const messageFields = screen.getAllByLabelText("Message");
    fireEvent.change(messageFields[1], {
      target: { value: "Your [testName] result: [testResult]" },
    });

    expect(
      screen.getByTestId("patient-notice-disclosure-warning"),
    ).toHaveTextContent("Patients may see the test or its result");
  }, 30000);

  it("warns on a lab that kept a system default carrying the result", async () => {
    serve({
      subjectTemplate: "Lab results",
      messageTemplate: "[testName]: [testResult]",
    });
    renderEdit();

    expect(
      await screen.findByTestId(
        "patient-notice-disclosure-warning",
        {},
        { timeout: 10000 },
      ),
    ).toHaveTextContent(
      "Anyone who reads the patient's phone or email will see it.",
    );
  }, 30000);
});
