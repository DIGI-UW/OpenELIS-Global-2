/**
 * Below Carbon's md breakpoint the Search button stacks under the accession
 * field. Its wrapper carries the class whose small-screen rule keeps a gap
 * between the two (#2738).
 */
import React from "react";
import { vi } from "vitest";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import messages from "../../languages/en.json";
import GenericSampleOrderEdit from "./GenericSampleOrderEdit";
import { ConfigurationContext, NotificationContext } from "../layout/Layout";

vi.mock("../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn((url, callback) => callback([])),
  };
});

describe("GenericSampleOrderEdit: accession search", () => {
  it("wraps the Search button in the class that spaces it on small screens", () => {
    render(
      <MemoryRouter>
        <ConfigurationContext.Provider
          value={{ configurationProperties: { DEFAULT_DATE_LOCALE: "en-US" } }}
        >
          <NotificationContext.Provider
            value={{
              setNotificationVisible: vi.fn(),
              addNotification: vi.fn(),
            }}
          >
            <IntlProvider locale="en" messages={messages}>
              <GenericSampleOrderEdit />
            </IntlProvider>
          </NotificationContext.Provider>
        </ConfigurationContext.Provider>
      </MemoryRouter>,
    );

    const search = screen.getByRole("button", {
      name: messages["label.button.search"],
    });
    expect(search.parentElement).toHaveClass(
      "generic-sample-edit__search-action",
    );
    expect(search.parentElement).not.toHaveAttribute("style");
  });
});
