import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import { ConfigurationContext, NotificationContext } from "../../layout/Layout";
import EOrder from "../EOrder";

vi.mock("../../utils/Utils", () => ({ getFromOpenElisServer: vi.fn() }));

const eOrder = (overrides = {}) => ({
  id: "21",
  externalOrderId: "QA1239-PH17",
  labNo: "DEV01260000000000042",
  requestDateDisplay: "12/07/2026",
  patientLastName: "Eorder",
  patientFirstName: "Ada",
  status: "Entered",
  testName: "HIV-1 Viral Load",
  ...overrides,
});

const renderOrders = (eOrders) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <ConfigurationContext.Provider value={{ configurationProperties: {} }}>
        <NotificationContext.Provider
          value={{ setNotificationVisible: vi.fn(), addNotification: vi.fn() }}
        >
          <EOrder
            eOrders={eOrders}
            setEOrders={vi.fn()}
            paging={{ currentPage: 1, totalPages: 1 }}
            serverPageSize={20}
            loadPage={vi.fn()}
          />
        </NotificationContext.Provider>
      </ConfigurationContext.Provider>
    </IntlProvider>,
  );

// OGC-1239 A2/A3: Enter and Edit opened the retired Add Order screen, Enter
// with attemptAutoSave. Both now open the electronic order in the new order
// flow, filled in, and nothing is saved until the user saves.
describe("EOrder", () => {
  beforeEach(() => {
    vi.spyOn(window, "open").mockImplementation(() => null);
  });

  afterEach(() => {
    window.open.mockRestore();
  });

  it.each([["Enter Order"], ["Edit Order"]])(
    "%s opens the order in the new order flow with its lab number",
    (action) => {
      renderOrders([eOrder()]);

      fireEvent.click(screen.getByRole("button", { name: action }));

      expect(window.open).toHaveBeenCalledWith(
        "/order/clinical/enter?externalOrder=QA1239-PH17&labNo=DEV01260000000000042",
        "_blank",
      );
      expect(window.open.mock.calls[0][0]).not.toContain("attemptAutoSave");
    },
  );

  it("opens the order without a lab number when none was chosen", () => {
    renderOrders([eOrder({ labNo: "" })]);

    fireEvent.click(screen.getByRole("button", { name: "Enter Order" }));

    expect(window.open).toHaveBeenCalledWith(
      "/order/clinical/enter?externalOrder=QA1239-PH17",
      "_blank",
    );
  });
});
