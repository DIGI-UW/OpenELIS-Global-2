import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../languages/en.json";
import { NotificationContext } from "../layout/contexts";
import { PopupBlockedLinks } from "./PopupBlockedLinks";
import { usePopupWithFallback } from "./usePopupWithFallback";

const opened = { closed: false };
const items = [
  { url: "/a", label: "A" },
  { url: "/b", label: "B" },
  { url: "/c" },
];

const Page = () => {
  const { openPopups, blockedItems, clearBlockedItems } =
    usePopupWithFallback();
  return (
    <>
      <button onClick={() => openPopups(items)}>print</button>
      <button onClick={clearBlockedItems}>clear</button>
      <PopupBlockedLinks items={blockedItems} />
    </>
  );
};

describe("usePopupWithFallback", () => {
  let open;
  let notify;

  const renderPage = (context = notify) =>
    render(
      <NotificationContext.Provider value={context}>
        <IntlProvider locale="en" messages={messages}>
          <Page />
        </IntlProvider>
      </NotificationContext.Provider>,
    );
  const print = () => fireEvent.click(screen.getByText("print"));

  beforeEach(() => {
    open = vi.spyOn(window, "open").mockReturnValue(opened);
    notify = { addNotification: vi.fn(), setNotificationVisible: vi.fn() };
  });
  afterEach(() => vi.restoreAllMocks());

  it("says nothing when every window opens", () => {
    renderPage();
    print();

    expect(open).toHaveBeenCalledTimes(3);
    expect(notify.addNotification).not.toHaveBeenCalled();
    expect(screen.queryByRole("link")).not.toBeInTheDocument();
  });

  it("links only the blocked windows and shows one toast for all of them", () => {
    open.mockReturnValueOnce(opened).mockReturnValue(null);
    renderPage();
    print();

    const links = screen.getAllByRole("link");
    expect(links.map((link) => link.getAttribute("href"))).toEqual([
      "/b",
      "/c",
    ]);
    expect(links[0]).toHaveTextContent("(B)");
    expect(links[0]).toHaveAttribute("target", "_blank");
    expect(notify.addNotification).toHaveBeenCalledTimes(1);
    expect(notify.addNotification.mock.calls[0][0].kind).toBe("error");
    expect(notify.setNotificationVisible).toHaveBeenCalledWith(true);
  });

  it("drops the links once a retry opens, or when cleared", () => {
    open.mockReturnValue(null);
    renderPage();
    print();
    expect(screen.getAllByRole("link")).toHaveLength(3);

    open.mockReturnValue(opened);
    print();
    expect(screen.queryByRole("link")).not.toBeInTheDocument();

    open.mockReturnValue(null);
    print();
    fireEvent.click(screen.getByText("clear"));
    expect(screen.queryByRole("link")).not.toBeInTheDocument();
  });

  it("still offers the links outside a notification provider", () => {
    open.mockReturnValue(null);
    renderPage(null);
    print();

    expect(screen.getAllByRole("link")).toHaveLength(3);
  });
});
