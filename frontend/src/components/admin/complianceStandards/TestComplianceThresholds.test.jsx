import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import {
  getFromOpenElisServer,
  postToOpenElisServerJsonResponse,
} from "../../utils/Utils";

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
import TestComplianceThresholds from "./TestComplianceThresholds";

const ANSWERS = {
  "/rest/compliance/test-catalog": [
    { id: "580", value: "E. coli", code: "ECOLI", resultType: "numeric" },
  ],
  "/rest/compliance/test-catalog/with-compliance": [],
  "/rest/tests/580/compliance-thresholds": [],
  "/rest/compliance/standards": [
    {
      id: "66",
      name: "National Drinking Water Quality Standard",
      regulationNumber: "NDWQS",
      status: "ACTIVE",
    },
  ],
  "/rest/compliance/standards/66/parameter-groups": [
    { id: "7", name: "Microbiological" },
  ],
};

const renderEditor = () => {
  getFromOpenElisServer.mockImplementation((url, callback) =>
    callback(ANSWERS[url] ?? []),
  );
  return render(
    <IntlProvider locale="en" messages={messages}>
      <NotificationContext.Provider
        value={{ setNotificationVisible: vi.fn(), addNotification: vi.fn() }}
      >
        <TestComplianceThresholds embeddedTestId="580" />
      </NotificationContext.Provider>
    </IntlProvider>,
  );
};

const saveHighLimit = async (upper) => {
  fireEvent.click(await screen.findByRole("button", { name: /Add Threshold/ }));
  fireEvent.change(await screen.findByLabelText("Compliance standard"), {
    target: { value: "66" },
  });
  fireEvent.change(await screen.findByLabelText("Parameter group"), {
    target: { value: "7" },
  });
  const highLimit = await waitFor(() => {
    const box = document.getElementById("mlt-ECOLI-MAXIMUM");
    expect(box).not.toBeNull();
    return box;
  });
  fireEvent.click(highLimit);
  fireEvent.change(document.getElementById("mlt-ECOLI-MAXIMUM-upper"), {
    target: { value: upper },
  });
  fireEvent.click(screen.getByRole("button", { name: /Save Limits/ }));
};

describe("Compliance tab: a refused threshold row (OGC-1682)", () => {
  it("shows the server's reason for the refused field on the row", async () => {
    postToOpenElisServerJsonResponse.mockImplementation((url, body, callback) =>
      callback({
        status: 400,
        errors: { maxValue: "Maximum value cannot be negative" },
      }),
    );
    renderEditor();

    await saveHighLimit("-1");

    expect(
      await screen.findByText("Maximum value cannot be negative"),
    ).toBeInTheDocument();
    expect(
      screen.queryByText(messages["compliance.threshold.saveError"]),
    ).not.toBeInTheDocument();
  });

  it("after a partial save, Save Limits again sends only the rows that were refused", async () => {
    postToOpenElisServerJsonResponse.mockImplementation((url, body, callback) =>
      callback(
        JSON.parse(body).thresholdType === "MINIMUM" &&
          Number(JSON.parse(body).minValue) < 0
          ? {
              status: 400,
              errors: { minValue: "Minimum value cannot be negative" },
            }
          : { id: "902" },
      ),
    );
    postToOpenElisServerJsonResponse.mockClear();
    renderEditor();
    fireEvent.click(
      await screen.findByRole("button", { name: /Add Threshold/ }),
    );
    fireEvent.change(await screen.findByLabelText("Compliance standard"), {
      target: { value: "66" },
    });
    fireEvent.change(await screen.findByLabelText("Parameter group"), {
      target: { value: "7" },
    });
    await waitFor(() =>
      expect(document.getElementById("mlt-ECOLI-MAXIMUM")).not.toBeNull(),
    );
    fireEvent.click(document.getElementById("mlt-ECOLI-MAXIMUM"));
    fireEvent.change(document.getElementById("mlt-ECOLI-MAXIMUM-upper"), {
      target: { value: "0" },
    });
    fireEvent.click(document.getElementById("mlt-ECOLI-MINIMUM"));
    fireEvent.change(document.getElementById("mlt-ECOLI-MINIMUM-lower"), {
      target: { value: "-1" },
    });
    fireEvent.click(screen.getByRole("button", { name: /Save Limits/ }));
    expect(
      await screen.findByText("Minimum value cannot be negative"),
    ).toBeInTheDocument();
    const firstTry = postToOpenElisServerJsonResponse.mock.calls
      .map(([, body]) => JSON.parse(body).thresholdType)
      .sort();
    postToOpenElisServerJsonResponse.mockClear();

    fireEvent.change(document.getElementById("mlt-ECOLI-MINIMUM-lower"), {
      target: { value: "0" },
    });
    fireEvent.click(screen.getByRole("button", { name: /Save Limits/ }));
    await waitFor(() =>
      expect(postToOpenElisServerJsonResponse).toHaveBeenCalled(),
    );

    expect(firstTry).toEqual(["MAXIMUM", "MINIMUM"]);
    expect(
      postToOpenElisServerJsonResponse.mock.calls.map(
        ([, body]) => JSON.parse(body).thresholdType,
      ),
    ).toEqual(["MINIMUM"]);
  });

  it("sends a high limit of 0 as 0", async () => {
    postToOpenElisServerJsonResponse.mockImplementation((url, body, callback) =>
      callback({ id: "901" }),
    );
    renderEditor();

    await saveHighLimit("0");

    await waitFor(() =>
      expect(postToOpenElisServerJsonResponse).toHaveBeenCalled(),
    );
    const payload = JSON.parse(
      postToOpenElisServerJsonResponse.mock.calls.at(-1)[1],
    );
    expect(payload.thresholdType).toBe("MAXIMUM");
    expect(Number(payload.maxValue)).toBe(0);
    expect(payload.maxValue).not.toBeNull();
  });
});
