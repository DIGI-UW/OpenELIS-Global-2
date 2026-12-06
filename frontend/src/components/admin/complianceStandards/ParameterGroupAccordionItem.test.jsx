import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { Accordion } from "@carbon/react";
import { describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import {
  getFromOpenElisServer,
  putToOpenElisServerFullResponse,
} from "../../utils/Utils";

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
import ParameterGroupAccordionItem from "./ParameterGroupAccordionItem";

const HIGH_LIMIT = {
  id: "1",
  testId: "580",
  parameterCode: "ECOLI",
  displayName: "E. coli",
  thresholdType: "MAXIMUM",
  maxValue: 0,
  units: "MPN/100 mL",
};

const renderGroup = () => {
  getFromOpenElisServer.mockImplementation((url, callback) =>
    callback(url.startsWith("/rest/compliance/thresholds") ? [HIGH_LIMIT] : []),
  );
  return render(
    <IntlProvider locale="en" messages={messages}>
      <NotificationContext.Provider
        value={{ setNotificationVisible: vi.fn(), addNotification: vi.fn() }}
      >
        <Accordion>
          <ParameterGroupAccordionItem
            standardId="66"
            group={{ id: "7", name: "Microbiological" }}
            standardSampleTypes={[]}
            onDelete={vi.fn()}
            onEdit={vi.fn()}
            onMoveUp={vi.fn()}
            onMoveDown={vi.fn()}
            canMoveUp={false}
            canMoveDown={false}
          />
        </Accordion>
      </NotificationContext.Provider>
    </IntlProvider>,
  );
};

describe("Parameter group: editing a linked test's limits (OGC-1682)", () => {
  it("keeps the form and the typed value, and shows the server's reason, when the update is refused", async () => {
    putToOpenElisServerFullResponse.mockImplementation((url, body, callback) =>
      callback({
        ok: false,
        status: 400,
        json: () =>
          Promise.resolve({
            status: 400,
            errors: { maxValue: "Maximum value cannot be negative" },
          }),
      }),
    );
    renderGroup();
    fireEvent.click(screen.getByRole("button", { name: /Microbiological/ }));
    fireEvent.click(await screen.findByRole("button", { name: "Edit limits" }));
    const upper = await waitFor(() => {
      const input = document.getElementById("mlt-ECOLI-MAXIMUM-upper");
      expect(input).not.toBeNull();
      return input;
    });
    fireEvent.change(upper, { target: { value: "-2" } });

    fireEvent.click(screen.getByRole("button", { name: /Save Limits/ }));

    expect(
      await screen.findByText("Maximum value cannot be negative"),
    ).toBeInTheDocument();
    expect(document.getElementById("mlt-ECOLI-MAXIMUM-upper")).toHaveValue(
      "-2",
    );
  });
});
