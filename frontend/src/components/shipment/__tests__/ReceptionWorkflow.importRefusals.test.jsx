import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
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

describe("Reception: importing consignments", () => {
  test("lists each refused box with its reason", async () => {
    getFromOpenElisServerV2.mockResolvedValue([]);
    postToOpenElisServerFullResponse.mockImplementation((url, body, cb) =>
      cb({
        ok: true,
        json: () =>
          Promise.resolve({
            imported: 1,
            failures: [
              {
                boxId: "BOX-BAD",
                messageKey: "shipment.import.error.temperatureTooLong",
                messageArgs: { boxId: "BOX-BAD", max: "50" },
              },
              {
                boxId: "BOX-DUP",
                messageKey: "shipment.import.error.boxIdTaken",
                messageArgs: { boxId: "BOX-DUP" },
              },
            ],
          }),
      }),
    );
    render(
      <IntlProvider locale="en" messages={messages}>
        <ReceptionWorkflow />
      </IntlProvider>,
    );

    fireEvent.click(screen.getByRole("button", { name: /Import from FHIR/i }));

    expect(
      await screen.findByText(
        "Box BOX-BAD was not imported: its temperature is longer than 50 characters.",
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByText(
        "Box BOX-DUP was not imported: this laboratory already has a box with that ID.",
      ),
    ).toBeInTheDocument();
  });

  test("clears the last import's refusals when the next import fails", async () => {
    getFromOpenElisServerV2.mockResolvedValue([]);
    postToOpenElisServerFullResponse
      .mockImplementationOnce((url, body, cb) =>
        cb({
          ok: true,
          json: () =>
            Promise.resolve({
              imported: 0,
              failures: [
                {
                  boxId: "BOX-DUP",
                  messageKey: "shipment.import.error.boxIdTaken",
                  messageArgs: { boxId: "BOX-DUP" },
                },
              ],
            }),
        }),
      )
      .mockImplementationOnce((url, body, cb) => cb({ ok: false }));
    render(
      <IntlProvider locale="en" messages={messages}>
        <ReceptionWorkflow />
      </IntlProvider>,
    );
    const importButton = screen.getByRole("button", {
      name: /Import from FHIR/i,
    });
    fireEvent.click(importButton);
    await screen.findByText(/^Box BOX-DUP was not imported/);

    await waitFor(() => expect(importButton).toBeEnabled());
    fireEvent.click(importButton);

    await waitFor(() =>
      expect(
        screen.queryByText(/^Box BOX-DUP was not imported/),
      ).not.toBeInTheDocument(),
    );
  });

  test("says when no Site Organization is set", async () => {
    getFromOpenElisServerV2.mockResolvedValue([]);
    postToOpenElisServerFullResponse.mockImplementation((url, body, cb) =>
      cb({
        ok: true,
        json: () =>
          Promise.resolve({
            imported: 0,
            failures: [],
            siteOrganizationMissing: true,
          }),
      }),
    );
    render(
      <IntlProvider locale="en" messages={messages}>
        <ReceptionWorkflow />
      </IntlProvider>,
    );

    fireEvent.click(screen.getByRole("button", { name: /Import from FHIR/i }));

    expect(
      await screen.findByText(
        "No Site Organization is set in Shipment Settings, so this laboratory cannot tell which boxes are addressed to it. Set one to import only the boxes sent here.",
      ),
    ).toBeInTheDocument();
  });
});
