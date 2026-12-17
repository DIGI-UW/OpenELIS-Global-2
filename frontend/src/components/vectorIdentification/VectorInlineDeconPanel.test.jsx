import React from "react";
import { render, fireEvent, waitForElement } from "@testing-library/react";
import { IntlProvider } from "react-intl";
import { vi, describe, it, expect } from "vitest";
import { NotificationContext } from "../layout/Layout";
import { VectorDeconvolutionAPI } from "./VectorIdentificationService";
import VectorInlineDeconPanel from "./VectorInlineDeconPanel";
import messages from "../../languages/en.json";

vi.mock("../layout/Layout", async () => {
  const React = await import("react");
  return { NotificationContext: React.createContext({}) };
});
vi.mock("./VectorIdentificationService", () => ({
  VectorSamplingSiteAPI: { getAll: vi.fn().mockResolvedValue([]) },
  VectorDeconvolutionAPI: {
    previewReflexes: vi.fn().mockResolvedValue({ poolTests: [] }),
    getAvailablePanelTests: vi.fn().mockResolvedValue([]),
    initiate: vi.fn(),
  },
}));

describe("pool-count validation", () => {
  it("renders the server counts with the active translation, preserving the unsaved split", async () => {
    const addNotification = vi.fn();
    const onInitiated = vi.fn();
    const error = new Error("Do not display this fallback");
    error.payload = {
      messageKey: "vectorDec.error.poolCountExceedsMembers",
      messageArgs: { max: "2", requested: "3" },
    };
    VectorDeconvolutionAPI.initiate.mockRejectedValue(error);
    const view = render(
      <IntlProvider
        locale="fr"
        messages={{
          ...messages,
          "vectorDec.error.poolCountExceedsMembers":
            "Demande : {requested}. Maximum : {max}.",
        }}
      >
        <NotificationContext.Provider
          value={{ addNotification, setNotificationVisible: vi.fn() }}
        >
          <VectorInlineDeconPanel
            vectorPoolId={700}
            accessionNumber="TEST"
            specimens={Array.from({ length: 6 }, (_, i) => ({
              sampleItemId: i + 1,
            }))}
            onInitiated={onInitiated}
          />
        </NotificationContext.Provider>
      </IntlProvider>,
    );
    fireEvent.click(
      view.getByText(messages["vectorDec.button.previewGrouping"], {
        exact: false,
      }),
    );
    fireEvent.click(view.getByText(messages["vectorDec.button.savePools"]));
    await waitForElement(() => {
      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          message: "Demande : 3. Maximum : 2.",
        }),
      );
      return view.getByText(messages["vectorDec.button.savePools"]);
    });
    expect(onInitiated).not.toHaveBeenCalled();
    expect(VectorDeconvolutionAPI.initiate).toHaveBeenCalledWith(
      expect.objectContaining({ poolCount: 3 }),
    );
  });
});

describe("success message", () => {
  it("names the sub-pools created and their label range, not the specimens moved", async () => {
    const addNotification = vi.fn();
    VectorDeconvolutionAPI.initiate.mockResolvedValue({
      parentSampleId: 700,
      vectorPoolId: 700,
      childSampleItemIds: [1, 2, 3, 4, 5, 6],
      childExternalIds: [null, null, null, null, null, null],
      childPoolIds: [11, 12, 13],
      childPoolExternalIds: ["TEST-P01-S1", "TEST-P01-S2", "TEST-P01-S3"],
      testOrdersCreated: 3,
      newDeconvolutionStatus: "IN_PROGRESS",
      aliquotCount: 6,
    });
    const view = render(
      <IntlProvider locale="en" messages={messages}>
        <NotificationContext.Provider
          value={{ addNotification, setNotificationVisible: vi.fn() }}
        >
          <VectorInlineDeconPanel
            vectorPoolId={700}
            accessionNumber="TEST"
            specimens={Array.from({ length: 6 }, (_, i) => ({
              sampleItemId: i + 1,
            }))}
            onInitiated={vi.fn()}
          />
        </NotificationContext.Provider>
      </IntlProvider>,
    );
    fireEvent.click(
      view.getByText(messages["vectorDec.button.previewGrouping"], {
        exact: false,
      }),
    );
    fireEvent.click(view.getByText(messages["vectorDec.button.savePools"]));

    await waitForElement(() => {
      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          message:
            "3 sub-pools created (TEST-P01-S1–TEST-P01-S3), 3 test orders queued. Status → Deconvolution In Progress.",
        }),
      );
      return view.container;
    });
  });

  it("has an English message for the test selection heading and hint", () => {
    expect(messages["vectorDec.testSelection.heading"]).toBe(
      "Tests for sub-pools",
    );
    expect(messages["vectorDec.testSelection.hint"]).toBe(
      "Uncheck to exclude a test from sub-pools.",
    );
  });
});
