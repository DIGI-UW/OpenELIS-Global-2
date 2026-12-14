import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";

const getFromOpenElisServerV2 = vi.fn();
const postToOpenElisServerJsonResponse = vi.fn();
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
  postToOpenElisServerJsonResponse: (...args) =>
    postToOpenElisServerJsonResponse(...args),
  putToOpenElisServer: vi.fn(),
  putToOpenElisServerJsonResponse: vi.fn(),
}));

import BoxDetails from "../BoxDetails";

const BOX = { id: 11, boxId: "BOX-2026-0001", state: "DRAFT" };

/**
 * A packed sample as the box contents endpoint answers it: the sample item's
 * own id, and the id of its row in the box, which is what removal names.
 */
const PACKED = {
  sampleItemId: "328",
  boxSampleItemId: 4,
  accessionNumber: "DEV01260000000000476",
  typeOfSample: "Serum",
  referralTests: [{ testName: "GPT/ALAT" }],
  receptionStatus: "PENDING",
};

const renderBox = async () => {
  getFromOpenElisServerV2.mockImplementation((url) => {
    if (url === `/rest/shipping-box/${BOX.id}`) return Promise.resolve(BOX);
    if (url === `/rest/box-sample/items/by-box/${BOX.id}`)
      return Promise.resolve([PACKED]);
    return Promise.resolve(null);
  });
  render(
    <IntlProvider locale="en" messages={messages}>
      <BoxDetails />
    </IntlProvider>,
  );
  return screen.findByText(PACKED.accessionNumber);
};

const removeThePackedSample = () => {
  const row = screen.getByText(PACKED.accessionNumber).closest("tr");
  fireEvent.click(within(row).getByRole("button", { name: "Remove" }));
  const dialog = screen.getByRole("dialog", { name: "Remove Sample" });
  fireEvent.click(within(dialog).getByRole("button", { name: /Remove/ }));
};

describe("BoxDetails: taking a sample out of a box", () => {
  beforeEach(() => {
    getFromOpenElisServerV2.mockReset();
    postToOpenElisServerJsonResponse.mockReset();
    addNotification.mockReset();
  });

  it("names the sample's place in the box, not the sample item", async () => {
    postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) =>
      cb({ success: true }),
    );
    await renderBox();

    removeThePackedSample();

    expect(postToOpenElisServerJsonResponse).toHaveBeenCalledWith(
      "/rest/box-sample/items/4/remove",
      expect.anything(),
      expect.any(Function),
    );
    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({ kind: "success" }),
    );
  });

  it("says why the server refused it", async () => {
    postToOpenElisServerJsonResponse.mockImplementation((url, body, cb) =>
      cb({ error: "Box sample item not found with ID: 4" }),
    );
    await renderBox();

    removeThePackedSample();

    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "error",
        message: "Box sample item not found with ID: 4",
      }),
    );
  });
});
