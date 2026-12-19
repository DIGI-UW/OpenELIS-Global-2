import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";

vi.mock("../../utils/Utils", async () => {
  const actual = await vi.importActual("../../utils/Utils");
  return {
    ...actual,
    getFromOpenElisServer: vi.fn((url, callback) => callback([])),
    postToOpenElisServerJsonResponse: vi.fn(),
    putToOpenElisServer: vi.fn(),
    putToOpenElisServerFullResponse: vi.fn(),
    deleteFromOpenElisServer: vi.fn(),
    deleteFromOpenElisServerFullResponse: vi.fn(),
  };
});

import {
  deleteFromOpenElisServerFullResponse,
  getFromOpenElisServer,
} from "../../utils/Utils";
import { NotificationContext } from "../../layout/Layout";
import StandardForm from "./StandardForm";

const renderForm = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <NotificationContext.Provider
        value={{ setNotificationVisible: vi.fn(), addNotification: vi.fn() }}
      >
        <StandardForm isNew onSaved={vi.fn()} onCancel={vi.fn()} />
      </NotificationContext.Provider>
    </IntlProvider>,
  );

describe("Add Compliance Standard (OGC-1615 walk)", () => {
  it("marks every field Save needs as required", () => {
    const errors = vi.spyOn(console, "error");
    const { container } = renderForm();
    expect(
      errors.mock.calls.some(([message]) =>
        String(message).includes("Failed %s type"),
      ),
    ).toBe(false);
    errors.mockRestore();

    const marked = Array.from(container.querySelectorAll(".requiredlabel")).map(
      (marker) => marker.parentElement.textContent.replace(" *", "").trim(),
    );
    expect(marked).toEqual(
      expect.arrayContaining([
        expect.stringMatching(/Standard Name/),
        expect.stringMatching(/Issuing Body/),
        expect.stringMatching(/Regulation/),
        expect.stringMatching(/Version/),
        expect.stringMatching(/Effective Date/),
        expect.stringMatching(/Country/),
      ]),
    );
    expect(marked).toHaveLength(6);
    const announced = Array.from(
      container.querySelectorAll('[aria-required="true"]'),
    ).map((input) => input.id);
    expect(announced).toEqual(
      expect.arrayContaining([
        "std-name",
        "std-issuing-body",
        "std-reg-number",
        "std-version",
      ]),
    );
    expect(announced).toHaveLength(6);
  });

  it("takes a typed effective date without the calendar", () => {
    renderForm();
    for (const [label, value] of [
      ["Standard Name", "Water"],
      ["Issuing Body", "Ministry"],
      [/Regulation/, "PP-1"],
      ["Version", "2026"],
    ]) {
      fireEvent.change(screen.getByRole("textbox", { name: label }), {
        target: { value },
      });
    }
    fireEvent.change(screen.getByRole("combobox", { name: /Country/ }), {
      target: { value: "Uganda" },
    });
    const save = screen.getByRole("button", { name: "Save" });
    expect(save).toBeDisabled();

    fireEvent.change(screen.getByRole("textbox", { name: /Effective Date/ }), {
      target: { value: "2026-01-01" },
    });

    expect(save).toBeEnabled();
  });
});

describe("Edit Compliance Standard: deleting a parameter group (OGC-1682)", () => {
  const STANDARD = {
    id: "66",
    name: "National Drinking Water Quality Standard",
    issuingBody: "Ministry",
    regulationNumber: "NDWQS",
    version: "1",
    countryRegion: "Test",
    status: "ACTIVE",
    effectiveDate: "2026-01-01",
    sampleTypes: [],
  };
  const GROUP = { id: "7", name: "Spare group", sortOrder: 1 };

  const renderStandard = (deleteResponse) => {
    getFromOpenElisServer.mockImplementation((url, callback) =>
      callback(url.endsWith("/parameter-groups") ? [GROUP] : []),
    );
    deleteFromOpenElisServerFullResponse.mockImplementation((url, callback) =>
      callback(deleteResponse),
    );
    const addNotification = vi.fn();
    render(
      <IntlProvider locale="en" messages={messages}>
        <NotificationContext.Provider
          value={{ setNotificationVisible: vi.fn(), addNotification }}
        >
          <StandardForm
            standard={STANDARD}
            isNew={false}
            onSaved={vi.fn()}
            onCancel={vi.fn()}
          />
        </NotificationContext.Provider>
      </IntlProvider>,
    );
    return addNotification;
  };

  const deleteSpareGroup = async () => {
    fireEvent.click(await screen.findByRole("button", { name: /Spare group/ }));
    const item = screen
      .getAllByRole("listitem")
      .find((candidate) => within(candidate).queryByText("Spare group"));
    fireEvent.click(within(item).getByRole("button", { name: /Delete$/ }));
    fireEvent.click(
      within(
        await screen.findByRole("dialog", { name: "Delete Parameter Group" }),
      ).getByRole("button", { name: /Delete$/ }),
    );
  };

  it("drops the group and says so when the server deleted it", async () => {
    const addNotification = renderStandard({ ok: true, status: 204 });

    await deleteSpareGroup();

    await waitFor(() =>
      expect(screen.queryByRole("button", { name: /Spare group/ })).toBeNull(),
    );
    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({ kind: "success" }),
    );
  });

  it("keeps the group and says so when the request did not reach the server", async () => {
    const addNotification = renderStandard(undefined);

    await deleteSpareGroup();

    await waitFor(() =>
      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({ kind: "error" }),
      ),
    );
    expect(
      screen.getByRole("button", { name: /Spare group/ }),
    ).toBeInTheDocument();
  });

  it("keeps the group and gives the server's reason when the server refuses", async () => {
    const reason =
      "Cannot delete parameter group while thresholds reference it. Remove the thresholds first.";
    const addNotification = renderStandard({
      ok: false,
      status: 409,
      json: () => Promise.resolve({ error: reason }),
    });

    await deleteSpareGroup();

    await waitFor(() =>
      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({ kind: "error", message: reason }),
      ),
    );
    expect(
      screen.getByRole("button", { name: /Spare group/ }),
    ).toBeInTheDocument();
  });

  it("shows the tests the server found linked when it refuses the delete", async () => {
    let linkedRows = [];
    renderStandard();
    getFromOpenElisServer.mockImplementation((url, callback) =>
      callback(
        url.endsWith("/parameter-groups")
          ? [GROUP]
          : url.startsWith("/rest/compliance/thresholds")
            ? linkedRows
            : [],
      ),
    );
    deleteFromOpenElisServerFullResponse.mockImplementation((url, callback) => {
      linkedRows = [
        {
          id: "69",
          testId: "437",
          parameterCode: "PB",
          displayName: "Lead",
          thresholdType: "MAXIMUM",
          maxValue: 4,
          units: "mg/L",
        },
      ];
      callback({
        ok: false,
        status: 409,
        json: () =>
          Promise.resolve({
            error:
              "Cannot delete parameter group while thresholds reference it. Remove the thresholds first.",
          }),
      });
    });

    await deleteSpareGroup();

    const heading = screen.getByRole("button", { name: /Spare group/ });
    expect(
      await within(heading).findByText("1 test", { exact: true }),
    ).toBeInTheDocument();
    expect(screen.getByText("Lead", { exact: true })).toBeInTheDocument();
  });
});
