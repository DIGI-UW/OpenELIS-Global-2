import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import messages from "../../languages/en.json";

// An incoming environmental order has no patient. Submit used to delete the
// order's domain from the live form, so a failed save turned the wizard into a
// clinical order: the Patient Info step came back and its required fields kept
// Submit disabled, leaving no way to retry.

const { utilsMock } = vi.hoisted(() => ({
  utilsMock: {
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServerFormData: vi.fn(),
    postToOpenElisServerJsonResponse: vi.fn(),
    resolveApiErrorMessage: vi.fn(() => "Service unavailable"),
  },
}));
vi.mock("../utils/Utils", () => utilsMock);

vi.mock("../layout/Layout", () => ({
  NotificationContext: React.createContext({
    notificationVisible: false,
    setNotificationVisible: vi.fn(),
    addNotification: vi.fn(),
  }),
  ConfigurationContext: React.createContext({
    configurationProperties: {
      ACCEPT_EXTERNAL_ORDERS: "true",
      AUTOFILL_COLLECTION_DATE: "false",
    },
  }),
}));

vi.mock("../common/CustomNotification", () => ({
  AlertDialog: () => <div />,
  NotificationKinds: { success: "success", error: "error" },
}));

// Stands in for the Add Order step: the user fills the lab number and site.
vi.mock("./AddOrder", () => ({
  default: ({ setOrderFormValues }) => (
    <button
      onClick={() =>
        setOrderFormValues((prev) => ({
          ...prev,
          sampleOrderItems: {
            ...prev.sampleOrderItems,
            labNo: "DEV01260000000000600",
            referringSiteId: "1",
          },
        }))
      }
    >
      Fill order
    </button>
  ),
}));
vi.mock("./PatientInfo", () => ({ default: () => <div /> }));
// Stands in for the Add Sample step: the user picks a sample type and a test.
vi.mock("./AddSample", () => ({
  default: ({ setSamples }) => (
    <button
      onClick={() =>
        setSamples([
          {
            index: 0,
            sampleTypeId: "2",
            sampleXML: { collectionDate: "", collectionTime: "" },
            tests: [{ id: "5" }],
            panels: [],
            referralItems: [],
          },
        ])
      }
    >
      Add test
    </button>
  ),
}));
vi.mock("./OrderEntryAdditionalQuestions", () => ({ default: () => <div /> }));
vi.mock("./OrderSuccessMessage", () => ({ default: () => <div /> }));
vi.mock("../eqa/EQASampleEntry", () => ({ default: () => <div /> }));
vi.mock("../eqa/EQAOrderForm", () => ({
  default: () => <div />,
  eqaReceiptNoteMissing: () => false,
  eqaSchemeMissing: () => false,
}));
vi.mock("../common/PageBreadCrumb", () => ({ default: () => <div /> }));

import Index from "./Index";

const environmentalReferral = () => ({
  fieldmessage: {
    message: "valid",
    formfield: { order: { domain: "E", sampleTypes: "" } },
  },
});

describe("incoming environmental order", () => {
  it("can be submitted again after a failed save", async () => {
    window.history.pushState({}, "", "/SamplePatientEntry?ID=EORD5254");
    global.fetch = vi.fn(() =>
      Promise.resolve({ json: () => Promise.resolve(environmentalReferral()) }),
    );
    utilsMock.postToOpenElisServerJsonResponse.mockImplementation(
      (url, body, callback) =>
        setTimeout(() => callback({ statusCode: 503 }), 0),
    );

    render(
      <MemoryRouter>
        <IntlProvider locale="en" messages={messages}>
          <Index />
        </IntlProvider>
      </MemoryRouter>,
    );

    fireEvent.click(await screen.findByRole("button", { name: "Next" }));
    fireEvent.click(screen.getByRole("button", { name: "Add test" }));
    fireEvent.click(screen.getByRole("button", { name: "Next" }));
    await screen.findByText(
      "Add a lab number and a requesting site before saving.",
    );
    fireEvent.click(screen.getByRole("button", { name: "Fill order" }));
    const submit = screen.getByRole("button", { name: "Submit" });
    await waitFor(() => expect(submit).toBeEnabled());

    fireEvent.click(submit);
    expect(utilsMock.postToOpenElisServerJsonResponse).toHaveBeenCalledTimes(1);
    const sent = JSON.parse(
      utilsMock.postToOpenElisServerJsonResponse.mock.calls[0][1],
    );
    expect(sent.sampleOrderItems).not.toHaveProperty("domain");

    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(screen.queryByText("Patient Info")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Submit" })).toBeEnabled();
  });
});
