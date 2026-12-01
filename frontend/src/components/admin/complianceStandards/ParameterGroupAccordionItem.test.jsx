import React from "react";
import { Accordion } from "@carbon/react";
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
    putToOpenElisServerFullResponse: vi.fn(),
    deleteFromOpenElisServer: vi.fn(),
  };
});

import { NotificationContext } from "../../layout/Layout";
import {
  deleteFromOpenElisServer,
  getFromOpenElisServer,
} from "../../utils/Utils";
import ParameterGroupAccordionItem from "./ParameterGroupAccordionItem";

const thresholdRow = {
  id: "th-1",
  testId: 10,
  testName: "pH",
  parameterCode: "PH",
  thresholdType: "RANGE",
  minValue: 6.5,
  maxValue: 8.5,
  units: "pH",
};

const renderItem = (notification) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <NotificationContext.Provider value={notification}>
        <Accordion>
          <ParameterGroupAccordionItem
            standardId="std-1"
            group={{ id: "pg-1", name: "Chemical", sortOrder: 1 }}
            standardSampleTypes={["Water"]}
          />
        </Accordion>
      </NotificationContext.Provider>
    </IntlProvider>,
  );

describe("ParameterGroupAccordionItem unlink handling", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url.startsWith("/rest/compliance/thresholds?groupId=")) {
        callback([thresholdRow]);
        return;
      }
      callback([]);
    });
  });

  const triggerUnlink = () => {
    fireEvent.click(screen.getByRole("button", { name: "Remove from group" }));
    const dialog = screen.getByRole("dialog", {
      name: messages["compliance.linkedTest.unlinkHeading"],
    });
    fireEvent.click(within(dialog).getByRole("button", { name: /Remove/ }));
  };

  it("reports success when deleteFromOpenElisServer returns 204", async () => {
    const addNotification = vi.fn();
    deleteFromOpenElisServer.mockImplementation((_url, callback) =>
      callback(204),
    );
    renderItem({ setNotificationVisible: vi.fn(), addNotification });

    triggerUnlink();
    await vi.waitFor(() => {
      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          kind: "success",
          message: messages["compliance.linkedTest.unlinked"],
        }),
      );
    });
    expect(deleteFromOpenElisServer).toHaveBeenCalledWith(
      "/rest/compliance/thresholds/th-1",
      expect.any(Function),
    );
  });

  it.each([409, 0])(
    "reports error when deleteFromOpenElisServer returns %s",
    async (status) => {
      const addNotification = vi.fn();
      deleteFromOpenElisServer.mockImplementation((_url, callback) =>
        callback(status),
      );
      renderItem({ setNotificationVisible: vi.fn(), addNotification });

      triggerUnlink();
      await vi.waitFor(() => {
        expect(addNotification).toHaveBeenCalledWith(
          expect.objectContaining({
            kind: "error",
            message: messages["compliance.linkedTest.unlinkError"],
          }),
        );
      });
    },
  );
});
