import React from "react";
import { render, screen, fireEvent } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter, Route } from "react-router-dom";
import { vi } from "vitest";
import messages from "../../../../languages/en.json";
import ControlLotSetup from "../ControlLotSetup";
import {
  getFromOpenElisServer,
  postToOpenElisServerFullResponse,
} from "../../../utils/Utils";

vi.mock("../../../utils/Utils", () => ({
  displayDateToIso: () => "2030-12-31",
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerFullResponse: vi.fn(),
}));

const rollingLot = {
  id: 5,
  lotNumber: "LOT-5",
  productName: "Glucose control",
  controlLevel: "NORMAL",
  expirationDate: "2030-12-31T12:00:00Z",
  instrumentId: 7,
  testId: 42,
  status: "ACTIVE",
  qcFrequencyType: "DAILY",
  calculationMethod: "ROLLING",
  initialRunsCount: 50,
};

const renderSetup = (path) =>
  render(
    <MemoryRouter initialEntries={[path]}>
      <IntlProvider locale="en" messages={messages}>
        <Route
          path={[
            "/analyzers/qc/control-lots/new",
            "/analyzers/qc/control-lots/:id",
          ]}
          exact
          component={ControlLotSetup}
        />
      </IntlProvider>
    </MemoryRouter>,
  );

const setWindowSize = async (size) => {
  await userEvent.click(await screen.findByText("Configure"));
  await userEvent.click(screen.getByRole("radio", { name: /Rolling Window/ }));
  fireEvent.change(screen.getByLabelText("Window Size"), {
    target: { value: String(size) },
  });
  await userEvent.click(screen.getByTestId("statistics-config-save-button"));
};

const submittedPayload = async () => {
  await userEvent.click(screen.getByText("Save"));
  await waitFor(() =>
    expect(postToOpenElisServerFullResponse).toHaveBeenCalled(),
  );
  return JSON.parse(postToOpenElisServerFullResponse.mock.calls[0][1]);
};

describe("ControlLotSetup: rolling window size (#5210)", () => {
  beforeEach(() => {
    getFromOpenElisServer.mockReset();
    postToOpenElisServerFullResponse.mockReset();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url.includes("/rest/analyzer/analyzers")) {
        callback({ analyzers: [{ id: "7", name: "Cobas c111" }] });
      } else if (url.includes("ALL_TESTS")) {
        callback([{ id: "42", value: "Glucose" }]);
      } else if (url.includes("/rest/qc/controlLot/5")) {
        callback(rollingLot);
      }
    });
  });

  test("a new rolling lot sends its window size as the runs count", async () => {
    renderSetup("/analyzers/qc/control-lots/new");

    await userEvent.type(await screen.findByLabelText("Lot Number"), "LOT-NEW");
    await userEvent.type(screen.getByLabelText("Control Material"), "Control");
    await userEvent.click(screen.getByText("Select level"));
    await userEvent.click(await screen.findByText("Normal"));
    fireEvent.input(screen.getByLabelText("Expiration Date"), {
      target: { value: "12/31/2030" },
    });
    await userEvent.click(
      screen.getByText("Bench / no analyzer (manual method)"),
    );
    await userEvent.click(await screen.findByText("Cobas c111"));
    await userEvent.click(screen.getByText("Select test"));
    await userEvent.click(await screen.findByText("Glucose"));
    await setWindowSize(50);

    const payload = await submittedPayload();
    expect(payload.calculationMethod).toBe("ROLLING");
    expect(payload.initialRunsCount).toBe(50);
  });

  test("an existing rolling lot shows its saved window size", async () => {
    renderSetup("/analyzers/qc/control-lots/5");

    await userEvent.click(await screen.findByText("Configure"));

    expect(screen.getByLabelText("Window Size")).toHaveValue(50);
  });

  test("a changed window size on an existing rolling lot is the one saved", async () => {
    renderSetup("/analyzers/qc/control-lots/5");

    await setWindowSize(75);

    const payload = await submittedPayload();
    expect(payload.id).toBe("5");
    expect(payload.initialRunsCount).toBe(75);
  });
});
