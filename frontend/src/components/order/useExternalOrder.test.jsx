import React from "react";
import { act, renderHook } from "@testing-library/react-hooks";
import { waitFor } from "@testing-library/dom";
import { beforeEach, describe, expect, it, vi } from "vitest";

const { routing, context, configuration, api } = vi.hoisted(() => ({
  routing: {
    location: { pathname: "/order/clinical/enter", search: "" },
    replace: vi.fn(),
  },
  context: {
    setOrderData: vi.fn(),
    setSamples: vi.fn(),
    orderId: null,
    labNumber: null,
    orderData: { sampleOrderItems: {} },
    orderSession: "session-1",
    externalOrder: null,
    keepExternalOrder: vi.fn(),
  },
  configuration: { configurationProperties: {} },
  api: {
    fetchExternalOrder: vi.fn(),
    fetchPatientByGuid: vi.fn(),
    fetchSampleTypeTests: vi.fn(),
  },
}));

vi.mock("react-router-dom", () => ({
  useLocation: () => routing.location,
  useHistory: () => ({ replace: routing.replace, push: vi.fn() }),
}));

vi.mock("../layout/Layout", () => ({
  ConfigurationContext: React.createContext(configuration),
}));

vi.mock("./OrderContext", () => ({
  useOrderContext: () => context,
  sampleObject: { sampleTypeId: "", tests: [], panels: [] },
}));

vi.mock("./api/externalOrderApi", () => api);

import { EXTERNAL_ORDER_STATUS, useExternalOrder } from "./useExternalOrder";

const ACCEPTING = {
  ACCEPT_EXTERNAL_ORDERS: "true",
  DEFAULT_DATE_LOCALE: "en-US",
};

const lookup = (order) => ({
  fieldmessage: { message: "valid", formfield: { order } },
});

const clinicalOrder = {
  domain: "H",
  patient: { guid: "guid-1" },
  requester: { id: 12, personId: 340, firstName: "Grace", lastName: "Okello" },
  requestingOrg: { id: 7, name: "Kasangati HC IV" },
  location: "",
  sampleTypes: {
    sampleType: {
      id: 3,
      name: "Plasma",
      panels: "",
      tests: { test: { id: 380, name: "HIV-1 Viral Load" } },
      collection: { date: "12/07/2026", time: "08:00" },
    },
  },
  crosstests: "",
  crosspanels: "",
};

const patient = {
  patientPK: "212",
  firstName: "Ada",
  lastName: "Eorder",
  nationalId: "NID-1",
};

const applied = (setter) => {
  const update = setter.mock.calls.at(-1)[0];
  return typeof update === "function" ? update : () => update;
};

const open = (
  search,
  { isNewOrder = true, workflowType = "clinical" } = {},
) => {
  routing.location = { pathname: `/order/${workflowType}/enter`, search };
  return renderHook(() => useExternalOrder({ workflowType, isNewOrder }));
};

