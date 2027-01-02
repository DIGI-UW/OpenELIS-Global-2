import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../languages/en.json";

/**
 * The test search box in Add Tests carries a label, so a screen reader names
 * it (OGC-1200 walk).
 */

vi.mock("../utils/Utils", async (importOriginal) => ({
  ...(await importOriginal()),
  getFromOpenElisServer: vi.fn((url, callback) => {
    if (url === "/rest/user-sample-types") {
      callback([{ id: "32", value: "Sputum" }]);
    } else {
      callback({
        panels: [],
        tests: [{ id: "672", name: "GeneXpert MTB/RIF" }],
      });
    }
  }),
  postToOpenElisServerFullResponse: vi.fn(),
}));

import AddTestsModal from "./AddTestsModal";

describe("AddTestsModal", () => {
  test("names the test search box", async () => {
    render(
      <IntlProvider locale="en" messages={messages}>
        <AddTestsModal
          open
          onClose={vi.fn()}
          selectedSampleIds={["2975"]}
          selectedSamples={[
            { id: "2975", sampleTypeId: "32", hasRemainingQuantity: true },
          ]}
          onSuccess={vi.fn()}
        />
      </IntlProvider>,
    );

    expect(
      await screen.findByRole("searchbox", {
        name: messages[
          "sample.management.addTests.modal.searchTestsPlaceholder"
        ],
      }),
    ).toBeInTheDocument();
  });
});
