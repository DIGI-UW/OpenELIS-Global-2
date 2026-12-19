import React from "react";
import { render } from "@testing-library/react";
import "@testing-library/jest-dom";
import { vi } from "vitest";

const { orderContextValue, currentLocation, historyMock } = vi.hoisted(() => ({
  orderContextValue: {
    resetOrder: vi.fn(),
    isEditMode: false,
    orderSession: null,
    orderId: null,
    labNumber: null,
  },
  currentLocation: {
    pathname: "/order/clinical/enter",
    search: "",
    state: undefined,
  },
  historyMock: { replace: vi.fn() },
}));

vi.mock("react-router-dom", () => ({
  useLocation: () => currentLocation,
  useHistory: () => historyMock,
}));

vi.mock("./OrderContext", () => ({
  useOrderContext: () => orderContextValue,
}));

import {
  OrderEntryContext,
  requestsNewOrder,
  useNewOrderReset,
} from "./useNewOrderReset";

const Probe = ({ workflowPrefix }) => {
  const isNewOrder = useNewOrderReset(workflowPrefix);
  return <span data-testid="is-new-order">{String(isNewOrder)}</span>;
};

const mountAt = (
  pathname,
  search,
  workflowPrefix = "/order/clinical",
  state = undefined,
) => {
  currentLocation.pathname = pathname;
  currentLocation.search = search;
  currentLocation.state = state;
  return render(<Probe workflowPrefix={workflowPrefix} />);
};

