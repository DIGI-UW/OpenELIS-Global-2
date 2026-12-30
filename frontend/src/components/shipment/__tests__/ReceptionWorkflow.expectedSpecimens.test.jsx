import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";

const push = vi.fn();
const getFromOpenElisServerV2 = vi.fn();
const postToOpenElisServerFullResponse = vi.fn();

vi.mock("react-router-dom", () => ({
  useHistory: () => ({ push }),
  useLocation: () => ({ pathname: "/SampleShipment/receive", search: "" }),
}));
vi.mock("../../layout/Layout", () => ({
  NotificationContext: React.createContext({ addNotification: vi.fn() }),
}));
vi.mock("../../common/CustomNotification", () => ({
  AlertDialog: () => null,
}));
vi.mock("../../common/PageBreadCrumb", () => ({ default: () => null }));
vi.mock("../ShipmentNavigation", () => ({ default: () => null }));
vi.mock("../../utils/Utils", () => ({
  getFromOpenElisServerV2: (...args) => getFromOpenElisServerV2(...args),
  postToOpenElisServerFullResponse: (...args) =>
    postToOpenElisServerFullResponse(...args),
  putToOpenElisServer: vi.fn(),
}));

import ReceptionWorkflow from "../ReceptionWorkflow";

const BOX = { id: 41, boxId: "BOX-RC01", state: "IN_TRANSIT" };

/**
 * The box's declared specimens as the reconcile answers them: one whose order
 * has not been accepted yet, one accepted and saved on Enter Order but whose
 * samples are not prepared, so nothing can go in the box yet (OGC-1239: the
 * retired Add Order screen made the samples in the same save).
 */
const EXPECTED = [
  {
    specimenUuid: "s-1",
    typeDisplay: "Serum",
    externalOrderNumber: "ORD-PENDING",
    status: "PENDING",
  },
  {
    specimenUuid: "s-2",
    typeDisplay: "Plasma",
    externalOrderNumber: "ORD-ENTERED",
    status: "ENTERED",
    labNumber: "DEV01260000000000345",
  },
];

const renderScanned = async () => {
  getFromOpenElisServerV2.mockImplementation((url) => {
    if (url === "/rest/shipping-box/incoming") return Promise.resolve([]);
    if (url.startsWith("/rest/shipping-box/by-box-id/"))
      return Promise.resolve(BOX);
    if (url.startsWith("/rest/box-sample/items/by-box/"))
      return Promise.resolve([]);
    return Promise.resolve(null);
  });
  postToOpenElisServerFullResponse.mockImplementation((url, body, cb) => {
    if (url === `/rest/box-sample/items/reconcile-shipment/${BOX.id}`) {
      cb({ ok: true, json: () => Promise.resolve(EXPECTED) });
    }
  });
  render(
    <IntlProvider locale="en" messages={messages}>
      <ReceptionWorkflow />
    </IntlProvider>,
  );
  fireEvent.change(screen.getByLabelText(/Box ID \/ Barcode/i), {
    target: { value: BOX.boxId },
  });
  fireEvent.click(screen.getByRole("button", { name: /Scan Box/i }));
  return screen.findByText("ORD-ENTERED");
};

const rowOf = (orderNumber) => screen.getByText(orderNumber).closest("tr");

describe("Reception: specimens declared in a box", () => {
  beforeEach(() => {
    push.mockReset();
    getFromOpenElisServerV2.mockReset();
    postToOpenElisServerFullResponse.mockReset();
  });

  test("an order not accepted yet is accepted on Enter Order", async () => {
    await renderScanned();

    const row = within(rowOf("ORD-PENDING"));
    expect(row.getByText("Awaiting acceptance")).toBeInTheDocument();
    fireEvent.click(row.getByRole("button", { name: /Accept Sample/i }));

    expect(push).toHaveBeenCalledWith(
      "/order/clinical/enter?externalOrder=ORD-PENDING",
    );
  });

  test("an order entered but not prepared says so and opens its Prepare Samples step", async () => {
    await renderScanned();

    const row = within(rowOf("ORD-ENTERED"));
    expect(row.getByText("Samples not prepared")).toBeInTheDocument();
    expect(
      row.getByText("Entered as DEV01260000000000345"),
    ).toBeInTheDocument();
    expect(row.queryByRole("button", { name: /Accept Sample/i })).toBeNull();
    fireEvent.click(row.getByRole("button", { name: /Prepare samples/i }));

    expect(push).toHaveBeenCalledWith(
      "/order/clinical/collect?order=DEV01260000000000345",
    );
  });
});
