import React from "react";
import { act, fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { Link, Route, Router, Switch } from "react-router-dom";
import { createMemoryHistory } from "history";
import { beforeEach, describe, expect, it, vi } from "vitest";
import messages from "../../languages/en.json";
import { ConfigurationContext } from "../layout/Layout";
import { OrderProvider } from "./OrderContext";
import OrderStepper from "./OrderStepper";
import OrderEntryStep from "./OrderEntryStep";
import { useNewOrderReset } from "./useNewOrderReset";
import { useExternalOrder } from "./useExternalOrder";

// An electronic order opened on Enter Order lost its banner and the tests
// waiting for a sample type on the way to the next step and back, because
// they were held by the step, which mounts again on the way back.

const { api } = vi.hoisted(() => ({
  api: {
    fetchExternalOrder: vi.fn(),
    fetchPatientByGuid: vi.fn(),
    fetchSampleTypeTests: vi.fn(),
  },
}));

vi.mock("../utils/Utils", () => ({
  getFromOpenElisServer: (url, callback) => {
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

vi.mock("./api/externalOrderApi", () => api);

const electronicOrder = {
  fieldmessage: {
    message: "valid",
    formfield: {
      order: {
        domain: "H",
        patient: "",
        requester: { firstName: "Grace", lastName: "Okello" },
        requestingOrg: "",
        location: "",
        sampleTypes: "",
        crosstests: "",
        crosspanels: {
          crosspanel: {
            id: 2,
            name: "NFS",
            crosssampletypes: {
              crosssampletype: [
                { name: "Whole Blood", id: 4 },
                { name: "Serum", id: 2 },
              ],
            },
          },
        },
      },
    },
  },
};

const EnterStep = ({ prefix }) => {
  const isNewOrder = useNewOrderReset(prefix);
  const externalOrder = useExternalOrder({
    workflowType: "clinical",
    isNewOrder,
  });
  return (
    <div>
      <OrderStepper />
      <p>Electronic order: {externalOrder.status}</p>
      <p>Number: {externalOrder.externalOrderId || "none"}</p>
      {externalOrder.awaitingSpecimen.map((item) => (
        <p key={item.name}>Waiting for a sample type: {item.name}</p>
      ))}
    </div>
  );
};

const NextStep = () => (
  <div>
    <OrderStepper />
    <p>next step page</p>
  </div>
);

const renderElectronicOrder = () => {
  const prefix = "/order/clinical";
  const history = createMemoryHistory({
    initialEntries: [`${prefix}/enter?externalOrder=ORD-7`],
  });
  render(
    <ConfigurationContext.Provider
      value={{
        configurationProperties: {
          DEFAULT_DATE_LOCALE: "en-US",
          ACCEPT_EXTERNAL_ORDERS: "true",
        },
      }}
    >
      <IntlProvider locale="en" messages={messages}>
        <Router history={history}>
          <Link to={`${prefix}/enter`}>Side navigation Enter Order</Link>
          <Route
            path={prefix}
            render={() => (
              <OrderProvider workflowType="clinical">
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

describe("an electronic order between the steps of Enter Order", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    api.fetchExternalOrder.mockResolvedValue(electronicOrder);
  });

  it("keeps its banner and the tests waiting for a sample type through the next step and back", async () => {
    const history = renderElectronicOrder();
    expect(
      await screen.findByText("Waiting for a sample type: NFS"),
    ).toBeInTheDocument();
    expect(screen.getByText("Electronic order: loaded")).toBeInTheDocument();

    fireEvent.click(screen.getByText("Prepare Samples"));
    expect(await screen.findByText("next step page")).toBeInTheDocument();
    fireEvent.click(screen.getByText("Enter Order"));

    expect(
      await screen.findByText("Waiting for a sample type: NFS"),
    ).toBeInTheDocument();
    expect(screen.getByText("Electronic order: loaded")).toBeInTheDocument();
    expect(screen.getByText("Number: ORD-7")).toBeInTheDocument();
    expect(history.location.pathname).toBe("/order/clinical/enter");
    expect(api.fetchExternalOrder).toHaveBeenCalledTimes(1);
  });

  it("keeps them through the browser's Back", async () => {
    const history = renderElectronicOrder();
    await screen.findByText("Waiting for a sample type: NFS");

    fireEvent.click(screen.getByText("Prepare Samples"));
    await screen.findByText("next step page");
    act(() => {
      history.goBack();
    });

    expect(
      await screen.findByText("Waiting for a sample type: NFS"),
    ).toBeInTheDocument();
    expect(screen.getByText("Electronic order: loaded")).toBeInTheDocument();
    expect(api.fetchExternalOrder).toHaveBeenCalledTimes(1);
  });

  it("leaves them behind when a new order starts", async () => {
    renderElectronicOrder();
    await screen.findByText("Waiting for a sample type: NFS");

    fireEvent.click(screen.getByText("Prepare Samples"));
    await screen.findByText("next step page");
    fireEvent.click(screen.getByText("Side navigation Enter Order"));

    expect(
      await screen.findByText("Electronic order: none"),
    ).toBeInTheDocument();
    expect(
      screen.queryByText("Waiting for a sample type: NFS"),
    ).not.toBeInTheDocument();
    expect(screen.getByText("Number: none")).toBeInTheDocument();
  });
});
