import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../../languages/en.json";
import {
  ConfigurationContext,
  NotificationContext,
} from "../../../layout/contexts";
import NonConformityNotification from "../../study/NonConformityNotification";
import PatientStatusReport from "../PatientStatusReport";
import ReportByDateCSV from "../ReportByDateCSV";
import ReportByLabNo from "../ReportByLabNo";

vi.mock("../../../utils/Utils", async (importOriginal) => ({
  ...(await importOriginal()),
  getFromOpenElisServer: vi.fn((url, callback) => callback([])),
  encodeDate: (date) => date,
}));
vi.mock("../../../patient/SearchPatientForm", () => ({ default: () => null }));
vi.mock("../../../common/AutoComplete", () => ({ default: () => null }));
vi.mock("../../../common/CustomDatePicker", () => ({
  default: ({ id, value, onChange }) => (
    <input
      data-testid={id}
      value={value ?? ""}
      onChange={(e) => onChange(e.target.value)}
    />
  ),
}));
vi.mock("../../../common/SearchableSelect", () => ({
  default: ({ id, value, onChange }) => (
    <input
      data-testid={id}
      value={value}
      onChange={(e) => onChange(e.target.value)}
    />
  ),
}));
vi.mock("../../../common/CustomLabNumberInput", () => ({
  default: ({ id, value, onChange }) => (
    <input
      data-testid={id}
      name={id}
      value={value ?? ""}
      onChange={(e) => onChange(e, e.target.value)}
    />
  ),
}));

const type = (testId, value) =>
  fireEvent.change(screen.getByTestId(testId), { target: { value } });
const firstLabNumberInput = () =>
  document.querySelector("input[name]").getAttribute("data-testid");

const pages = [
  {
    name: "ReportByLabNo",
    Page: ReportByLabNo,
    fill: () => type("from", "LAB-1"),
    change: () => type("from", "LAB-2"),
    expected: "accessionDirect=LAB-1",
  },
  {
    name: "ReportByDateCSV",
    Page: ReportByDateCSV,
    fill: () => {
      type("startDate", "01/01/2026");
      type("endDate", "31/01/2026");
      type("studyType", "VL");
    },
    change: () => type("endDate", "28/02/2026"),
    expected: "upperDateRange=31/01/2026",
  },
  {
    name: "PatientStatusReport",
    Page: PatientStatusReport,
    fill: () => {},
    change: () => type("startDate", "01/01/2026"),
    expected: "report=testReport",
  },
  {
    name: "NonConformityNotification",
    Page: NonConformityNotification,
    fill: () => type(firstLabNumberInput(), "LAB-1"),
    change: () => type(firstLabNumberInput(), "LAB-2"),
    expected: "accessionDirect=LAB-1",
  },
];

describe.each(pages)(
  "$name with its report window blocked",
  ({ Page, fill, change, expected }) => {
    let open;
    let notify;

    beforeEach(() => {
      open = vi.spyOn(window, "open").mockReturnValue(null);
      notify = { addNotification: vi.fn(), setNotificationVisible: vi.fn() };
      render(
        <ConfigurationContext.Provider value={{ configurationProperties: {} }}>
          <NotificationContext.Provider value={notify}>
            <IntlProvider locale="en" messages={messages}>
              <Page report="testReport" id="reports.label" />
            </IntlProvider>
          </NotificationContext.Provider>
        </ConfigurationContext.Provider>,
      );
      fill();
    });
    afterEach(() => vi.restoreAllMocks());

    const print = () =>
      fireEvent.click(
        screen.getByRole("button", {
          name: messages["label.button.generatePrintableVersion"],
        }),
      );
    const link = () =>
      screen.queryByRole("link", {
        name: messages["popup.blocked.openDirectly"],
      });

    it("shows an error and offers the report as a link", () => {
      print();

      expect(notify.addNotification).toHaveBeenCalledTimes(1);
      expect(notify.addNotification.mock.calls[0][0].kind).toBe("error");
      expect(link()).toHaveAttribute("href", expect.stringContaining(expected));
    });

    it("drops the link when the form no longer matches it", () => {
      print();
      expect(link()).toBeInTheDocument();
      change();
      expect(link()).not.toBeInTheDocument();
    });

    it("shows no error when the window opens", () => {
      open.mockReturnValue({ closed: false });
      print();

      expect(open).toHaveBeenCalledWith(
        expect.stringContaining(expected),
        "_blank",
      );
      expect(notify.addNotification).not.toHaveBeenCalled();
      expect(link()).not.toBeInTheDocument();
    });
  },
);
