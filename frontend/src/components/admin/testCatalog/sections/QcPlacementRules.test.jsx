/**
 * QcPlacementRules (OGC-1200 FR-I1): the rules a test's workplan batches are
 * laid out by, and the line saying what a 40-sample batch comes to. The
 * component is controlled, so each test drives it through a small holder and
 * reads back the rules it hands up.
 */
import React, { useState } from "react";
import { vi } from "vitest";
import { fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import QcPlacementRules from "./QcPlacementRules";
import { EMPTY_PLACEMENT, placementFrom } from "./qcPlacement";
import messages from "../../../../languages/en.json";

const Holder = ({ initial, onRules }) => {
  const [rules, setRules] = useState(placementFrom(initial));
  return (
    <QcPlacementRules
      rules={rules}
      onChange={(next) => {
        setRules(next);
        onRules(next);
      }}
    />
  );
};

const renderRules = (initial = null) => {
  const onRules = vi.fn();
  render(
    <IntlProvider locale="en" messages={messages}>
      <Holder initial={initial} onRules={onRules} />
    </IntlProvider>,
  );
  return { last: () => onRules.mock.calls.at(-1)[0] };
};

describe("QcPlacementRules", () => {
  it("says a batch keeps its sample order when no rule is set", () => {
    renderRules();
    expect(screen.getByTestId("qc-placement-preview")).toHaveTextContent(
      messages["admin.testCatalog.qc.placement.previewNone"],
    );
    expect(screen.getByTestId("qc-placement-blanks-start")).toHaveValue(0);
    expect(screen.getByTestId("qc-placement-blank-every")).toHaveValue(null);
  });

  it("previews the FRS example: 40 samples come to 48 positions", () => {
    renderRules({
      ...EMPTY_PLACEMENT,
      blanksAtStart: 1,
      controlsAtStart: ["LOW", "NORMAL"],
      controlsAtEnd: ["NORMAL"],
      duplicateEvery: 10,
    });
    expect(screen.getByTestId("qc-placement-preview")).toHaveTextContent(
      "A batch of 40 samples comes to 48 positions. Blanks: 1. Controls: 3 (start: Low, Normal; end: Normal). Duplicates: 4.",
    );
  });

  it("keeps the levels in Low, Normal, High order whatever order they are ticked in", () => {
    const { last } = renderRules();
    fireEvent.click(
      screen.getByLabelText("High", {
        selector: "#qc-placement-controlsAtStart-HIGH",
      }),
    );
    fireEvent.click(
      screen.getByLabelText("Low", {
        selector: "#qc-placement-controlsAtStart-LOW",
      }),
    );
    expect(last().controlsAtStart).toEqual(["LOW", "HIGH"]);
    fireEvent.click(
      screen.getByLabelText("High", {
        selector: "#qc-placement-controlsAtStart-HIGH",
      }),
    );
    expect(last().controlsAtStart).toEqual(["LOW"]);
    expect(last().controlsAtEnd).toEqual([]);
  });

  it("hands up numbers, and an emptied interval as no interval", () => {
    const { last } = renderRules({ ...EMPTY_PLACEMENT, blankEvery: 5 });
    fireEvent.change(screen.getByTestId("qc-placement-blanks-start"), {
      target: { value: "2" },
    });
    expect(last().blanksAtStart).toBe(2);
    fireEvent.change(screen.getByTestId("qc-placement-blank-every"), {
      target: { value: "" },
    });
    expect(last().blankEvery).toBeNull();
    fireEvent.change(screen.getByTestId("qc-placement-duplicate-every"), {
      target: { value: "10" },
    });
    expect(last().duplicateEvery).toBe(10);
  });

  it("sets a repeating control by level and interval, and clears the level with None", () => {
    const { last } = renderRules();
    fireEvent.change(screen.getByTestId("qc-placement-control-level"), {
      target: { value: "NORMAL" },
    });
    fireEvent.change(screen.getByTestId("qc-placement-control-every"), {
      target: { value: "20" },
    });
    expect(last()).toMatchObject({
      controlEveryLevel: "NORMAL",
      controlEvery: 20,
    });
    expect(screen.getByTestId("qc-placement-preview")).toHaveTextContent(
      "Controls: 1",
    );
    fireEvent.change(screen.getByTestId("qc-placement-control-level"), {
      target: { value: "" },
    });
    expect(last().controlEveryLevel).toBeNull();
  });

  it("switches the duplicate pick to the technician", () => {
    const { last } = renderRules({ ...EMPTY_PLACEMENT, duplicateEvery: 10 });
    expect(screen.getByLabelText("Every Nth sample")).toBeChecked();
    fireEvent.click(screen.getByLabelText("The technician picks"));
    expect(last().duplicatePick).toBe("TECHNICIAN");
  });
});
