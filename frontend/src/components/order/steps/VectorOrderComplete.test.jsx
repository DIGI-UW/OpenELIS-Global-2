import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";

const { orderContextValue, locationMock, historyPush } = vi.hoisted(() => ({
  orderContextValue: {
    orderData: { sampleOrderItems: { labNo: "DEV-NEW" } },
    samples: [],
    resetOrder: vi.fn(),
    labNumber: "DEV-NEW",
    loadOrder: vi.fn(() => Promise.resolve()),
  },
  locationMock: { search: "?labNumber=DEV-DONE" },
  historyPush: vi.fn(),
}));

vi.mock("react-router-dom", () => ({
  useHistory: () => ({ push: historyPush }),
  useLocation: () => locationMock,
}));

vi.mock("../OrderContext", () => ({
  useOrderContext: () => orderContextValue,
}));

vi.mock("../../layout/Layout", () => ({
  NotificationContext: React.createContext({
    notificationVisible: false,
    setNotificationVisible: () => {},
    addNotification: () => {},
  }),
}));

vi.mock("../../common/CustomNotification", () => ({
  AlertDialog: () => null,
  NotificationKinds: { success: "success" },
}));

vi.mock("../OrderWorkflowLayout", () => ({
  default: ({ children }) => <div>{children}</div>,
}));

import VectorOrderComplete from "./VectorOrderComplete";

// OGC-1657 review: Back to the completion page after New Vector Order looked
// up the unsaved new lab number (a 404) before the order the address names.
describe("VectorOrderComplete", () => {
  it("loads the order its address names, not the unsaved one held", () => {
    render(
      <IntlProvider locale="en" messages={messages}>
        <VectorOrderComplete />
      </IntlProvider>,
    );

    expect(orderContextValue.loadOrder).toHaveBeenCalledWith("DEV-DONE", false);
    expect(orderContextValue.loadOrder).not.toHaveBeenCalledWith(
      "DEV-NEW",
      false,
    );
  });

  // Enter Order opens a new order itself when it is reached without one; a
  // reset here first made it reset again.
  it("opens Enter Order for a new vector order and leaves the reset to it", () => {
    render(
      <IntlProvider locale="en" messages={messages}>
        <VectorOrderComplete />
      </IntlProvider>,
    );

    fireEvent.click(
      screen.getByRole("button", {
        name: messages["vector.complete.newOrder"],
      }),
    );

    expect(historyPush).toHaveBeenCalledWith("/order/vector/enter");
    expect(orderContextValue.resetOrder).not.toHaveBeenCalled();
  });
});
