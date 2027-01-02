import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";

const getFromOpenElisServerV2 = vi.fn();
const putToOpenElisServerFullResponse = vi.fn();
const addNotification = vi.fn();

vi.mock("react-router-dom", () => ({
  useParams: () => ({ boxId: "11" }),
}));
vi.mock("../../layout/Layout", () => ({
  NotificationContext: React.createContext({
    addNotification: (...args) => addNotification(...args),
  }),
}));
vi.mock("../../common/useInAppNavigation", () => ({ default: () => vi.fn() }));
vi.mock("../../common/CustomNotification", () => ({
  AlertDialog: () => null,
}));
vi.mock("../../common/PageBreadCrumb", () => ({ default: () => null }));
vi.mock("../ShipmentNavigation", () => ({ default: () => null }));
vi.mock("../SampleAssignmentModal", () => ({ default: () => null }));
vi.mock("../../eqa/EQABadge", () => ({ default: () => null }));
vi.mock("../utils/pdfGenerator", () => ({
  generateLabelPDF: vi.fn(),
  generateManifestPDF: vi.fn(),
}));
vi.mock("../../utils/Utils", () => ({
  getFromOpenElisServerV2: (...args) => getFromOpenElisServerV2(...args),
  postToOpenElisServerJsonResponse: vi.fn(),
  putToOpenElisServer: vi.fn(),
  putToOpenElisServerJsonResponse: vi.fn(),
  putToOpenElisServerFullResponse: (...args) =>
    putToOpenElisServerFullResponse(...args),
}));

import BoxDetails from "../BoxDetails";

const BOX = { id: 11, boxId: "BOX-2026-0002", state: "READY_TO_SEND" };

const openBox = (box) => {
  getFromOpenElisServerV2.mockImplementation((url) =>
    Promise.resolve(url === `/rest/shipping-box/${BOX.id}` ? box : []),
  );
  render(
    <IntlProvider locale="en" messages={messages}>
      <BoxDetails />
    </IntlProvider>,
  );
};

describe("BoxDetails: a box the server will not send", () => {
  beforeEach(() => {
    getFromOpenElisServerV2.mockReset();
    putToOpenElisServerFullResponse.mockReset();
    addNotification.mockReset();
  });

  it("names the samples whose referrals no longer wait for a specimen", async () => {
    getFromOpenElisServerV2.mockImplementation((url) => {
      if (url === `/rest/shipping-box/${BOX.id}`) return Promise.resolve(BOX);
      if (url === `/rest/box-sample/items/by-box/${BOX.id}`)
        return Promise.resolve([
          { sampleItemId: "1", boxSampleItemId: 4, accessionNumber: "12345" },
        ]);
      return Promise.resolve(null);
    });
    putToOpenElisServerFullResponse.mockImplementation((url, body, cb) =>
      cb({
        ok: false,
        status: 400,
        json: () =>
          Promise.resolve({
            messageKey: "shipment.error.boxHoldsUnshippableReferral",
            messageArgs: { accessionNumbers: "12345" },
          }),
      }),
    );
    render(
      <IntlProvider locale="en" messages={messages}>
        <BoxDetails />
      </IntlProvider>,
    );
    fireEvent.click(await screen.findByRole("button", { name: /Send Box/ }));
    const dialog = screen.getByRole("dialog", { name: "Send Box" });
    fireEvent.click(within(dialog).getByRole("button", { name: "Confirm" }));

    await waitFor(() =>
      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          kind: "error",
          message:
            "The box was not sent. These samples no longer wait to be shipped, so take them out first: 12345.",
        }),
      ),
    );
  });

  it("goes back to draft, where its samples can be taken out", async () => {
    openBox(BOX);
    fireEvent.click(
      await screen.findByRole("button", { name: "Back to Draft" }),
    );

    expect(putToOpenElisServerFullResponse).toHaveBeenCalledWith(
      "/rest/shipping-box/11/state?newState=DRAFT",
      null,
      expect.any(Function),
    );
  });
});

describe("BoxDetails: a sent box whose destination never answers", () => {
  beforeEach(() => {
    getFromOpenElisServerV2.mockReset();
    putToOpenElisServerFullResponse.mockReset();
  });

  it("lets the sender confirm the delivery", async () => {
    openBox({ ...BOX, state: "SENT", inbound: false });
    fireEvent.click(
      await screen.findByRole("button", { name: "Confirm Delivery" }),
    );
    const dialog = screen.getByRole("dialog", { name: "Confirm Delivery" });
    fireEvent.click(within(dialog).getByRole("button", { name: "Confirm" }));

    expect(putToOpenElisServerFullResponse).toHaveBeenCalledWith(
      "/rest/shipping-box/11/confirm-delivery",
      null,
      expect.any(Function),
    );
  });

  it.each([
    ["an inbound box", { inbound: true }],
    ["an EQA box", { inbound: false, eqaCycleId: 5 }],
  ])("does not offer it for %s", async (_, fields) => {
    openBox({ ...BOX, state: "SENT", ...fields });
    await screen.findByRole("button", { name: /Resend Manifest/ });

    expect(
      screen.queryByRole("button", { name: "Confirm Delivery" }),
    ).not.toBeInTheDocument();
  });
});
