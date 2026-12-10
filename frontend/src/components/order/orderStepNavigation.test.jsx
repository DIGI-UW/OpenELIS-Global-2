import React, { useEffect, useState } from "react";
import { act, fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { Link, Route, Router, Switch } from "react-router-dom";
import { createMemoryHistory } from "history";
import { describe, it, expect, vi, beforeEach } from "vitest";
import messages from "../../languages/en.json";
import { ConfigurationContext } from "../layout/Layout";
import { OrderProvider, useOrderContext } from "./OrderContext";
import OrderStepper from "./OrderStepper";
import OrderEntryStep from "./OrderEntryStep";
import { useNewOrderReset } from "./useNewOrderReset";

// An order is saved only at the end of Enter Order. Going to the next step
// and back used to empty the form in every lane, because the way back carried
// no lab number and Enter Order took it for a new order.

const { fetchedUrls } = vi.hoisted(() => ({ fetchedUrls: [] }));

vi.mock("../utils/Utils", () => ({
  getFromOpenElisServer: (url, callback) => {
    fetchedUrls.push(url);
    if (typeof callback === "function") {
      callback({});
    }
  },
  postToOpenElisServer: vi.fn(),
  putToOpenElisServer: vi.fn(),
}));

vi.mock("./api/sampleTypeRequestApi", () => ({
  createRequestsForSamples: vi.fn(),
  getRequestsBySample: vi.fn(() => Promise.resolve([])),
  convertRequestsToSamples: vi.fn(() => []),
}));

const LANES = [
  { lane: "clinical", next: "Prepare Samples", nextPath: "collect" },
  { lane: "environmental", next: "Label & Store", nextPath: "label" },
  { lane: "vector", next: "Label & Store", nextPath: "label" },
];

/**
 * Shows the site the order names the way the requester and vector sections do:
 * a selection kept in the section, taken from the order's site id when one
 * arrives and never cleared by the order itself.
 */
const SelectedSite = () => {
  const { orderData, setOrderData } = useOrderContext();
  const siteId = orderData?.sampleOrderItems?.referringSiteId;
  const [selected, setSelected] = useState(null);
  useEffect(() => {
    if (siteId && !selected) {
      setSelected(siteId); // eslint-disable-line react-hooks/set-state-in-effect
    }
  }, [siteId]);
  return (
    <div>
      <p>{selected ? `Selected site ${selected}` : "No site selected"}</p>
      <button
        type="button"
        onClick={() =>
          setOrderData((prev) => ({
            ...prev,
            sampleOrderItems: {
              ...prev.sampleOrderItems,
              referringSiteId: "7",
            },
          }))
        }
      >
        Pick site 7
      </button>
    </div>
  );
};

const EnterStep = ({ prefix }) => {
  const isNewOrder = useNewOrderReset(prefix);
  const { orderData, setOrderData } = useOrderContext();
  const [searchTerm, setSearchTerm] = useState("");
  return (
    <div>
      <OrderStepper />
      <p>{isNewOrder ? "A new order" : "The same order"}</p>
      <SelectedSite />
      <input
        aria-label="Site search"
        value={searchTerm}
        onChange={(event) => setSearchTerm(event.target.value)}
      />
      <input
        aria-label="Requester's patient number"
        value={orderData?.sampleOrderItems?.referringPatientNumber || ""}
        onChange={(event) => {
          const { value } = event.target;
          setOrderData((prev) => ({
            ...prev,
            sampleOrderItems: {
              ...prev.sampleOrderItems,
              referringPatientNumber: value,
            },
          }));
        }}
      />
    </div>
  );
};

const NextStep = () => (
  <div>
    <OrderStepper />
    <p>next step page</p>
  </div>
);

const renderLane = (lane) => {
  const prefix = `/order/${lane}`;
  const history = createMemoryHistory({ initialEntries: [`${prefix}/enter`] });
  render(
    <ConfigurationContext.Provider
      value={{ configurationProperties: { DEFAULT_DATE_LOCALE: "en-US" } }}
    >
      <IntlProvider locale="en" messages={messages}>
        <Router history={history}>
          <Link to={`${prefix}/enter`}>Side navigation Enter Order</Link>
          <Route
            path={prefix}
            render={() => (
              <OrderProvider workflowType={lane}>
                <Switch>
                  <Route
                    path={`${prefix}/enter`}
                    exact
                    render={() => (
                      <OrderEntryStep workflowPrefix={prefix}>
                        <EnterStep prefix={prefix} />
                      </OrderEntryStep>
                    )}
                  />
                  <Route path={`${prefix}/:step`} render={() => <NextStep />} />
                </Switch>
              </OrderProvider>
            )}
          />
        </Router>
      </IntlProvider>
    </ConfigurationContext.Provider>,
  );
  return history;
};

const field = () => screen.getByLabelText("Requester's patient number");

const typeOrder = (value) => {
  fireEvent.change(field(), { target: { value } });
  expect(field()).toHaveValue(value);
};

describe.each(LANES)(
  "the $lane order between its steps",
  ({ lane, next, nextPath }) => {
    beforeEach(() => {
      vi.clearAllMocks();
    });

    it("keeps what was typed after going to the next step and back with the stepper", () => {
      const history = renderLane(lane);
      expect(screen.getByText("A new order")).toBeInTheDocument();
      typeOrder("REQ-77");

      fireEvent.click(screen.getByText(next));
      expect(history.location.pathname).toBe(`/order/${lane}/${nextPath}`);
      expect(screen.getByText("next step page")).toBeInTheDocument();

      fireEvent.click(screen.getByText("Enter Order"));

      expect(history.location.pathname).toBe(`/order/${lane}/enter`);
      expect(field()).toHaveValue("REQ-77");
      expect(screen.getByText("The same order")).toBeInTheDocument();
    });

    it("keeps what was typed after the browser's Back button", () => {
      const history = renderLane(lane);
      typeOrder("REQ-78");

      fireEvent.click(screen.getByText(next));
      act(() => {
        history.goBack();
      });

      expect(history.location.pathname).toBe(`/order/${lane}/enter`);
      expect(field()).toHaveValue("REQ-78");
      expect(screen.getByText("The same order")).toBeInTheDocument();
    });

    it("still starts a new order from a link that opens a new order", () => {
      const history = renderLane(lane);
      typeOrder("REQ-79");

      fireEvent.click(screen.getByText(next));
      act(() => {
        history.push(`/order/${lane}/enter`);
      });

      expect(field()).toHaveValue("");
      expect(screen.getByText("A new order")).toBeInTheDocument();
    });

    it("starts a new order when a link opens a new order on Enter Order itself", () => {
      const history = renderLane(lane);
      typeOrder("REQ-80");

      act(() => {
        history.push(`/order/${lane}/enter`);
      });

      expect(field()).toHaveValue("");
      typeOrder("REQ-81");
      fireEvent.click(screen.getByText(next));
      fireEvent.click(screen.getByText("Enter Order"));
      expect(field()).toHaveValue("REQ-81");
    });

    it("starts a new order from the side navigation's Enter Order on the same page", () => {
      const history = renderLane(lane);
      typeOrder("REQ-83");
      fireEvent.change(screen.getByLabelText("Site search"), {
        target: { value: "Zeb" },
      });
      const entries = history.length;

      fireEvent.click(screen.getByText("Side navigation Enter Order"));

      expect(history.length).toBe(entries);
      expect(field()).toHaveValue("");
      expect(screen.getByLabelText("Site search")).toHaveValue("");
    });

    it("keeps the order's site selected through the next step and back", () => {
      renderLane(lane);
      fireEvent.click(screen.getByText("Pick site 7"));
      expect(screen.getByText("Selected site 7")).toBeInTheDocument();

      fireEvent.click(screen.getByText(next));
      fireEvent.click(screen.getByText("Enter Order"));

      expect(screen.getByText("Selected site 7")).toBeInTheDocument();
    });

    it("opens a new order from another step with none of the previous order's selections", () => {
      const history = renderLane(lane);
      fireEvent.click(screen.getByText("Pick site 7"));
      fireEvent.click(screen.getByText(next));

      act(() => {
        history.push(`/order/${lane}/enter`);
      });

      expect(screen.getByText("No site selected")).toBeInTheDocument();
    });

    it("opens a new order from another step with one form load", () => {
      const history = renderLane(lane);
      typeOrder("REQ-84");
      fireEvent.click(screen.getByText(next));
      fetchedUrls.length = 0;

      act(() => {
        history.push(`/order/${lane}/enter`);
      });

      expect(field()).toHaveValue("");
      expect(
        fetchedUrls.filter((url) => url === "/rest/SamplePatientEntry"),
      ).toHaveLength(1);
    });

    it("opens a new order on Enter Order itself with none of the previous order's selections", () => {
      renderLane(lane);
      fireEvent.click(screen.getByText("Pick site 7"));
      expect(screen.getByText("Selected site 7")).toBeInTheDocument();

      fireEvent.click(screen.getByText("Side navigation Enter Order"));

      expect(screen.getByText("No site selected")).toBeInTheDocument();
    });

    it("keeps the order when Enter Order is opened again with the order the form holds", () => {
      const history = renderLane(lane);
      typeOrder("REQ-82");
      fireEvent.change(screen.getByLabelText("Site search"), {
        target: { value: "Zeb" },
      });
      const heldOrder = history.location.state;
      expect(heldOrder?.orderSession).toBeTruthy();

      act(() => {
        history.push({ pathname: `/order/${lane}/enter`, state: heldOrder });
      });

      expect(field()).toHaveValue("REQ-82");
      expect(screen.getByLabelText("Site search")).toHaveValue("Zeb");
    });
  },
);
