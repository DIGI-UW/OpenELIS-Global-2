import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../languages/en.json";
import { NotificationContext } from "../layout/contexts";
import { useNotificationList } from "../layout/notificationList";
import SampleManagement from "./SampleManagement";

vi.mock("../common/PageBreadCrumb", () => ({ default: () => null }));
vi.mock("./SampleResultsTable", () => ({
  default: ({ onSelectionChange }) => (
    <button onClick={() => onSelectionChange(["1"])}>select sample</button>
  ),
}));
vi.mock("./CreateAliquotModal", () => ({ default: () => null }));
vi.mock("./AddTestsModal", () => ({ default: () => null }));
vi.mock("./SampleSearch", () => ({
  default: ({ onSearchResults }) =>
    ["LAB-1", "LAB-2"].map((accessionNumber) => (
      <button
        key={accessionNumber}
        onClick={() =>
          onSearchResults(
            { accessionNumber, totalCount: 1, sampleItems: [{ id: "1" }] },
            null,
          )
        }
      >
        find {accessionNumber}
      </button>
    )),
}));

const Providers = ({ children }) => {
  const list = useNotificationList();
  const [notificationVisible, setNotificationVisible] = React.useState(false);
  return (
    <NotificationContext.Provider
      value={{ ...list, notificationVisible, setNotificationVisible }}
    >
      <IntlProvider locale="en" messages={messages}>
        {children}
      </IntlProvider>
    </NotificationContext.Provider>
  );
};

describe("SampleManagement barcode print with its window blocked", () => {
  beforeEach(() => {
    vi.spyOn(window, "open").mockReturnValue(null);
    render(<SampleManagement />, { wrapper: Providers });
    fireEvent.click(screen.getByText("find LAB-1"));
    fireEvent.click(screen.getByText("select sample"));
    fireEvent.click(
      screen.getByRole("button", { name: messages["print.barcode"] }),
    );
  });
  afterEach(() => vi.restoreAllMocks());

  it("shows the toast and links the sample's labels", () => {
    expect(document.querySelector(".toastDisplay")).toHaveTextContent(
      messages["popup.blocked.message"],
    );
    const link = screen.getByRole("link", { name: /LAB-1/ });
    expect(link).toHaveAttribute("href", expect.stringMatching(/labNo=LAB-1$/));
  });

  it("does not leave one sample's link beside the next sample", () => {
    fireEvent.click(screen.getByText("find LAB-2"));
    fireEvent.click(screen.getByText("select sample"));
    expect(
      screen.getByRole("button", { name: messages["print.barcode"] }),
    ).toBeInTheDocument();
    expect(screen.queryByRole("link")).not.toBeInTheDocument();
  });
});
