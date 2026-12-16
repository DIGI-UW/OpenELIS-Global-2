import React, { useEffect, useRef } from "react";
import { render } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { describe, expect, it, vi, beforeEach } from "vitest";
import { OrderProvider, useOrderContext } from "./OrderContext";
import {
  postToOpenElisServerFullResponse,
  getFromOpenElisServer,
} from "../utils/Utils";

vi.mock("react-router-dom", () => ({
  useLocation: () => ({ pathname: "/order/clinical/collect", search: "" }),
}));

vi.mock("../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerFullResponse: vi.fn(),
  putToOpenElisServer: vi.fn(),
}));

const SERUM_PANEL = {
  panel: { id: "4", name: "Serologie VIH", testIds: "39,40" },
  tests: [
    { id: "39", name: "HIV-1" },
    { id: "40", name: "HIV-2" },
  ],
};

const AssignThenSave = ({ assign }) => {
  const context = useOrderContext();
  const step = useRef("seed");
  useEffect(() => {
    context.setSamples([
      {
        sampleTypeId: "2",
        tests: [{ id: "4", name: "Créatinine" }],
        panels: [],
      },
    ]);
  }, []);
  useEffect(() => {
    if (step.current === "seed" && context.samples[0]?.sampleTypeId === "2") {
      step.current = "assigned";
      assign(context.assignTestToSample);
    } else if (step.current === "assigned") {
      step.current = "saved";
      context.saveOrder().catch(() => {});
    }
  }, [context.samples]);
  return null;
};

const savedSample = async () => {
  await waitFor(() =>
    expect(postToOpenElisServerFullResponse).toHaveBeenCalled(),
  );
  const { sampleXML } = JSON.parse(
    postToOpenElisServerFullResponse.mock.calls[0][1],
  );
  return sampleXML.match(/<sample [^>]*\/>/)[0];
};

describe("a panel assigned to an existing sample on Prepare Samples (OGC-1745)", () => {
  beforeEach(() => {
    postToOpenElisServerFullResponse.mockReset();
    getFromOpenElisServer.mockReset();
    postToOpenElisServerFullResponse.mockImplementation((url, payload, cb) =>
      cb(undefined),
    );
  });

  it("orders the panel's tests under the panel, never the test that shares the panel's id", async () => {
    render(
      <OrderProvider workflowType="clinical">
        <AssignThenSave
          assign={(assignTestToSample) =>
            assignTestToSample("4", "Serologie VIH", true, 0, SERUM_PANEL)
          }
        />
      </OrderProvider>,
    );

    const sample = await savedSample();
    expect(sample).toContain("tests='4,39,40'");
    expect(sample).toContain("panels='4'");
  });

  it("still adds a lone test to the sample", async () => {
    render(
      <OrderProvider workflowType="clinical">
        <AssignThenSave
          assign={(assignTestToSample) =>
            assignTestToSample("7", "Amylase", false, 0)
          }
        />
      </OrderProvider>,
    );

    const sample = await savedSample();
    expect(sample).toContain("tests='4,7'");
    expect(sample).toContain("panels=''");
  });
});
