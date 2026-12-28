import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { vi } from "vitest";
import messages from "../../../languages/en.json";
import { ConfigurationContext } from "../../layout/Layout";

const { getFromOpenElisServer } = vi.hoisted(() => ({
  getFromOpenElisServer: vi.fn(),
}));

vi.mock("../../utils/Utils", () => ({ getFromOpenElisServer }));
vi.mock("../../common/CustomNotification", () => ({
  AlertDialog: () => null,
}));

import AuditTrailReport from "./AuditTrailReport";

/**
 * OGC-1448: the order audit trail names its columns in their sort
 * descriptions, reports a missing or unknown lab number with its own message,
 * and survives a failed request. OGC-1738: a failed request says so rather
 * than calling the lab number invalid.
 */
const intlErrors = [];

const renderReport = () =>
  render(
    <IntlProvider
      locale="en"
      messages={messages}
      onError={(error) => intlErrors.push(error.message)}
    >
      <ConfigurationContext.Provider value={{ configurationProperties: {} }}>
        <AuditTrailReport id="sideNav.title.audittrail" />
      </ConfigurationContext.Provider>
    </IntlProvider>,
  );

const viewReport = (labNo) => {
  if (labNo) {
    fireEvent.change(screen.getByLabelText("Lab Number"), {
      target: { value: labNo },
    });
  }
  fireEvent.click(screen.getByRole("button", { name: /View Report/ }));
};

beforeEach(() => {
  intlErrors.length = 0;
  getFromOpenElisServer.mockReset();
});

describe("AuditTrailReport", () => {
  it("asks for a lab number when none is given, without a missing message", () => {
    renderReport();

    viewReport();

    expect(screen.getByText("Lab Number is required!")).toBeInTheDocument();
    expect(getFromOpenElisServer).not.toHaveBeenCalled();
    expect(intlErrors).toEqual([]);
  });

  it("names every column in its sort description", () => {
    getFromOpenElisServer.mockImplementation((url, callback) =>
      callback({
        log: [
          {
            timeStamp: "2026-10-01T10:00:00Z",
            itemDescription: "Sample",
            action: "Insert",
            identifier: "DEV01",
            user: "admin",
          },
        ],
      }),
    );
    renderReport();

    viewReport("DEV01");

    const descriptions = [
      ...document.querySelectorAll(".cds--table-sort__description"),
    ].map((node) => node.textContent);
    expect(descriptions.length).toBeGreaterThan(0);
    descriptions.forEach((text) => {
      expect(text).not.toContain("[object Object]");
      expect(text).not.toMatch(/sort rows by\s+header/);
    });
  });

  it("reports an unknown lab number when the server finds no order", () => {
    getFromOpenElisServer.mockImplementation((url, callback) => callback({}));
    renderReport();

    viewReport("DEV99");

    expect(screen.getByText("Invalid Lab Number")).toBeInTheDocument();
    expect(intlErrors).toEqual([]);
  });

  it("says the audit trail could not be loaded when the request fails, without blaming the lab number (OGC-1738)", () => {
    getFromOpenElisServer.mockImplementation((url, callback) =>
      callback(undefined),
    );
    renderReport();

    viewReport("DEV01");

    expect(
      screen.getByText(
        "The audit trail could not be loaded. Try again, and tell your administrator if it keeps happening.",
      ),
    ).toBeInTheDocument();
    expect(screen.queryByText("Invalid Lab Number")).not.toBeInTheDocument();
    expect(intlErrors).toEqual([]);
  });

  it("calls a lab number the server would refuse invalid without asking the server (OGC-1738)", () => {
    getFromOpenElisServer.mockImplementation((url, callback) =>
      callback(undefined),
    );
    renderReport();

    viewReport("DEV 0126");

    expect(screen.getByText("Invalid Lab Number")).toBeInTheDocument();
    expect(
      screen.queryByText(/The audit trail could not be loaded/),
    ).not.toBeInTheDocument();
    expect(getFromOpenElisServer).not.toHaveBeenCalled();
    expect(intlErrors).toEqual([]);
  });
});