describe("useExternalOrder", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    configuration.configurationProperties = { ...ACCEPTING };
    context.orderId = null;
    context.labNumber = null;
    context.orderData = { sampleOrderItems: {} };
    context.orderSession = "session-1";
    context.externalOrder = null;
    api.fetchPatientByGuid.mockResolvedValue(patient);
  });

  it("does nothing on a plain new order", () => {
    const { result } = open("");

    expect(result.current.status).toBe(EXTERNAL_ORDER_STATUS.NONE);
    expect(result.current.holdsForm).toBe(false);
    expect(api.fetchExternalOrder).not.toHaveBeenCalled();
  });

  it("does not read an order while a saved order is open", () => {
    const { result } = open("?externalOrder=ORD-1", { isNewOrder: false });

    expect(result.current.status).toBe(EXTERNAL_ORDER_STATUS.NONE);
    expect(api.fetchExternalOrder).not.toHaveBeenCalled();
  });

  it("says the setting is off instead of filling in the order, and leaves the form open", () => {
    configuration.configurationProperties = {
      ...ACCEPTING,
      ACCEPT_EXTERNAL_ORDERS: "false",
    };
    const { result } = open("?externalOrder=ORD-1&labNo=DEV01");

    expect(result.current.status).toBe(EXTERNAL_ORDER_STATUS.DISABLED);
    expect(result.current.holdsForm).toBe(false);
    expect(result.current.labNo).toBe("");
    expect(api.fetchExternalOrder).not.toHaveBeenCalled();
    expect(context.setOrderData).not.toHaveBeenCalled();
  });

  it("holds the form until the settings are known", () => {
    configuration.configurationProperties = {};
    const { result } = open("?externalOrder=ORD-1");

    expect(result.current.status).toBe(EXTERNAL_ORDER_STATUS.LOADING);
    expect(result.current.holdsForm).toBe(true);
    expect(api.fetchExternalOrder).not.toHaveBeenCalled();
  });

  it("fills in the patient, requester, site, samples, order number and lab number", async () => {
    api.fetchExternalOrder.mockResolvedValue(lookup(clinicalOrder));
    const { result } = open("?externalOrder=ORD-1&labNo=DEV01");

    await waitFor(() =>
      expect(result.current.status).toBe(EXTERNAL_ORDER_STATUS.LOADED),
    );
    expect(api.fetchExternalOrder).toHaveBeenCalledWith("ORD-1");
    expect(api.fetchPatientByGuid).toHaveBeenCalledWith("guid-1");
    expect(result.current.holdsForm).toBe(false);
    expect(result.current.labNo).toBe("DEV01");
    expect(result.current.patientNotFound).toBe(false);

    const orderData = applied(context.setOrderData)({
      sampleOrderItems: { requestDate: "12/08/2026" },
    });
    expect(orderData.patientProperties).toEqual({
      ...patient,
      patientUpdateStatus: "UPDATE",
    });
    expect(orderData.patientUpdateStatus).toBe("UPDATE");
    expect(orderData.sampleOrderItems).toEqual(
      expect.objectContaining({
        requestDate: "12/08/2026",
        externalOrderNumber: "ORD-1",
        labNo: "DEV01",
        providerId: "12",
        providerPersonId: "340",
        providerFirstName: "Grace",
        providerLastName: "Okello",
        referringSiteId: "7",
        referringSiteName: "Kasangati HC IV",
      }),
    );
    expect(applied(context.setSamples)()).toEqual([
      expect.objectContaining({
        index: 0,
        sampleTypeId: "3",
        sampleTypeName: "Plasma",
        tests: [{ id: "380", name: "HIV-1 Viral Load" }],
        collectionDate: "2026-12-07",
        collectionTime: "08:00",
      }),
    ]);
  });

  it("puts the order's clinical findings on the order, and leaves the field alone when it sent none", async () => {
    api.fetchExternalOrder.mockResolvedValue(
      lookup({
        ...clinicalOrder,
        clinicalFindings: {
          finding: {
            dictionaryId: 4321,
            code: 49727002,
            system: "http://snomed.info/sct",
            display: "Cough",
          },
        },
      }),
    );
    const { result } = open("?externalOrder=ORD-1");
    await waitFor(() =>
      expect(result.current.status).toBe(EXTERNAL_ORDER_STATUS.LOADED),
    );

    expect(
      applied(context.setOrderData)({ sampleOrderItems: {} }).sampleOrderItems
        .clinicalFindings,
    ).toEqual([
      {
        dictionaryId: "4321",
        code: "49727002",
        system: "http://snomed.info/sct",
        display: "Cough",
      },
    ]);

    vi.clearAllMocks();
    api.fetchPatientByGuid.mockResolvedValue(patient);
    api.fetchExternalOrder.mockResolvedValue(lookup(clinicalOrder));
    const second = open("?externalOrder=ORD-3");
    await waitFor(() =>
      expect(second.result.current.status).toBe(EXTERNAL_ORDER_STATUS.LOADED),
    );
    expect(
      applied(context.setOrderData)({ sampleOrderItems: {} }).sampleOrderItems,
    ).not.toHaveProperty("clinicalFindings");
  });

  it("reads the order named by ?ID=", async () => {
    api.fetchExternalOrder.mockResolvedValue(lookup(clinicalOrder));
    const { result } = open("?ID=ORD-2");

    await waitFor(() =>
      expect(result.current.status).toBe(EXTERNAL_ORDER_STATUS.LOADED),
    );
    expect(api.fetchExternalOrder).toHaveBeenCalledWith("ORD-2");
    expect(result.current.labNo).toBe("");
  });

  it("keeps the order's lab number field free when no lab number came with it", async () => {
    api.fetchExternalOrder.mockResolvedValue(lookup(clinicalOrder));
    const { result } = open("?externalOrder=ORD-1");

    await waitFor(() =>
      expect(result.current.status).toBe(EXTERNAL_ORDER_STATUS.LOADED),
    );
    const orderData = applied(context.setOrderData)({
      sampleOrderItems: { labNo: "" },
    });
    expect(orderData.sampleOrderItems.labNo).toBe("");
  });

  it("says the patient was not found when no patient here has the order's guid", async () => {
    api.fetchExternalOrder.mockResolvedValue(lookup(clinicalOrder));
    api.fetchPatientByGuid.mockResolvedValue(null);
    const { result } = open("?externalOrder=ORD-1");

    await waitFor(() =>
      expect(result.current.status).toBe(EXTERNAL_ORDER_STATUS.LOADED),
    );
    expect(result.current.patientNotFound).toBe(true);
    const orderData = applied(context.setOrderData)({ sampleOrderItems: {} });
    expect(orderData.patientProperties).toBeUndefined();
  });

  it("reports the provider's message when the order is not found", async () => {
    api.fetchExternalOrder.mockResolvedValue({
      fieldmessage: { message: "Order not found", formfield: "empty" },
    });
    const { result } = open("?externalOrder=ORD-404");

    await waitFor(() =>
      expect(result.current.status).toBe(EXTERNAL_ORDER_STATUS.FAILED),
    );
    expect(result.current.message).toBe("Order not found");
    expect(result.current.holdsForm).toBe(false);
    expect(context.setOrderData).not.toHaveBeenCalled();
  });

  it("reports a lookup that fails", async () => {
    vi.spyOn(console, "error").mockImplementation(() => {});
    api.fetchExternalOrder.mockRejectedValue(new Error("HTTP 500"));
    const { result } = open("?externalOrder=ORD-1");

    await waitFor(() =>
      expect(result.current.status).toBe(EXTERNAL_ORDER_STATUS.FAILED),
    );
    expect(result.current.message).toBe("");
    expect(context.setOrderData).not.toHaveBeenCalled();
  });

  it("opens an order of another lane in that lane, with its lab number", async () => {
    api.fetchExternalOrder.mockResolvedValue(
      lookup({ ...clinicalOrder, domain: "E" }),
    );
    const { result } = open("?externalOrder=ORD-1&labNo=DEV01");

    await waitFor(() =>
      expect(routing.replace).toHaveBeenCalledWith(
        "/order/environmental/enter?externalOrder=ORD-1&labNo=DEV01",
      ),
    );
    expect(result.current.holdsForm).toBe(true);
    expect(context.setOrderData).not.toHaveBeenCalled();
  });

  it("does not look up a patient for an environmental order", async () => {
    api.fetchExternalOrder.mockResolvedValue(
      lookup({ ...clinicalOrder, domain: "E" }),
    );
    const { result } = open("?externalOrder=ORD-1", {
      workflowType: "environmental",
    });

    await waitFor(() =>
      expect(result.current.status).toBe(EXTERNAL_ORDER_STATUS.LOADED),
    );
    expect(api.fetchPatientByGuid).not.toHaveBeenCalled();
    expect(result.current.patientNotFound).toBe(false);
  });

  it("files an awaiting panel with its tests under the sample type chosen", async () => {
    api.fetchExternalOrder.mockResolvedValue(
      lookup({
        ...clinicalOrder,
        sampleTypes: "",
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
      }),
    );
    api.fetchSampleTypeTests.mockResolvedValue({
      tests: [
        { id: "387", name: "White Blood Cells" },
        { id: "401", name: "Hemoglobin" },
        { id: "500", name: "Not in the panel" },
      ],
      panels: [{ id: "2", name: "NFS", testIds: "387,401" }],
    });
    const { result } = open("?externalOrder=ORD-1");
    await waitFor(() =>
      expect(result.current.awaitingSpecimen).toHaveLength(1),
    );
    expect(applied(context.setSamples)()).toEqual([
      expect.objectContaining({ index: 0, sampleTypeId: "" }),
    ]);

    await act(() =>
      result.current.chooseSampleType(result.current.awaitingSpecimen[0], "4"),
    );

    expect(api.fetchSampleTypeTests).toHaveBeenCalledWith("4");
    const samples = applied(context.setSamples)([
      { index: 0, sampleTypeId: "", tests: [], panels: [] },
    ]);
    expect(samples).toEqual([
      expect.objectContaining({
        sampleTypeId: "4",
        sampleTypeName: "Whole Blood",
        panels: [{ id: "2", name: "NFS", testIds: "387,401" }],
        tests: [
          { id: "387", name: "White Blood Cells" },
          { id: "401", name: "Hemoglobin" },
        ],
      }),
    ]);
    expect(result.current.awaitingSpecimen).toEqual([]);
  });

  it("names the saved order in the address, so a reload does not start a second order", async () => {
    api.fetchExternalOrder.mockResolvedValue(lookup(clinicalOrder));
    const { result, rerender } = open("?externalOrder=ORD-1");
    await waitFor(() =>
      expect(result.current.status).toBe(EXTERNAL_ORDER_STATUS.LOADED),
    );
    expect(routing.replace).not.toHaveBeenCalled();

    context.orderId = "55";
    context.labNumber = "DEV01";
    rerender();

    expect(routing.replace).toHaveBeenCalledWith(
      "/order/clinical/enter?order=DEV01",
    );
  });

  describe("coming back to Enter Order from another step", () => {
    const keptOrder = async () => {
      api.fetchExternalOrder.mockResolvedValue(
        lookup({
          ...clinicalOrder,
          sampleTypes: "",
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
        }),
      );
      const { result, unmount } = open("?externalOrder=ORD-1&labNo=DEV01");
      await waitFor(() =>
        expect(result.current.awaitingSpecimen).toHaveLength(1),
      );
      unmount();
      return context.keepExternalOrder.mock.calls.at(-1)[0];
    };

    it("keeps the filled-in order with the order's session", async () => {
      const kept = await keptOrder();

      expect(kept).toEqual(
        expect.objectContaining({
          orderSession: "session-1",
          externalOrderId: "ORD-1",
          labNo: "DEV01",
          state: expect.objectContaining({
            status: EXTERNAL_ORDER_STATUS.LOADED,
            awaitingSpecimen: [expect.objectContaining({ name: "NFS" })],
          }),
        }),
      );
    });

    it("shows the kept order again, with the tests still waiting, without reading it again", async () => {
      context.externalOrder = await keptOrder();
      context.orderData = {
        sampleOrderItems: { externalOrderNumber: "ORD-1" },
      };
      api.fetchExternalOrder.mockClear();

      const { result } = open("", { isNewOrder: false });

      expect(result.current.status).toBe(EXTERNAL_ORDER_STATUS.LOADED);
      expect(result.current.externalOrderId).toBe("ORD-1");
      expect(result.current.labNo).toBe("DEV01");
      expect(result.current.awaitingSpecimen).toEqual([
        expect.objectContaining({ name: "NFS" }),
      ]);
      expect(api.fetchExternalOrder).not.toHaveBeenCalled();
    });

    it("keeps a sample type chosen for a waiting test", async () => {
      await keptOrder();
      api.fetchSampleTypeTests.mockResolvedValue({
        tests: [{ id: "387", name: "White Blood Cells" }],
        panels: [{ id: "2", name: "NFS", testIds: "387" }],
      });
      context.externalOrder = context.keepExternalOrder.mock.calls.at(-1)[0];
      context.orderData = {
        sampleOrderItems: { externalOrderNumber: "ORD-1" },
      };
      const { result } = open("", { isNewOrder: false });

      await act(() =>
        result.current.chooseSampleType(
          result.current.awaitingSpecimen[0],
          "4",
        ),
      );

      expect(
        context.keepExternalOrder.mock.calls.at(-1)[0].state.awaitingSpecimen,
      ).toEqual([]);
    });

    it("does not show it on a new order", async () => {
      context.externalOrder = await keptOrder();
      context.orderData = {
        sampleOrderItems: { externalOrderNumber: "ORD-1" },
      };

      const { result } = open("");

      expect(result.current.status).toBe(EXTERNAL_ORDER_STATUS.NONE);
      expect(result.current.awaitingSpecimen).toEqual([]);
    });

    it("does not show it on an order of another session", async () => {
      context.externalOrder = await keptOrder();
      context.orderData = {
        sampleOrderItems: { externalOrderNumber: "ORD-1" },
      };
      context.orderSession = "session-2";

      const { result } = open("", { isNewOrder: false });

      expect(result.current.status).toBe(EXTERNAL_ORDER_STATUS.NONE);
    });

    it("does not show it once the form holds another order", async () => {
      context.externalOrder = await keptOrder();
      context.orderData = { sampleOrderItems: { externalOrderNumber: "" } };

      const { result } = open("", { isNewOrder: false });

      expect(result.current.status).toBe(EXTERNAL_ORDER_STATUS.NONE);
      expect(result.current.externalOrderId).toBeFalsy();
    });

    it("leaves an address that already names the saved order as it is", async () => {
      context.externalOrder = await keptOrder();
      context.orderData = {
        sampleOrderItems: { externalOrderNumber: "ORD-1" },
      };
      context.orderId = "55";
      context.labNumber = "DEV01";
      routing.replace.mockClear();

      open("?order=DEV01", { isNewOrder: false });

      expect(routing.replace).not.toHaveBeenCalled();
    });
  });
});
