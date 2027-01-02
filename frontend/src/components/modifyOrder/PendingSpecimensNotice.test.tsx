import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../languages/en.json";
import PendingSpecimensNotice from "./PendingSpecimensNotice";

vi.mock("../utils/Utils", async (importOriginal) => ({
  ...(await importOriginal<typeof import("../utils/Utils")>()),
  getFromOpenElisServer: vi.fn(),
}));

import { getFromOpenElisServer } from "../utils/Utils";

const mockGet = vi.mocked(getFromOpenElisServer);

const LAB_NUMBER = "DEV01260000000000412";

const serumRequest = {
  id: "68",
  typeOfSampleName: "Serum",
  requestedTestNames: "Creatinine",
  requestedPanelNames: "",
  status: "REQUESTED",
};

const serve = ({ order, pending }: { order: object; pending: object[] }) =>
  mockGet.mockImplementation((url, callback) => {
    if (url.startsWith("/rest/order/search")) {
      callback(order);
    } else if (url.startsWith("/rest/sample-type-requests/sample/")) {
      callback(pending);
    }
  });

const renderNotice = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <PendingSpecimensNotice labNumber={LAB_NUMBER} />
    </IntlProvider>,
  );

describe("Modify Order: specimens the order asks for that are not prepared yet", () => {
  beforeEach(() => {
    mockGet.mockReset();
  });

  it("lists each requested specimen with its tests", async () => {
    serve({
      order: { id: "286", workflowType: "clinical", labNumber: LAB_NUMBER },
      pending: [
        serumRequest,
        {
          id: "69",
          typeOfSampleName: "Whole Blood",
          requestedTestNames: "Hemoglobin",
          requestedPanelNames: "NFS",
          status: "REQUESTED",
        },
      ],
    });

    renderNotice();

    const notice = await screen.findByTestId("modify-order-pending-specimens");
    expect(notice).toHaveTextContent("Samples requested, not prepared yet");
    expect(notice).toHaveTextContent("Serum: Creatinine");
    expect(notice).toHaveTextContent("Whole Blood: NFS, Hemoglobin");
    expect(getFromOpenElisServer).toHaveBeenCalledWith(
      "/rest/sample-type-requests/sample/286/pending",
      expect.any(Function),
    );
  });

  it("links to the order's Enter Order and Prepare Samples steps", async () => {
    serve({
      order: { id: "286", workflowType: "clinical", labNumber: LAB_NUMBER },
      pending: [serumRequest],
    });

    renderNotice();

    expect(
      await screen.findByRole("link", { name: "Enter Order" }),
    ).toHaveAttribute("href", `/order/clinical/enter?order=${LAB_NUMBER}`);
    expect(
      screen.getByRole("link", { name: "Prepare Samples" }),
    ).toHaveAttribute("href", `/order/clinical/collect?order=${LAB_NUMBER}`);
  });

  it("says nothing when every requested specimen is prepared", async () => {
    serve({
      order: { id: "285", workflowType: "clinical", labNumber: LAB_NUMBER },
      pending: [],
    });

    renderNotice();

    await vi.waitFor(() =>
      expect(getFromOpenElisServer).toHaveBeenCalledWith(
        "/rest/sample-type-requests/sample/285/pending",
        expect.any(Function),
      ),
    );
    expect(
      screen.queryByTestId("modify-order-pending-specimens"),
    ).not.toBeInTheDocument();
  });

  it("says nothing for an order the order flow does not know", () => {
    serve({ order: {}, pending: [serumRequest] });

    renderNotice();

    expect(
      screen.queryByTestId("modify-order-pending-specimens"),
    ).not.toBeInTheDocument();
    expect(getFromOpenElisServer).toHaveBeenCalledTimes(1);
  });
});
