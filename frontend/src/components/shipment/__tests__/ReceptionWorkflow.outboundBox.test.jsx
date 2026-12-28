import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";

const getFromOpenElisServerV2 = vi.fn();
const postToOpenElisServerFullResponse = vi.fn();

vi.mock("react-router-dom", () => ({
  useHistory: () => ({ push: vi.fn() }),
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

const scan = (box) => {
  getFromOpenElisServerV2.mockImplementation((url) => {
    if (url === "/rest/shipping-box/incoming") return Promise.resolve([]);
    if (url.startsWith("/rest/shipping-box/by-box-id/"))
      return Promise.resolve(box);
    if (url.startsWith("/rest/box-sample/items/by-box/"))
      return Promise.resolve([
        { boxSampleItemId: 5, accessionNumber: "DEV0100009" },
      ]);
    return Promise.resolve(null);
  });
  postToOpenElisServerFullResponse.mockImplementation((url, body, cb) =>
    cb({ ok: true, json: () => Promise.resolve([]) }),
  );
  render(
    <IntlProvider locale="en" messages={messages}>
      <ReceptionWorkflow />
    </IntlProvider>,
  );
  fireEvent.change(screen.getByLabelText(/Box ID \/ Barcode/i), {
    target: { value: box.boxId },
  });
  fireEvent.click(screen.getByRole("button", { name: /Scan Box/i }));
};

describe("Reception: a box this lab sent", () => {
  beforeEach(() => {
    getFromOpenElisServerV2.mockReset();
    postToOpenElisServerFullResponse.mockReset();
  });

  test("is refused, offers no reception controls and is not reconciled", async () => {
    scan({ id: 42, boxId: "BOX-OUT1", state: "SENT", inbound: false });

    expect(
      await screen.findByText(
        "Box BOX-OUT1 was sent by this laboratory, so only its destination can receive it.",
      ),
    ).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: /Confirm Reception/i }),
    ).toBeNull();
    expect(postToOpenElisServerFullResponse).not.toHaveBeenCalledWith(
      "/rest/box-sample/items/reconcile-shipment/42",
      expect.anything(),
      expect.anything(),
    );
  });

  test("an inbound box still opens for reception", async () => {
    scan({ id: 43, boxId: "BOX-IN1", state: "SENT", inbound: true });

    expect(
      await screen.findByRole("button", { name: /Confirm Reception/i }),
    ).toBeInTheDocument();
  });
});
