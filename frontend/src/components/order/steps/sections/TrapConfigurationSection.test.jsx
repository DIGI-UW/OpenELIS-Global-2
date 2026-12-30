import React, { useEffect, useState } from "react";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { IntlProvider } from "react-intl";
import { ConfigurationContext } from "../../../layout/Layout";
import messages from "../../../../languages/en.json";

const { getFromOpenElisServer } = vi.hoisted(() => ({
  getFromOpenElisServer: vi.fn(),
}));

vi.mock("../../../utils/Utils", () => ({ getFromOpenElisServer }));

import TrapConfigurationSection from "./TrapConfigurationSection";

const TRAP_TYPES = {
  M: [
    { id: 1, name: "BG-Sentinel" },
    { id: 2, name: "CDC light trap" },
  ],
  L: [
    { id: 2, name: "CDC light trap" },
    { id: 3, name: "Ovitrap" },
  ],
};

let latest;

const Harness = ({ samples, fields = {}, isReadOnly = false }) => {
  const [orderData, setOrderData] = useState({
    sampleOrderItems: { environmentalFields: fields },
  });
  useEffect(() => {
    latest = orderData.sampleOrderItems.environmentalFields;
  });
  return (
    <TrapConfigurationSection
      orderData={orderData}
      setOrderData={setOrderData}
      samples={samples}
      isReadOnly={isReadOnly}
    />
  );
};

const sectionTree = (props) => (
  <IntlProvider locale="en" messages={messages}>
    <ConfigurationContext.Provider
      value={{
        configurationProperties: { DEFAULT_DATE_LOCALE: "en-US" },
      }}
    >
      <Harness {...props} />
    </ConfigurationContext.Provider>
  </IntlProvider>
);

const renderSection = (props) => render(sectionTree(props));

const trapTypeOptions = () =>
  within(screen.getByLabelText("Trap Type"))
    .getAllByRole("option")
    .map((option) => option.textContent)
    .filter(Boolean);

