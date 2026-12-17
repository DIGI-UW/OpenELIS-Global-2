import React from "react";
import { act, fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { vi } from "vitest";
import messages from "../../../../languages/en.json";

const { getFromOpenElisServer, modal } = vi.hoisted(() => ({
  getFromOpenElisServer: vi.fn(),
  modal: { props: null },
}));
vi.mock("../../../utils/Utils", () => ({ getFromOpenElisServer }));
vi.mock("./TestAssignmentModal", () => ({
  default: (props) => {
    modal.props = props;
    return null;
  },
}));

import RequestedTestsSection from "./RequestedTestsSection";
import TestAssignmentModal from "./TestAssignmentModal";

const PANEL = { id: "4", name: "Serologie VIH", testIds: "39,40" };
const samples = [
  {
    sampleTypeId: "2",
    sampleTypeName: "Serum",
    tests: [
      { id: "4", name: "Créatinine" },
      { id: "7", name: "Amylase" },
    ],
    panels: [PANEL],
  },
];
const SERUM_TESTS = {
  tests: [
    { id: "4", name: "Créatinine" },
    { id: "39", name: "HIV-1" },
    { id: "40", name: "HIV-2" },
  ],
  panels: [PANEL],
};

const answer = (sampleTypeTests) => (url, callback) => {
  if (url.startsWith("/rest/test-sample-types")) {
    const serum = [{ id: "2", name: "Serum" }];
    callback({
      tests: [
        { testId: "4", compatibleSampleTypes: serum },
        { testId: "7", compatibleSampleTypes: serum },
      ],
      panels: [{ panelId: "4", compatibleSampleTypes: serum }],
    });
  } else {
    callback(sampleTypeTests);
  }
};

const renderSection = (props) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <RequestedTestsSection
        samples={samples}
        sampleTypes={[{ id: "2", value: "Serum" }]}
        isReadOnly={false}
        {...props}
      />
    </IntlProvider>,
  );

const ROW = { panel: 0, creatinine: 1, amylase: 2 };

const assignFrom = (row, sampleIndex, createNew) => {
  fireEvent.click(screen.getAllByText("+ Serum")[row]);
  act(() => modal.props.onAssign(sampleIndex, createNew));
};

const addedSample = (setSamples) => {
  expect(setSamples).toHaveBeenCalledTimes(1);
  const next = setSamples.mock.calls[0][0];
  const updated = typeof next === "function" ? next(samples) : next;
  expect(updated).toHaveLength(2);
  return updated[1];
};

describe("RequestedTestsSection placing a requested item on a sample (OGC-1745)", () => {
  beforeEach(() => {
    modal.props = null;
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation(answer(SERUM_TESTS));
  });

  it("a new sample made from a test row carries no unit, so the save is not refused", () => {
    const setSamples = vi.fn();
    renderSection({ setSamples, assignTestToSample: vi.fn() });

    assignFrom(ROW.amylase, null, true);

    const sample = addedSample(setSamples);
    expect(sample.quantityUnit).toBe("");
    expect(sample.tests).toEqual([{ id: "7", name: "Amylase" }]);
    expect(sample.panels).toEqual([]);
    expect(sample.sampleTypeId).toBe("2");
    expect(sample.index).toBe(1);
    expect(sample.receivedDate).not.toBe("");
  });

  it("a new sample made from a panel row orders the panel's tests for that type", () => {
    const setSamples = vi.fn();
    renderSection({ setSamples, assignTestToSample: vi.fn() });

    assignFrom(ROW.panel, null, true);

    expect(getFromOpenElisServer).toHaveBeenCalledWith(
      "/rest/sample-type-tests?sampleType=2",
      expect.any(Function),
    );
    const sample = addedSample(setSamples);
    expect(sample.panels).toEqual([PANEL]);
    expect(sample.tests).toEqual([
      { id: "39", name: "HIV-1" },
      { id: "40", name: "HIV-2" },
    ]);
    expect(sample.quantityUnit).toBe("");
  });

  it("a panel added to an existing sample brings its tests, never its id as a test", () => {
    const assignTestToSample = vi.fn();
    renderSection({ setSamples: vi.fn(), assignTestToSample });

    assignFrom(ROW.panel, 0, false);

    expect(assignTestToSample).toHaveBeenCalledWith(
      "4",
      "Serologie VIH",
      true,
      0,
      {
        panel: PANEL,
        tests: [
          { id: "39", name: "HIV-1" },
          { id: "40", name: "HIV-2" },
        ],
      },
    );
  });

  it.each([
    ["none of its tests is set up for the type", { tests: [], panels: [] }],
    ["the type's tests could not be loaded", undefined],
  ])(
    "a panel is not placed, and the user is told why, when %s",
    (_case, sampleTypeTests) => {
      getFromOpenElisServer.mockImplementation(answer(sampleTypeTests));
      const setSamples = vi.fn();
      const assignTestToSample = vi.fn();
      renderSection({ setSamples, assignTestToSample });

      assignFrom(ROW.panel, 0, false);
      assignFrom(ROW.panel, null, true);

      expect(setSamples).not.toHaveBeenCalled();
      expect(assignTestToSample).not.toHaveBeenCalled();
      expect(screen.getByTestId("assign-error")).toHaveTextContent(
        "Serologie VIH was not assigned: none of its tests could be found for Serum.",
      );
    },
  );
});

