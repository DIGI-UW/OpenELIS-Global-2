/**
 * The dictionary search term is URL-encoded, so characters such as &, #, + and
 * % are searched for instead of changing the request (#5608).
 */
import React from "react";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import { getFromOpenElisServer } from "../../utils/Utils";
import { ConfigurationContext, NotificationContext } from "../../layout/Layout";
import DictionaryManagement from "./DictionaryManagement";

vi.mock("../../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServer: vi.fn(),
    postToOpenElisServerFullResponse: vi.fn(),
  };
});

const ENTRY = {
  id: "1",
  dictEntry: "Entry A",
  localAbbreviation: "EA",
  isActive: "Y",
  loincCode: "",
  dictionaryCategory: {
    id: "13",
    description: "General",
    categoryName: "General",
  },
  lastupdated: "2026-01-01",
};

const renderScreen = () =>
  render(
    <MemoryRouter>
      <ConfigurationContext.Provider
        value={{ configurationProperties: {}, reloadConfiguration: vi.fn() }}
      >
        <NotificationContext.Provider
          value={{
            notificationVisible: false,
            setNotificationVisible: vi.fn(),
            addNotification: vi.fn(),
          }}
        >
          <IntlProvider locale="en" messages={messages}>
            <DictionaryManagement />
          </IntlProvider>
        </NotificationContext.Provider>
      </ConfigurationContext.Provider>
    </MemoryRouter>,
  );

const lastSearchUrl = () =>
  getFromOpenElisServer.mock.calls
    .map(([url]) => url)
    .filter((url) => url.startsWith("/rest/SearchDictionaryMenu"))
    .at(-1);

const searchFor = async (term) => {
  renderScreen();
  await screen.findByText("Entry A");
  await userEvent.type(screen.getByRole("searchbox"), term);
};

describe("Dictionary search encoding", () => {
  beforeEach(() => {
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url.startsWith("/rest/DictionaryMenu"))
        return callback({ menuList: [ENTRY] });
      if (url.startsWith("/rest/SearchDictionaryMenu"))
        return callback({ menuList: [] });
      return callback([]);
    });
  });

  it("encodes an ampersand in the search term", async () => {
    await searchFor("A&B");

    expect(lastSearchUrl()).toContain("searchString=A%26B");
  });

  it("encodes #, + and % in the search term", async () => {
    await searchFor("a#b+c%");

    expect(lastSearchUrl()).toContain("searchString=a%23b%2Bc%25");
  });
});