describe("TrapConfigurationSection (OGC-777)", () => {
  beforeEach(() => {
    latest = undefined;
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      const sampleTypeId = new URL(url, "http://x").searchParams.get(
        "sampleTypeId",
      );
      callback(TRAP_TYPES[sampleTypeId] || []);
    });
  });

  it("offers the trap types of every chosen sample type, once each", async () => {
    renderSection({ samples: [{ sampleTypeId: "M" }, { sampleTypeId: "L" }] });

    expect(await screen.findByText("Ovitrap")).toBeInTheDocument();
    expect(trapTypeOptions()).toEqual([
      "BG-Sentinel",
      "CDC light trap",
      "Ovitrap",
    ]);
    expect(getFromOpenElisServer).toHaveBeenCalledTimes(2);
  });

  it("drops the trap type when the sample types chosen no longer offer it", async () => {
    const fields = { vecTrapTypeId: "1" };
    const { rerender } = renderSection({
      samples: [{ sampleTypeId: "M" }],
      fields,
    });
    expect(await screen.findByText("BG-Sentinel")).toBeInTheDocument();
    expect(screen.getByLabelText("Trap Type")).toHaveValue("1");

    rerender(
      sectionTree({
        samples: [{ sampleTypeId: "M" }, { sampleTypeId: "L" }],
        fields,
      }),
    );
    expect(await screen.findByText("Ovitrap")).toBeInTheDocument();
    expect(latest.vecTrapTypeId).toBe("1");

    rerender(sectionTree({ samples: [{ sampleTypeId: "L" }], fields }));
    await vi.waitFor(() => expect(latest.vecTrapTypeId).toBe(""));
    expect(screen.getByLabelText("Trap Type")).toHaveValue("");
    expect(trapTypeOptions()).toEqual(["CDC light trap", "Ovitrap"]);
  });

  it("still shows a stored trap type the list no longer offers", async () => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/admin/vector/trap-types/7") {
        callback({ id: 7, name: "Old CDC trap", active: false });
        return;
      }
      const sampleTypeId = new URL(url, "http://x").searchParams.get(
        "sampleTypeId",
      );
      callback(TRAP_TYPES[sampleTypeId] || []);
    });

    renderSection({
      samples: [{ sampleTypeId: "M" }],
      fields: { vecTrapTypeId: "7" },
    });

    expect(
      await screen.findByText("Old CDC trap (no longer offered)"),
    ).toBeInTheDocument();
    expect(screen.getByLabelText("Trap Type")).toHaveValue("7");
    expect(latest.vecTrapTypeId).toBe("7");
  });

  it("keeps a recorded trap type the earlier sample types did not offer either", async () => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/admin/vector/trap-types/7") {
        callback({ id: 7, name: "Old CDC trap", active: false });
        return;
      }
      const sampleTypeId = new URL(url, "http://x").searchParams.get(
        "sampleTypeId",
      );
      callback(TRAP_TYPES[sampleTypeId] || []);
    });
    const fields = { vecTrapTypeId: "7" };
    const { rerender } = renderSection({
      samples: [{ sampleTypeId: "M" }],
      fields,
    });
    expect(
      await screen.findByText("Old CDC trap (no longer offered)"),
    ).toBeInTheDocument();

    rerender(
      sectionTree({
        samples: [{ sampleTypeId: "M" }, { sampleTypeId: "L" }],
        fields,
      }),
    );
    expect(await screen.findByText("Ovitrap")).toBeInTheDocument();
    await new Promise((resolve) => setTimeout(resolve, 0));

    expect(latest.vecTrapTypeId).toBe("7");
    expect(screen.getByLabelText("Trap Type")).toHaveValue("7");
    expect(
      screen.getByText("Old CDC trap (no longer offered)"),
    ).toBeInTheDocument();
  });

  it("keeps the recorded trap type, named plainly, when the trap list cannot load", async () => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/admin/vector/trap-types/1") {
        callback({ id: 1, name: "BG-Sentinel", active: true });
        return;
      }
      callback(undefined);
    });

    renderSection({
      samples: [{ sampleTypeId: "M" }],
      fields: { vecTrapTypeId: "1" },
    });

    expect(
      await screen.findByText(
        "The trap type list could not be loaded. The recorded trap type is kept.",
      ),
    ).toBeInTheDocument();
    expect(await screen.findByText("BG-Sentinel")).toBeInTheDocument();
    expect(screen.queryByText(/no longer offered/)).not.toBeInTheDocument();
    expect(screen.getByLabelText("Trap Type")).toHaveValue("1");
    expect(latest.vecTrapTypeId).toBe("1");
  });

  it("keeps the recorded trap type when the new sample type's list cannot load", async () => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/admin/vector/trap-types/1") {
        callback({ id: 1, name: "BG-Sentinel", active: true });
        return;
      }
      const sampleTypeId = new URL(url, "http://x").searchParams.get(
        "sampleTypeId",
      );
      callback(sampleTypeId === "M" ? TRAP_TYPES.M : undefined);
    });
    const fields = { vecTrapTypeId: "1" };
    const { rerender } = renderSection({
      samples: [{ sampleTypeId: "M" }],
      fields,
    });
    expect(await screen.findByText("BG-Sentinel")).toBeInTheDocument();

    rerender(sectionTree({ samples: [{ sampleTypeId: "L" }], fields }));
    expect(
      await screen.findByText(
        "The trap type list could not be loaded. The recorded trap type is kept.",
      ),
    ).toBeInTheDocument();
    await new Promise((resolve) => setTimeout(resolve, 0));

    expect(latest.vecTrapTypeId).toBe("1");
    expect(screen.getByLabelText("Trap Type")).toHaveValue("1");
  });

  it("asks the trap type only once a sample type is chosen", () => {
    renderSection({ samples: [{ sampleTypeId: "" }] });

    expect(screen.getByLabelText("Trap Type")).toBeDisabled();
    expect(getFromOpenElisServer).not.toHaveBeenCalled();
  });

  it("keeps every trap detail on the order, once for the whole collection", async () => {
    const user = userEvent.setup();
    renderSection({ samples: [{ sampleTypeId: "M" }, { sampleTypeId: "L" }] });

    await user.selectOptions(
      await screen.findByLabelText("Trap Type"),
      "BG-Sentinel",
    );
    await user.type(screen.getByLabelText("Lure"), "BG-Lure");
    await user.type(screen.getByLabelText("Traps Deployed"), "4");
    await user.type(screen.getByLabelText("Nights Deployed"), "2");
    await user.type(screen.getByLabelText("Storage Temperature"), "-20");

    expect(latest).toMatchObject({
      vecTrapTypeId: "1",
      vecLure: "BG-Lure",
      vecTrapCount: "4",
      vecTrapNights: "2",
      vecStorageTemperatureC: "-20",
    });
    expect(screen.getAllByLabelText("Trap Type")).toHaveLength(1);
  });

  it("asks the time only once the date is known, and joins the two", async () => {
    const user = userEvent.setup();
    const { unmount } = renderSection({
      samples: [{ sampleTypeId: "M" }],
      fields: { vecDeploymentStart: "" },
    });
    expect(screen.getByLabelText("Start time")).toBeDisabled();
    unmount();

    renderSection({
      samples: [{ sampleTypeId: "M" }],
      fields: { vecDeploymentStart: "2026-01-13" },
    });
    const time = screen.getByLabelText("Start time");
    expect(time).toBeEnabled();
    await user.type(time, "6:05");

    expect(latest.vecDeploymentStart).toBe("2026-01-13T06:05");
  });

  it("marks a time that does not read as one", () => {
    renderSection({
      samples: [{ sampleTypeId: "M" }],
      fields: { vecDeploymentStart: "2026-01-13T25:99" },
    });

    expect(
      screen.getByText("Enter the time as hh:mm, from 00:00 to 23:59."),
    ).toBeInTheDocument();
  });

  it("warns, without refusing, about a deployment that ends before it starts", () => {
    renderSection({
      samples: [{ sampleTypeId: "M" }],
      fields: {
        vecDeploymentStart: "2026-01-15T06:00",
        vecDeploymentEnd: "2026-01-13T06:00",
      },
    });

    expect(
      screen.getByText(
        "Deployment end is before deployment start. Check both before saving.",
      ),
    ).toBeInTheDocument();
  });

  it("warns when only one end of the deployment is known", () => {
    renderSection({
      samples: [{ sampleTypeId: "M" }],
      fields: { vecDeploymentStart: "2026-01-15T06:00" },
    });

    expect(
      screen.getByText(/Only one end of the deployment is filled in/),
    ).toBeInTheDocument();
  });

  it("warns about a storage temperature outside the usual range", () => {
    renderSection({
      samples: [{ sampleTypeId: "M" }],
      fields: { vecStorageTemperatureC: "-90" },
    });

    expect(
      screen.getByText(
        "Outside the usual storage range of -80 to 40 °C. Check the value.",
      ),
    ).toBeInTheDocument();
  });

  it("shows no warning for an ordinary deployment", () => {
    renderSection({
      samples: [{ sampleTypeId: "M" }],
      fields: {
        vecDeploymentStart: "2026-01-13T06:00",
        vecDeploymentEnd: "2026-01-15T06:00",
        vecStorageTemperatureC: "-20",
      },
    });

    expect(screen.queryByRole("status")).not.toBeInTheDocument();
    expect(screen.queryByText(/usual storage range/)).not.toBeInTheDocument();
  });
});
