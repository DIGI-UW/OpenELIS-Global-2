import React from "react";
import { act, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import { NotificationContext } from "../../layout/contexts";
import { getFromOpenElisServer } from "../../utils/Utils";
import EOrderSearch from "../EOrderSearch";
import type { ElectronicOrdersResponse } from "../types";

vi.mock("../../utils/Utils", () => ({ getFromOpenElisServer: vi.fn() }));

const mockGet = vi.mocked(getFromOpenElisServer);

type SearchCallback = (response: ElectronicOrdersResponse | undefined) => void;

const pendingSearches: SearchCallback[] = [];
const addNotification = vi.fn();
const setNotificationVisible = vi.fn();
const setEOrders = vi.fn();
const onPageReceived = vi.fn();

const renderSearch = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <NotificationContext.Provider
        value={{
          notificationVisible: false,
          setNotificationVisible,
          notifications: [],
          addNotification,
          removeNotification: vi.fn(),
        }}
      >
        <EOrderSearch setEOrders={setEOrders} onPageReceived={onPageReceived} />
      </NotificationContext.Provider>
    </IntlProvider>,
  );

const loadingShown = () =>
  screen.queryByTitle(messages["eorder.search.loading"]) !== null;

const searchByIdentifier = async () => {
  await userEvent.type(
    screen.getByLabelText(messages["eorder.searchValue"]),
    "WALK-5467",
  );
  await userEvent.click(screen.getAllByRole("button", { name: "Search" })[0]);
};

const searchByDate = async () => {
  await userEvent.click(screen.getAllByRole("button", { name: "Search" })[1]);
};

const answerSearch = (response: ElectronicOrdersResponse | undefined) => {
  const callback = pendingSearches.shift() as SearchCallback;
  act(() => callback(response));
};

// A failed search answers undefined (getFromOpenElisServer on a non-OK
// response). The page used to read eOrders from it, throw, and keep its
// loading indicator up with no word of what happened.
describe("EOrderSearch", () => {
  beforeEach(() => {
    pendingSearches.length = 0;
    addNotification.mockReset();
    setNotificationVisible.mockReset();
    setEOrders.mockReset();
    onPageReceived.mockReset();
    mockGet.mockReset();
    mockGet.mockImplementation((endPoint, callback) => {
      if (endPoint.startsWith("/rest/displayList/")) {
        callback([]);
      } else if (endPoint.startsWith("/rest/ElectronicOrders?")) {
        pendingSearches.push(callback);
      } else {
        callback({});
      }
    });
  });

  it.each([
    ["an identifier", searchByIdentifier],
    ["a date and status", searchByDate],
  ])(
    "ends the wait and says the search failed when %s search fails",
    async (_kind, search) => {
      renderSearch();
      await search();
      expect(loadingShown()).toBe(true);

      answerSearch(undefined);

      await waitFor(() => expect(loadingShown()).toBe(false));
      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          kind: "error",
          message: messages["eorder.search.failed"],
        }),
      );
      expect(setNotificationVisible).toHaveBeenCalledWith(true);
      expect(setEOrders).toHaveBeenLastCalledWith([]);
      expect(
        screen.queryByText(messages["eorder.search.noresults"]),
      ).toBeNull();
    },
  );

  it("still lists the orders a search finds", async () => {
    renderSearch();
    await searchByIdentifier();

    answerSearch({
      eOrders: [{ electronicOrderId: "21", externalOrderId: "WALK-5467" }],
      paging: { currentPage: 1, totalPages: 1 },
    });

    await waitFor(() => expect(loadingShown()).toBe(false));
    expect(setEOrders).toHaveBeenLastCalledWith([
      { electronicOrderId: "21", externalOrderId: "WALK-5467", id: "21" },
    ]);
    expect(addNotification).not.toHaveBeenCalled();
  });

  it("still says so when a search finds nothing", async () => {
    renderSearch();
    await searchByIdentifier();

    answerSearch({ eOrders: [], paging: { currentPage: 1, totalPages: 0 } });

    await waitFor(() => expect(loadingShown()).toBe(false));
    expect(addNotification).toHaveBeenCalledWith(
      expect.objectContaining({
        kind: "warning",
        message: messages["eorder.search.noresults"],
      }),
    );
    expect(screen.getByText(messages["eorder.search.noresults"])).toBeVisible();
  });
});
