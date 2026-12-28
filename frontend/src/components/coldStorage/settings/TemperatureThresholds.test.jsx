import React from "react";
import { vi } from "vitest";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";
import { NotificationContext } from "../../layout/contexts";
import UserSessionDetailsContext from "../../../UserSessionDetailsContext";
import TemperatureThresholds from "./TemperatureThresholds";
import { fetchDevices, updateDeviceThresholds } from "../api";

vi.mock("../api", () => ({
  fetchDevices: vi.fn(),
  updateDeviceThresholds: vi.fn(),
}));

const renderFor = (roles) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <UserSessionDetailsContext.Provider
        value={{ userSessionDetails: { roles } }}
      >
        <NotificationContext.Provider
          value={{
            notificationVisible: false,
            setNotificationVisible: vi.fn(),
            addNotification: vi.fn(),
          }}
        >
          <TemperatureThresholds />
        </NotificationContext.Provider>
      </UserSessionDetailsContext.Provider>
    </IntlProvider>,
  );

const SAVE_BUTTON = "Save Threshold Configuration";

/**
 * PUT /devices/{id}/thresholds requires ADMIN while the /FreezerMonitoring
 * route also admits Reception, so Reception must reach a read-only panel
 * rather than a Save button that fails on click.
 */
describe("TemperatureThresholds save control by role", () => {
  beforeEach(() => {
    fetchDevices.mockResolvedValue([{ id: 1, name: "Freezer A" }]);
  });

  it("hides the save button from a non-admin", async () => {
    renderFor(["Reception"]);

    expect(await screen.findByText("Freezer A")).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: SAVE_BUTTON }),
    ).not.toBeInTheDocument();
  });

  it("shows the save button to a global administrator", async () => {
    renderFor(["Global Administrator"]);

    expect(await screen.findByText("Freezer A")).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: SAVE_BUTTON }),
    ).toBeInTheDocument();
  });
});

/**
 * Carbon mounts every Settings TabPanel eagerly, so an array method called on
 * a parsed error body here throws out of the whole /FreezerMonitoring tree.
 */
describe("TemperatureThresholds device fetch payloads", () => {
  it("renders the empty state when the device fetch resolves a non-array", async () => {
    fetchDevices.mockResolvedValue({
      status: 400,
      error: "Bad Request",
    });

    renderFor(["Global Administrator"]);

    expect(
      await screen.findByText("No Devices Configured"),
    ).toBeInTheDocument();
  });
});

describe("TemperatureThresholds zero values", () => {
  beforeEach(() => {
    updateDeviceThresholds.mockReset();
    updateDeviceThresholds.mockResolvedValue({ success: true });
    fetchDevices.mockResolvedValue([
      {
        id: 1,
        name: "Fridge A",
        targetTemperature: 0,
        warningThreshold: 2,
        criticalThreshold: 5,
        pollingIntervalSeconds: 60,
      },
    ]);
  });

  it("shows a saved 0 and saves it unchanged", async () => {
    renderFor(["Global Administrator"]);

    expect((await screen.findByLabelText(/Target Temperature/)).value).toBe(
      "0",
    );
    fireEvent.click(screen.getByRole("button", { name: SAVE_BUTTON }));

    expect(updateDeviceThresholds).toHaveBeenCalledWith(1, 0, 2, 5, 60);
    await screen.findByRole("button", { name: SAVE_BUTTON });
  });

  it("keeps a value that starts with 0 while it is typed", async () => {
    renderFor(["Global Administrator"]);
    const target = await screen.findByLabelText(/Target Temperature/);

    ["-4", "-0", "-0.5"].forEach((typed) => {
      fireEvent.change(target, { target: { value: typed } });
      expect(target.value).toBe(typed);
    });
    fireEvent.click(screen.getByRole("button", { name: SAVE_BUTTON }));

    expect(updateDeviceThresholds).toHaveBeenCalledWith(1, -0.5, 2, 5, 60);
    await screen.findByRole("button", { name: SAVE_BUTTON });
  });
});
