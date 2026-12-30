import React, { useEffect, useRef, useState } from "react";
import { render } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { describe, expect, it, vi, beforeEach } from "vitest";
import { OrderProvider, useOrderContext } from "./OrderContext";
import {
  postToOpenElisServerFullResponse,
  getFromOpenElisServer,
} from "../utils/Utils";

vi.mock("react-router-dom", () => ({
  useLocation: () => ({ pathname: "/order/clinical/enter", search: "" }),
}));

vi.mock("../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerFullResponse: vi.fn(),
  putToOpenElisServer: vi.fn(),
}));

const LAB_NO = "DEV01260000000000413";

const requesterOf = (call) => JSON.parse(call[1]).sampleOrderItems;

const savedResponse = {
  ok: true,
  clone: () => ({
    json: async () => ({ patientProperties: { patientPK: "278" } }),
  }),
};

/** The order as the server reads it back, with the provider the save stored. */
const reloadedOrder = (provider) => ({
  id: "287",
  labNumber: LAB_NO,
  samples: [{ sampleItemId: "267", sampleTypeId: "2" }],
  patientProperties: { patientPK: "278" },
  sampleOrderItems: provider,
});

/**
 * Types a provider who is not on file, saves, then saves again once the first
 * save has settled, the way Save and next followed by Prepare Samples does.
 */
const TypeProviderAndSaveTwice = ({ save, provider }) => {
  const context = useOrderContext();
  const latest = useRef();
  const started = useRef(false);
  const [firstSaved, setFirstSaved] = useState(false);
  useEffect(() => {
    latest.current = context;
  });
  useEffect(() => {
    context.setOrderData((prev) => ({
      ...prev,
      sampleOrderItems: {
        ...prev.sampleOrderItems,
        labNo: LAB_NO,
        referringSiteId: "9000100",
        ...provider,
      },
    }));
    context.setSamples([{ sampleTypeId: "2", tests: [{ id: "1" }] }]);
  }, []);
  useEffect(() => {
    if (
      started.current ||
      !context.samples.some((s) => s.sampleTypeId) ||
      context.orderData?.sampleOrderItems?.labNo !== LAB_NO
    ) {
      return;
    }
    started.current = true;
    latest.current[save]().then(() => setFirstSaved(true));
  }, [context.samples, context.orderData]);
  useEffect(() => {
    if (firstSaved) {
      latest.current[save]().catch(() => {});
    }
  }, [firstSaved]);
  return null;
};

const saveTwice = async ({ save, typed, stored }) => {
  postToOpenElisServerFullResponse.mockImplementation((url, payload, cb) =>
    cb(savedResponse),
  );
  getFromOpenElisServer.mockImplementation((url, cb) => {
    if (url.includes("/rest/order/search")) {
      cb(reloadedOrder(stored));
    }
  });

  render(
    <OrderProvider workflowType="clinical">
      <TypeProviderAndSaveTwice save={save} provider={typed} />
    </OrderProvider>,
  );

  await waitFor(() =>
    expect(postToOpenElisServerFullResponse).toHaveBeenCalledTimes(2),
  );
  return postToOpenElisServerFullResponse.mock.calls.map(requesterOf);
};

const lydia = {
  providerFirstName: "Lydia",
  providerLastName: "Walkera",
  providerWorkPhone: "+256700123456",
};

describe("saving an order whose provider was typed in, more than once (OGC-1239)", () => {
  beforeEach(() => {
    postToOpenElisServerFullResponse.mockReset();
    getFromOpenElisServer.mockReset();
  });

  it.each(["saveOrderEntry", "saveOrder"])(
    "%s refers to the provider the first save stored on the second save",
    async (save) => {
      const [first, second] = await saveTwice({
        save,
        typed: { ...lydia, providerPersonId: "" },
        stored: { ...lydia, providerPersonId: "575" },
      });

      expect(first.providerPersonId).toBeFalsy();
      expect(second.providerPersonId).toBe("575");
      expect(second.providerLastName).toBe("Walkera");
    },
  );

  it("keeps a provider picked from the list as it was", async () => {
    const [, second] = await saveTwice({
      save: "saveOrder",
      typed: { ...lydia, providerPersonId: "88" },
      stored: { ...lydia, providerPersonId: "575" },
    });

    expect(second.providerPersonId).toBe("88");
  });

  it("does not take a stored provider whose name is not the one typed", async () => {
    const [, second] = await saveTwice({
      save: "saveOrder",
      typed: { ...lydia, providerPersonId: "" },
      stored: {
        providerPersonId: "1",
        providerFirstName: "",
        providerLastName: "UNKNOWN_",
      },
    });

    expect(second.providerPersonId).toBeFalsy();
  });

  it("does not attach a provider to an order entered without one", async () => {
    const [, second] = await saveTwice({
      save: "saveOrderEntry",
      typed: {
        providerPersonId: "",
        providerFirstName: "",
        providerLastName: "",
      },
      stored: {
        providerPersonId: "1",
        providerFirstName: "",
        providerLastName: "",
      },
    });

    expect(second.providerPersonId).toBeFalsy();
  });
});
