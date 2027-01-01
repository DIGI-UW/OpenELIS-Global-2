import React from "react";
import { render } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { describe, it, expect, vi } from "vitest";
import messages from "../../../languages/en.json";
import SearchOutput from "./searchOutput";

// The avatar fetches the patient's photo from the server.
vi.mock("../../patient/photoManagement/photoAvatar/AyncAvatar", () => ({
  default: () => null,
}));

describe("SearchOutput", () => {
  it.each([
    ["M", "Lovelace Ada ♂ Male 12/10/1815"],
    ["F", "Lovelace Ada ♀ Female 12/10/1815"],
    ["", "Lovelace Ada - 12/10/1815"],
    [undefined, "Lovelace Ada - 12/10/1815"],
  ])("shows the gender %j as %s", (gender, expected) => {
    const { container } = render(
      <MemoryRouter>
        <IntlProvider locale="en" messages={messages}>
          <SearchOutput
            patientData={[
              {
                patientID: "42",
                lastName: "Lovelace",
                firstName: "Ada",
                gender,
                dob: "12/10/1815",
              },
            ]}
          />
        </IntlProvider>
      </MemoryRouter>,
    );

    expect(container.querySelector(".tags")).toHaveTextContent(expected);
  });
});
