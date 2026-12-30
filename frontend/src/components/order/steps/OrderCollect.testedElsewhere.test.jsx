import React from "react";
import { render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import { ConfigurationContext, NotificationContext } from "../../layout/Layout";
import OrderCollect from "./OrderCollect";

const { order, listTestedElsewhere } = vi.hoisted(() => ({
  order: { orderId: "" },
  listTestedElsewhere: vi.fn(() => Promise.resolve([])),
}));

vi.mock("../OrderContext", async (importOriginal) => ({
  ...(await importOriginal()),
  useWorkflowPrefix: () => "/order/clinical",
  useOrderContext: () => ({
    orderId: order.orderId,
    orderData: { sampleOrderItems: { labNo: "DEV01260000000000500" } },
    samples: [{ sampleTypeId: "2", tests: [{ id: "1", name: "Creatinine" }] }],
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
    labNumber: order.orderId ? "DEV01260000000000500" : null,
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
vi.mock("../api/orderEntryCleanupApi", async (importOriginal) => ({
  ...(await importOriginal()),
  listTestedElsewhere,
}));
vi.mock("../../utils/Utils", async (importOriginal) => ({
  ...(await importOriginal()),
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerJsonResponse: vi.fn(),
}));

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

/**
 * Prepare Samples asked the server which tests another laboratory reported
 * for an order that was not saved yet, and the server answered 400 because no
 * order had that lab number. Tested elsewhere belongs to a saved order.
 */
describe("OrderCollect tested elsewhere", () => {
  beforeEach(() => {
    listTestedElsewhere.mockClear();
  });

  it("asks nothing about an order that is not saved yet", async () => {
    order.orderId = "";
    renderCollect();

    expect((await screen.findAllByText("Creatinine")).length).toBeGreaterThan(
      0,
    );
    expect(listTestedElsewhere).not.toHaveBeenCalled();
  });

  it("reads the marks of a saved order", async () => {
    order.orderId = "77";
    renderCollect();

    await waitFor(() =>
      expect(listTestedElsewhere).toHaveBeenCalledWith("DEV01260000000000500"),
    );
  });
});