describe("RequestedTestsSection panel rows", () => {
  it.each([
    ["39", "(1 test)"],
    ["39,40", "(2 tests)"],
  ])("counts a panel of %s as %s", (testIds, shown) => {
    getFromOpenElisServer.mockImplementation(answer(SERUM_TESTS));
    render(
      <IntlProvider locale="en" messages={messages}>
        <RequestedTestsSection
          samples={[{ ...samples[0], panels: [{ ...PANEL, testIds }] }]}
          sampleTypes={[{ id: "2", value: "Serum" }]}
          setSamples={vi.fn()}
          assignTestToSample={vi.fn()}
          isReadOnly={false}
        />
      </IntlProvider>,
    );

    expect(
      document
        .querySelector(".panel-test-count")
        .textContent.replace(/\s+/g, " "),
    ).toBe(shown);
  });
});

describe("TestAssignmentModal", () => {
  it("lists what a sample already has in the user's language", async () => {
    const actual = await vi.importActual("./TestAssignmentModal");
    const RealModal = actual.default;
    expect(RealModal).not.toBe(TestAssignmentModal);
    render(
      <IntlProvider
        locale="fr"
        messages={{
          ...messages,
          "collect.assign.currentlyHas": "Contient : {items}",
        }}
      >
        <RealModal
          isOpen
          onClose={() => {}}
          onAssign={() => {}}
          test={PANEL}
          sampleType={{ id: "2", name: "Serum" }}
          existingSamples={[
            { index: 0, tests: [{ id: "4", name: "Créatinine" }], panels: [] },
          ]}
        />
      </IntlProvider>,
    );

    expect(screen.getByText("Contient : Créatinine")).toBeInTheDocument();
  });

  it("names each existing sample of the type, so two tubes of it can be told apart", async () => {
    const { default: RealModal } = await vi.importActual(
      "./TestAssignmentModal",
    );
    render(
      <IntlProvider locale="en" messages={messages}>
        <RealModal
          isOpen
          onClose={() => {}}
          onAssign={() => {}}
          test={PANEL}
          sampleType={{ id: "2", name: "Serum" }}
          existingSamples={[
            { index: 0, tests: [{ id: "7", name: "Amylase" }], panels: [] },
            { index: 2, tests: [], panels: [] },
          ]}
        />
      </IntlProvider>,
    );

    expect(screen.getByText("Add to Sample 1 (Serum)")).toBeInTheDocument();
    expect(screen.getByText("Add to Sample 3 (Serum)")).toBeInTheDocument();
    expect(
      screen.getByText("Creates a new sample that needs its own collection"),
    ).toBeInTheDocument();
    expect(screen.queryByText(/Select sample type/)).toBeNull();
  });
});
