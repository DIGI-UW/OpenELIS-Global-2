import React from "react";
import { render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../languages/en.json";
import { OrderProvider, useOrderContext } from "./OrderContext";
import { useNewOrderReset } from "./useNewOrderReset";
import RequesterSection from "./steps/sections/RequesterSection";
import { ConfigurationContext } from "../layout/Layout";
import UserSessionDetailsContext from "../../UserSessionDetailsContext";

vi.mock("react-router-dom", () => ({
  useLocation: () => ({ pathname: "/order/clinical/enter", search: "" }),
  useHistory: () => ({ replace: vi.fn() }),
}));

vi.mock("../utils/Utils", async (importOriginal) => ({
  ...(await importOriginal()),
  getFromOpenElisServer: vi.fn((url, callback) => {
    if (url === "/rest/SamplePatientEntry") {
      callback({ currentDate: "12/08/2026", sampleOrderItems: {} });
    }
  }),
  postToOpenElisServerFullResponse: vi.fn(),
  putToOpenElisServer: vi.fn(),
}));

const STORAGE_KEY = "openelis.order.rememberedRequester";
const remembered = {
  referringSiteId: "9000100",
  referringSiteName: "CAMES MAN",
  providerId: "9000001",
  providerPersonId: "9000001",
  providerFirstName: "Optimus",
  providerLastName: "Prime",
};

let latest;

/** Hands the order context to the assertions after each render commits. */
const ContextProbe = () => {
  const context = useOrderContext();
  React.useEffect(() => {
    latest = context;
  });
  return null;
};

/** The Enter Order step as the clinical, environmental and vector steps wire it. */
const EnterStep = () => {
  useNewOrderReset("/order/clinical");
  const { orderData, setOrderData, seedOrderData } = useOrderContext();
  return (
    <>
      <RequesterSection
        orderData={orderData}
        setOrderData={setOrderData}
        seedOrderData={seedOrderData}
        isReadOnly={false}
        workflowType="clinical"
      />
      <ContextProbe />
    </>
  );
};

/** An order another step left in the context. */
const PreviousOrder = () => {
  const { seedOrderData } = useOrderContext();
  React.useEffect(() => {
    seedOrderData((prev) => ({
      ...prev,
      sampleOrderItems: {
        ...prev.sampleOrderItems,
        labNo: "PREV-1",
        referringSiteId: "55",
        referringSiteName: "Previous site",
      },
    }));
  }, [seedOrderData]);
  return <ContextProbe />;
};

const tree = (step) => (
  <UserSessionDetailsContext.Provider
    value={{ userSessionDetails: { authenticated: true } }}
  >
    <ConfigurationContext.Provider value={{ configurationProperties: {} }}>
      <IntlProvider locale="en" messages={messages}>
        <OrderProvider workflowType="clinical">{step}</OrderProvider>
      </IntlProvider>
    </ConfigurationContext.Provider>
  </UserSessionDetailsContext.Provider>
);

const renderNewOrder = () => render(tree(<EnterStep />));

// OGC-1239: the step clears the context for a new order when it mounts. That
// reset ran after the requester section had put the remembered site and
// requester on the order, so every new order opened without them.
describe("a new order and the remembered site and requester", () => {
  beforeEach(() => {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(remembered));
  });

  afterEach(() => {
    window.localStorage.removeItem(STORAGE_KEY);
  });

  it("opens with the remembered site and requester, ticked to be remembered again", async () => {
    renderNewOrder();

    await waitFor(() =>
      expect(latest.orderData.sampleOrderItems).toEqual(
        expect.objectContaining(remembered),
      ),
    );
    expect(latest.orderData.rememberSiteAndRequester).toBe(true);
    expect(screen.getByLabelText(/Remember this site and requester/)).toBe(
      document.getElementById("rememberSiteAndRequester"),
    );
    expect(document.getElementById("rememberSiteAndRequester")).toBeChecked();
  });

  it("is still an untouched order, with nothing unsaved", async () => {
    renderNewOrder();

    await waitFor(() =>
      expect(latest.orderData.sampleOrderItems.referringSiteId).toBe("9000100"),
    );
    expect(latest.isDirty).toBe(false);
  });

  it("replaces the site of the order the context still held", async () => {
    const { rerender } = render(tree(<PreviousOrder />));
    await waitFor(() =>
      expect(latest.orderData.sampleOrderItems.referringSiteId).toBe("55"),
    );

    rerender(tree(<EnterStep />));

    await waitFor(() =>
      expect(latest.orderData.sampleOrderItems).toEqual(
        expect.objectContaining(remembered),
      ),
    );
    expect(latest.orderData.sampleOrderItems.labNo || "").not.toBe("PREV-1");
  });

  it("opens empty when nothing is remembered", async () => {
    window.localStorage.removeItem(STORAGE_KEY);
    renderNewOrder();

    await waitFor(() =>
      expect(latest.orderData.currentDate).toBe("12/08/2026"),
    );
    expect(latest.orderData.sampleOrderItems.referringSiteId || "").toBe("");
    expect(latest.orderData.rememberSiteAndRequester).toBeFalsy();
  });
});