describe("useNewOrderReset", () => {
  beforeEach(() => {
    orderContextValue.resetOrder.mockClear();
    orderContextValue.isEditMode = false;
    orderContextValue.orderSession = null;
    orderContextValue.orderId = null;
    orderContextValue.labNumber = null;
    historyMock.replace.mockClear();
  });

  // OrderEntryStep resets a new order before the step mounts, so the step's
  // sections never see the previous order; a second reset here would come
  // after they had.
  it("takes a new order from OrderEntryStep without resetting it again", () => {
    currentLocation.pathname = "/order/clinical/enter";
    currentLocation.search = "";
    currentLocation.state = undefined;
    const { getByTestId } = render(
      <OrderEntryContext.Provider value={true}>
        <Probe workflowPrefix="/order/clinical" />
      </OrderEntryContext.Provider>,
    );

    expect(getByTestId("is-new-order")).toHaveTextContent("true");
    expect(orderContextValue.resetOrder).not.toHaveBeenCalled();
  });

  it("takes a continued order from OrderEntryStep, whatever the address says", () => {
    currentLocation.pathname = "/order/clinical/enter";
    currentLocation.search = "";
    currentLocation.state = undefined;
    const { getByTestId } = render(
      <OrderEntryContext.Provider value={false}>
        <Probe workflowPrefix="/order/clinical" />
      </OrderEntryContext.Provider>,
    );

    expect(getByTestId("is-new-order")).toHaveTextContent("false");
    expect(orderContextValue.resetOrder).not.toHaveBeenCalled();
  });

  // The order is saved only at the end of Enter Order, so going to the next
  // step and back carried no lab number and the form was emptied.
  it("keeps the unsaved order a step navigation returns to", () => {
    orderContextValue.orderSession = "order-in-progress";

    const { getByTestId } = mountAt("/order/clinical/enter", "", undefined, {
      orderSession: "order-in-progress",
    });

    expect(orderContextValue.resetOrder).not.toHaveBeenCalled();
    expect(getByTestId("is-new-order")).toHaveTextContent("false");
  });

  it("starts a new order when the navigation names an order the form no longer holds", () => {
    orderContextValue.orderSession = "order-in-progress";

    mountAt("/order/clinical/enter", "", undefined, {
      orderSession: "an-earlier-order",
    });

    expect(orderContextValue.resetOrder).toHaveBeenCalledTimes(1);
  });

  it("starts a new order when the form holds no order yet", () => {
    const { getByTestId } = mountAt("/order/clinical/enter", "", undefined, {
      orderSession: null,
    });

    expect(orderContextValue.resetOrder).toHaveBeenCalledTimes(1);
    expect(getByTestId("is-new-order")).toHaveTextContent("true");
  });

  it("marks its page in the browser history with the order, so Back returns to it", () => {
    orderContextValue.orderSession = "order-in-progress";

    mountAt("/order/clinical/enter", "?eqa=true");

    expect(historyMock.replace).toHaveBeenCalledWith(
      expect.objectContaining({
        pathname: "/order/clinical/enter",
        search: "?eqa=true",
        state: { orderSession: "order-in-progress" },
      }),
    );
  });

  it("leaves a page that already names the order alone", () => {
    orderContextValue.orderSession = "order-in-progress";

    mountAt("/order/clinical/enter", "", undefined, {
      orderSession: "order-in-progress",
    });

    expect(historyMock.replace).not.toHaveBeenCalled();
  });

  // From a new order, Back to a saved order loads it into the form, which keeps
  // the new order's session; Forward then returned to the new order's address
  // showing the saved order, so a reload there opened a new order.
  it("names the saved order it holds in an address that names none", () => {
    orderContextValue.orderSession = "order-in-progress";
    orderContextValue.orderId = "841";
    orderContextValue.labNumber = "DEV01260000000000841";

    mountAt("/order/environmental/enter", "", "/order/environmental", {
      orderSession: "order-in-progress",
    });

    expect(historyMock.replace).toHaveBeenCalledWith(
      expect.objectContaining({
        pathname: "/order/environmental/enter",
        search: "?order=DEV01260000000000841",
        state: { orderSession: "order-in-progress" },
      }),
    );
  });

  it("leaves an address that names the saved order alone", () => {
    orderContextValue.orderSession = "order-in-progress";
    orderContextValue.orderId = "841";
    orderContextValue.labNumber = "DEV01260000000000841";

    mountAt(
      "/order/environmental/enter",
      "?order=DEV01260000000000841",
      "/order/environmental",
      { orderSession: "order-in-progress" },
    );

    expect(historyMock.replace).not.toHaveBeenCalled();
  });

  it("does not name the lab number of an order not saved yet", () => {
    orderContextValue.orderSession = "order-in-progress";
    orderContextValue.labNumber = "DEV01260000000000900";

    mountAt("/order/environmental/enter", "", "/order/environmental", {
      orderSession: "order-in-progress",
    });

    expect(historyMock.replace).not.toHaveBeenCalled();
  });

  it("marks nothing while the form holds no order", () => {
    mountAt("/order/clinical/enter", "");

    expect(historyMock.replace).not.toHaveBeenCalled();
  });

  it("clears the previous order when the step is entered without an order", () => {
    const { getByTestId } = mountAt("/order/clinical/enter", "");

    expect(orderContextValue.resetOrder).toHaveBeenCalledTimes(1);
    expect(getByTestId("is-new-order")).toHaveTextContent("true");
  });

  // OGC-1201 AR: edit mode outlives the step that set it, so pressing Edit and
  // then re-entering the step from the side navigation used to carry the
  // previous order's lab number and patient onto a brand-new form.
  it("still clears the previous order while edit mode is on", () => {
    orderContextValue.isEditMode = true;

    mountAt("/order/clinical/enter", "");

    expect(orderContextValue.resetOrder).toHaveBeenCalledTimes(1);
  });

  it("keeps the order the URL addresses", () => {
    const { getByTestId } = mountAt("/order/clinical/enter", "?order=LAB-1");

    expect(orderContextValue.resetOrder).not.toHaveBeenCalled();
    expect(getByTestId("is-new-order")).toHaveTextContent("false");
  });

  // The barcode scanner pushes ?labNumber=, which the clinical and vector
  // steps used to ignore — a scanned order was reset on arrival.
  it("keeps an order addressed by the barcode scanner's labNumber", () => {
    mountAt("/order/clinical/enter", "?labNumber=LAB-2");

    expect(orderContextValue.resetOrder).not.toHaveBeenCalled();
  });

  it("clears an order parameter carried in from another workflow", () => {
    mountAt(
      "/order/environmental/enter",
      "?order=LAB-3",
      "/order/environmental",
    );
    expect(orderContextValue.resetOrder).not.toHaveBeenCalled();

    orderContextValue.resetOrder.mockClear();
    mountAt("/order/clinical/enter", "?order=LAB-3", "/order/environmental");

    expect(orderContextValue.resetOrder).toHaveBeenCalledTimes(1);
  });
});

describe("requestsNewOrder", () => {
  const enter = (search = "", state = undefined) => ({
    pathname: "/order/clinical/enter",
    search,
    state,
  });

  it("is a link that opens Enter Order without an order", () => {
    expect(
      requestsNewOrder(enter(), "PUSH", "/order/clinical", "held-order"),
    ).toBe(true);
  });

  it("is not a step change within the order the form holds", () => {
    expect(
      requestsNewOrder(
        enter("", { orderSession: "held-order" }),
        "PUSH",
        "/order/clinical",
        "held-order",
      ),
    ).toBe(false);
  });

  it("is not a navigation that names an order", () => {
    expect(
      requestsNewOrder(
        enter("?order=LAB-4"),
        "PUSH",
        "/order/clinical",
        "held-order",
      ),
    ).toBe(false);
  });

  it("is a link to the page already shown, which replaces it", () => {
    expect(
      requestsNewOrder(enter(), "REPLACE", "/order/clinical", "held-order"),
    ).toBe(true);
  });

  it("is not the form marking its page, even with an order it held before", () => {
    expect(
      requestsNewOrder(
        enter("", { orderSession: "earlier-order" }),
        "REPLACE",
        "/order/clinical",
        "held-order",
      ),
    ).toBe(false);
  });

  it("is not the browser moving through its history", () => {
    expect(
      requestsNewOrder(enter(), "POP", "/order/clinical", "held-order"),
    ).toBe(false);
  });
});
