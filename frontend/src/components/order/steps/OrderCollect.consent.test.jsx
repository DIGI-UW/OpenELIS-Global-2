import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import { ConfigurationContext, NotificationContext } from "../../layout/Layout";
import OrderCollect from "./OrderCollect";

const order = { sampleOrderItems: {} };

vi.mock("../OrderContext", async (importOriginal) => ({
  ...(await importOriginal()),
  useWorkflowPrefix: () => "/order/clinical",
  useOrderContext: () => ({
    orderId: "",
    orderData: { sampleOrderItems: order.sampleOrderItems },
    samples: [{ sampleTypeId: "2", tests: [{ id: "1" }] }],
    setSamples: vi.fn(),
    seedSamples: vi.fn(),
    saveOrder: vi.fn().mockResolvedValue({}),
    markStepComplete: vi.fn(),
    isReadOnly: false,
    isEditMode: false,
    isLoading: false,
    testSampleAssignments: {},
    assignTestToSample: vi.fn(),
    removeTestFromSample: vi.fn(),
    updateSampleCollectionDetails: vi.fn(),
    fillSampleDefaults: vi.fn(),
    setOrderData: vi.fn(),
    labNumber: "DEV01260000000000290",
    storageSkipped: false,
    stageStorageSkipped: vi.fn(),
    sampleCheckEnabled: true,
  }),
}));

vi.mock("../OrderWorkflowLayout", () => ({
  default: ({ children }) => <div>{children}</div>,
}));

vi.mock("../api/sampleAcceptanceApi", () => ({
  getEnforcement: () => Promise.resolve({}),
}));
vi.mock("../api/sampleTypeRequestApi", () => ({
  getPendingRequests: () => Promise.resolve([]),
  convertRequestsToSamples: () => [],
}));
vi.mock("../../utils/Utils", async (importOriginal) => ({
  ...(await importOriginal()),
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerJsonResponse: vi.fn(),
}));

/**
 * Prepare Samples asks for informed consent only when there is a person to
 * give it. An EQA panel has none, so the step neither holds it for consent
 * (OGC-1483) nor asks for it (OGC-1239).
 */
describe("OrderCollect informed consent", () => {
  beforeEach(() => {
    order.sampleOrderItems = { labNo: "DEV01260000000000290" };
  });

  const renderCollect = () =>
    render(
      <IntlProvider locale="en" messages={messages}>
        <ConfigurationContext.Provider value={{ configurationProperties: {} }}>
          <NotificationContext.Provider
            value={{
              notificationVisible: false,
              setNotificationVisible: vi.fn(),
              addNotification: vi.fn(),
            }}
          >
            <MemoryRouter initialEntries={["/order/clinical/collect"]}>
              <OrderCollect />
            </MemoryRouter>
          </NotificationContext.Provider>
        </ConfigurationContext.Provider>
      </IntlProvider>,
    );

  it("asks for the patient's consent on an ordinary order", () => {
    renderCollect();

    expect(
      screen.getByText(messages["label.informedConsent.consentGiven"]),
    ).toBeInTheDocument();
  });

  it("does not ask for consent on an EQA panel", () => {
    order.sampleOrderItems = {
      ...order.sampleOrderItems,
      isEQASample: true,
      noPatientOverride: true,
      noPatientReasonCode: "EQA",
    };
    renderCollect();

    expect(
      screen.queryByText(messages["label.informedConsent.consentGiven"]),
    ).not.toBeInTheDocument();
  });
});
