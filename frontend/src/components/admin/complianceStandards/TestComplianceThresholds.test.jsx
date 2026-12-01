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
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServerJsonResponse: vi.fn(),
    deleteFromOpenElisServer: vi.fn(),
  };
});

import { NotificationContext } from "../../layout/Layout";
import {
  deleteFromOpenElisServer,
  getFromOpenElisServer,
} from "../../utils/Utils";
import TestComplianceThresholds from "./TestComplianceThresholds";

const linkedThreshold = {
  id: "th-9",
  parameterCode: "PH",
  displayName: "pH",
  thresholdType: "MAXIMUM",
  maxValue: 8.5,
  units: "pH",
  group: {
    id: "pg-1",
    name: "Chemical",
    standard: {
      id: "std-1",
      name: "PP 22",
      status: "ACTIVE",
      effectiveDate: "2026-01-01",
    },
  },
};

const renderThresholds = (notification) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <NotificationContext.Provider value={notification}>
        <TestComplianceThresholds embeddedTestId="10" />
      </NotificationContext.Provider>
    </IntlProvider>,
  );

describe("TestComplianceThresholds unlink handling", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/compliance/test-catalog") {
        callback([{ id: 10, value: "pH", code: "PH" }]);
        return;
      }
      if (url === "/rest/tests/10/compliance-thresholds") {
        callback([linkedThreshold]);
        return;
      }
      callback([]);
    });
  });

  const triggerUnlink = () => {
    fireEvent.click(screen.getByRole("button", { name: "Unlink" }));
    const dialog = screen.getByRole("dialog", {
      name: messages["compliance.testEditor.unlinkHeading"],
    });
    fireEvent.click(within(dialog).getByRole("button", { name: /Unlink/ }));
  };

  it("reports success when deleteFromOpenElisServer returns 204", () => {
    const addNotification = vi.fn();
    deleteFromOpenElisServer.mockImplementation((_url, callback) =>
      callback(204),
    );
    renderThresholds({ setNotificationVisible: vi.fn(), addNotification });

    triggerUnlink();
    expect(deleteFromOpenElisServer).toHaveBeenCalledWith(
      "/rest/compliance/thresholds/th-9",
      expect.any(Function),
    );
    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "success",
        message: messages["compliance.threshold.unlinked"],
      }),
    );
  });

  it.each([409, 0])(
    "reports error when deleteFromOpenElisServer returns %s",
    (status) => {
      const addNotification = vi.fn();
      deleteFromOpenElisServer.mockImplementation((_url, callback) =>
        callback(status),
      );
      renderThresholds({ setNotificationVisible: vi.fn(), addNotification });

      triggerUnlink();
      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          kind: "error",
          message: messages["compliance.threshold.unlinkError"],
        }),
      );
    },
  );
});
