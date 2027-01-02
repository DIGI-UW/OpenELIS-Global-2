import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { IntlProvider } from "react-intl";
import { MemoryRouter, Route } from "react-router-dom";
import { vi } from "vitest";
import messages from "../../languages/en.json";
import { ConfigurationContext } from "../layout/contexts";
import SearchOrder from "./SearchOrder";

vi.mock("../patient/SearchPatientForm", () => ({ default: () => <div /> }));

it.each(["A&B", "A#B", "A%41", "A+B"])(
  "opens the order for lab number %s exactly as it was typed (#6145)",
  (labNumber) => {
    let location;
    render(
      <MemoryRouter initialEntries={["/SampleEdit"]}>
        <ConfigurationContext.Provider value={{ configurationProperties: {} }}>
          <IntlProvider locale="en" messages={messages}>
            <SearchOrder />
          </IntlProvider>
        </ConfigurationContext.Provider>
        <Route
          path="*"
          render={(props) => {
            location = props.location;
            return null;
          }}
        />
      </MemoryRouter>,
    );

    fireEvent.change(screen.getByRole("textbox"), {
      target: { value: labNumber },
    });
    fireEvent.click(screen.getByRole("button", { name: "Submit" }));

    expect(location.pathname).toBe("/ModifyOrder");
    expect(new URLSearchParams(location.search).get("accessionNumber")).toBe(
      labNumber,
    );
  },
);
