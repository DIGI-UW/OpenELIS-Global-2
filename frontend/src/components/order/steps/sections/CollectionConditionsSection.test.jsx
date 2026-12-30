import React, { useState } from "react";
import { fireEvent, render } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { vi } from "vitest";
import messages from "../../../../languages/en.json";
import { getFromOpenElisServer } from "../../../utils/Utils";
import CollectionConditionsSection from "./CollectionConditionsSection";

vi.mock("../../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
}));

const LISTS = {
  "/rest/vector/dictionary/env-collection-methods": [
    { id: "1", dictEntry: "Grab Sample", displayValue: "Prélèvement ponctuel" },
    { id: "2", dictEntry: "Composite", displayValue: null },
  ],
  "/rest/vector/dictionary/env-weather": [
    {
      id: "3",
      dictEntry: "Partly Cloudy",
      displayValue: "Partiellement nuageux",
    },
  ],
};

let stored;

const Harness = () => {
  const [orderData, setOrderData] = useState({ sampleOrderItems: {} });
  stored = orderData.sampleOrderItems.environmentalFields || {};
  return (
    <IntlProvider locale="fr" messages={messages}>
      <CollectionConditionsSection
        orderData={orderData}
        setOrderData={setOrderData}
        isReadOnly={false}
      />
    </IntlProvider>
  );
};

describe("CollectionConditionsSection", () => {
  beforeEach(() => {
    getFromOpenElisServer.mockImplementation((url, callback) =>
      callback(LISTS[url]),
    );
  });

  it("offers each condition by its label in the user's language and stores the entry", () => {
    const { container } = render(<Harness />);
    const method = container.querySelector("select#collectionMethod");
    const weather = container.querySelector("select#weather");
    const labels = (select) =>
      Array.from(select.options).map((option) => option.textContent);

    expect(labels(method)).toEqual([
      messages["label.select"],
      "Prélèvement ponctuel",
      "Composite",
    ]);
    expect(labels(weather)).toEqual([
      messages["label.select"],
      "Partiellement nuageux",
    ]);

    fireEvent.change(method, { target: { value: "Grab Sample" } });
    fireEvent.change(weather, { target: { value: "Partly Cloudy" } });

    expect(stored.collectionMethod).toBe("Grab Sample");
    expect(stored.weather).toBe("Partly Cloudy");
    expect(method.selectedOptions[0].textContent).toBe("Prélèvement ponctuel");
    expect(weather.selectedOptions[0].textContent).toBe(
      "Partiellement nuageux",
    );
  });

  it("reads the labels again when the user changes language", () => {
    let serverLanguage = "en";
    getFromOpenElisServer.mockImplementation((url, callback) =>
      callback(
        LISTS[url].map((entry) => ({
          ...entry,
          displayValue:
            serverLanguage === "en" ? entry.dictEntry : entry.displayValue,
        })),
      ),
    );
    const view = (locale) => (
      <IntlProvider locale={locale} messages={messages}>
        <CollectionConditionsSection
          orderData={{ sampleOrderItems: {} }}
          setOrderData={() => {}}
          isReadOnly={false}
        />
      </IntlProvider>
    );
    const { container, rerender } = render(view("en"));
    const methodLabels = () =>
      Array.from(container.querySelector("select#collectionMethod").options)
        .slice(1)
        .map((option) => option.textContent);
    expect(methodLabels()).toEqual(["Grab Sample", "Composite"]);

    serverLanguage = "fr";
    rerender(view("fr"));

    expect(methodLabels()).toEqual(["Prélèvement ponctuel", "Composite"]);
  });
});
