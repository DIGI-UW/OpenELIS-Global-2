import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { beforeEach, describe, expect, it, vi } from "vitest";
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
  };
});

import { NotificationContext } from "../../layout/Layout";
import {
  deleteFromOpenElisServer,
  getFromOpenElisServer,
} from "../../utils/Utils";
import StandardForm from "./StandardForm";

const renderForm = (
  props = {},
  notification = { setNotificationVisible: vi.fn(), addNotification: vi.fn() },
) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <NotificationContext.Provider value={notification}>
        <StandardForm isNew onSaved={vi.fn()} onCancel={vi.fn()} {...props} />
      </NotificationContext.Provider>
    </IntlProvider>,
  );

describe("Add Compliance Standard (OGC-1615 walk)", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    getFromOpenElisServer.mockImplementation((_url, callback) => callback([]));
  });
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

describe("StandardForm parameter group deletion", () => {
  const existingStandard = {
    id: "std-1",
    name: "PP 22",
    issuingBody: "Ministry",
    regulationNumber: "PP-22",
    version: "2026",
    countryRegion: "Uganda",
    effectiveDate: "2026-01-01",
    sampleTypes: ["Water"],
    parameterGroups: [{ id: "pg-1", name: "Physical", sortOrder: 1 }],
  };

  beforeEach(() => {
    vi.clearAllMocks();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/compliance/standards/std-1/parameter-groups") {
        callback(existingStandard.parameterGroups);
        return;
      }
      callback([]);
    });
  });

  const triggerDeleteGroup = () => {
    fireEvent.click(screen.getByRole("button", { name: /Physical/ }));
    fireEvent.click(
      screen.getAllByRole("button", {
        name: new RegExp(messages["compliance.parameterGroup.deleteBtn"]),
      })[0],
    );
    const dialog = screen.getByRole("dialog", {
      name: messages["compliance.parameterGroup.deleteHeading"],
    });
    fireEvent.click(
      within(dialog).getByRole("button", {
        name: new RegExp(messages["label.button.delete"]),
      }),
    );
  };

  it("removes group and shows success toast when deleteFromOpenElisServer returns 204", () => {
    const addNotification = vi.fn();
    deleteFromOpenElisServer.mockImplementation((_url, callback) =>
      callback(204),
    );
    renderForm(
      { isNew: false, standard: existingStandard },
      { setNotificationVisible: vi.fn(), addNotification },
    );

    expect(
      screen.getByRole("button", { name: /Physical/ }),
    ).toBeInTheDocument();
    triggerDeleteGroup();

    expect(deleteFromOpenElisServer).toHaveBeenCalledWith(
      "/rest/compliance/standards/std-1/parameter-groups/pg-1",
      expect.any(Function),
    );
    expect(
      screen.queryByRole("button", { name: /Physical/ }),
    ).not.toBeInTheDocument();
    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "success",
        message: messages["compliance.parameterGroup.deleted"],
      }),
    );
  });

  it.each([409, 0])(
    "keeps group and shows error toast when deleteFromOpenElisServer returns %s",
    (status) => {
      const addNotification = vi.fn();
      deleteFromOpenElisServer.mockImplementation((_url, callback) =>
        callback(status),
      );
      renderForm(
        { isNew: false, standard: existingStandard },
        { setNotificationVisible: vi.fn(), addNotification },
      );

      triggerDeleteGroup();

      expect(
        screen.getByRole("button", { name: /Physical/ }),
      ).toBeInTheDocument();
      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          kind: "error",
          message: messages["compliance.parameterGroup.deleteError"],
        }),
      );
    },
  );
});
