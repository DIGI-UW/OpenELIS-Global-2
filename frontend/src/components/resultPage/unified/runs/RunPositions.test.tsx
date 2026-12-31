import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../../languages/en.json";

const { utilsMock } = vi.hoisted(() => ({
  utilsMock: {
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServerJsonResponse: vi.fn(),
    putToOpenElisServerJsonResponse: vi.fn(),
    deleteFromOpenElisServerFullResponse: vi.fn(),
  },
}));

vi.mock("../../../utils/Utils", () => utilsMock);

import RunPositions, { RunPositionLine } from "./RunPositions";

const line = (
  position: number,
  kind: RunPositionLine["kind"],
  extra: Partial<RunPositionLine> = {},
): RunPositionLine => ({
  id: 100 + position,
  position,
  kind,
  testId: "7",
  testName: "Glucose",
  filled: false,
  required: false,
  ...extra,
});

const PLAN: RunPositionLine[] = [
  line(1, "BLANK", { required: true }),
  line(2, "CONTROL", { controlLevel: "NORMAL", filled: true, outcome: "PASS" }),
  line(3, "SAMPLE", { analysisId: "501", accession: "DEV0126000001" }),
  line(4, "DUPLICATE", {
    parentAnalysisId: "501",
    parentAccession: "DEV0126000001",
  }),
  line(5, "SAMPLE", { analysisId: "502", accession: "DEV0126000002" }),
  line(6, "CONTROL", { controlLevel: "NORMAL" }),
];

const renderPositions = (
  plan: unknown = PLAN,
  active = true,
  onChanged = vi.fn(),
) => {
  utilsMock.getFromOpenElisServer.mockImplementation(
    (_url: string, callback: (r: unknown) => void) => callback(plan),
  );
  return render(
    <IntlProvider locale="en" messages={messages}>
      <RunPositions runId={9} active={active} onChanged={onChanged} />
    </IntlProvider>,
  );
};

const rowText = (position: number) =>
  screen.getByTestId(`run-position-${position}`).textContent;

describe("OGC-1200 FR-I2 a run's positions", () => {
  beforeEach(() => {
    Object.values(utilsMock).forEach((mock) => mock.mockReset());
  });

  it("lists each place with what sits there and whether its QC is recorded", () => {
    renderPositions();

    expect(utilsMock.getFromOpenElisServer.mock.calls[0][0]).toBe(
      "/rest/result-runs/9/positions",
    );
    expect(rowText(1)).toContain("Blank");
    expect(rowText(1)).toContain("Not recorded (required)");
    expect(rowText(2)).toContain("Normal");
    expect(rowText(2)).toContain("Pass");
    expect(rowText(3)).toContain("DEV0126000001");
    expect(rowText(4)).toContain("Duplicate of DEV0126000001");
    expect(rowText(6)).toContain("Not recorded");
    expect(rowText(6)).not.toContain("required");
  });

  it("shows nothing for a run with no plan", () => {
    renderPositions([]);
    expect(screen.queryByTestId("run-positions")).not.toBeInTheDocument();
  });

  it("offers no changes on a closed run", () => {
    renderPositions(PLAN, false);
    expect(screen.queryByTestId("run-position-add")).not.toBeInTheDocument();
    expect(screen.queryByTestId("run-position-up-3")).not.toBeInTheDocument();
  });

  it("moves a place and shows the positions the server answers with", () => {
    const onChanged = vi.fn();
    renderPositions(PLAN, true, onChanged);
    utilsMock.putToOpenElisServerJsonResponse.mockImplementation(
      (_url: string, _body: string, callback: (r: unknown) => void) =>
        callback([
          { ...PLAN[1], position: 1 },
          { ...PLAN[0], position: 2 },
          ...PLAN.slice(2),
        ]),
    );

    expect(screen.getByTestId("run-position-up-1")).toBeDisabled();
    fireEvent.click(screen.getByTestId("run-position-down-1"));

    const [url, body] = utilsMock.putToOpenElisServerJsonResponse.mock.calls[0];
    expect(url).toBe("/rest/result-runs/9/positions/101");
    expect(JSON.parse(body)).toEqual({ position: 2 });
    expect(rowText(1)).toContain("Control");
    expect(rowText(2)).toContain("Blank");
    expect(onChanged).toHaveBeenCalledTimes(1);
  });

  it("removes only an unrecorded QC place, after asking", async () => {
    renderPositions();
    expect(
      screen.queryByTestId("run-position-remove-3"),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByTestId("run-position-remove-2"),
    ).not.toBeInTheDocument();
    utilsMock.deleteFromOpenElisServerFullResponse.mockImplementation(
      (_url: string, callback: (r: unknown) => void) =>
        callback({
          ok: true,
          status: 200,
          text: () =>
            Promise.resolve(
              JSON.stringify(
                PLAN.slice(1).map((each, i) => ({ ...each, position: i + 1 })),
              ),
            ),
        }),
    );

    fireEvent.click(screen.getByTestId("run-position-remove-1"));
    expect(
      screen.getByText(
        "The Blank at position 1 is taken out of the run, and the places after it move up.",
      ),
    ).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "danger Remove" }));

    expect(
      utilsMock.deleteFromOpenElisServerFullResponse.mock.calls[0][0],
    ).toBe("/rest/result-runs/9/positions/101");
    await waitFor(() => expect(rowText(1)).toContain("Control"));
  });

  it("adds a control of a chosen level at a chosen place", () => {
    const onChanged = vi.fn();
    renderPositions(PLAN, true, onChanged);
    utilsMock.postToOpenElisServerJsonResponse.mockImplementation(
      (_url: string, _body: string, callback: (r: unknown) => void) =>
        callback(PLAN),
    );

    fireEvent.click(screen.getByTestId("run-position-add"));
    fireEvent.change(screen.getByLabelText("Kind"), {
      target: { value: "CONTROL" },
    });
    expect(screen.getByTestId("run-position-add-save")).toBeDisabled();
    fireEvent.change(screen.getByLabelText("Level"), {
      target: { value: "HIGH" },
    });
    fireEvent.change(screen.getByLabelText("At position"), {
      target: { value: "4" },
    });
    fireEvent.click(screen.getByTestId("run-position-add-save"));

    const [url, body] =
      utilsMock.postToOpenElisServerJsonResponse.mock.calls[0];
    expect(url).toBe("/rest/result-runs/9/positions");
    expect(JSON.parse(body)).toEqual({
      kind: "CONTROL",
      testId: "7",
      controlLevel: "HIGH",
      parentAnalysisId: null,
      position: 4,
    });
    expect(
      screen.queryByTestId("run-position-add-form"),
    ).not.toBeInTheDocument();
    expect(onChanged).toHaveBeenCalledTimes(1);
  });

  it("offers the test's samples as the duplicate's sample", () => {
    renderPositions();
    fireEvent.click(screen.getByTestId("run-position-add"));
    fireEvent.change(screen.getByLabelText("Kind"), {
      target: { value: "DUPLICATE" },
    });
    const parent = screen.getByLabelText("Duplicate of") as HTMLSelectElement;
    expect(Array.from(parent.options).map((o) => o.text)).toEqual([
      "Sample picked by the technician",
      "DEV0126000001",
      "DEV0126000002",
    ]);
  });

  it("shows the server's reason when a change is refused", () => {
    const onChanged = vi.fn();
    renderPositions(PLAN, true, onChanged);
    utilsMock.putToOpenElisServerJsonResponse.mockImplementation(
      (_url: string, _body: string, callback: (r: unknown) => void) =>
        callback({
          status: 400,
          message: "This run is closed; its positions can no longer change.",
        }),
    );

    fireEvent.click(screen.getByTestId("run-position-down-2"));

    expect(screen.getByTestId("run-positions-error")).toHaveTextContent(
      "This run is closed; its positions can no longer change.",
    );
    expect(rowText(2)).toContain("Control");
    expect(onChanged).not.toHaveBeenCalled();
  });
});

describe("OGC-1200 FR-I3 a planned duplicate's aliquot and label", () => {
  let openSpy: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    Object.values(utilsMock).forEach((mock) => mock.mockReset());
    openSpy = vi.spyOn(window, "open").mockImplementation(() => null);
  });

  afterEach(() => {
    openSpy.mockRestore();
  });

  const MADE = PLAN.map((each) =>
    each.position === 4
      ? {
          ...each,
          aliquotNumber: "DEV0126000001-1.1",
          aliquotLabel: "DEV0126000001.1.1",
        }
      : each,
  );

  it("offers the aliquot on a planned duplicate only, and never on a closed run", () => {
    renderPositions();
    expect(
      screen.getByTestId("run-position-aliquot-make-4"),
    ).toBeInTheDocument();
    [1, 2, 3, 5, 6].forEach((position) =>
      expect(
        screen.queryByTestId(`run-position-aliquot-make-${position}`),
      ).not.toBeInTheDocument(),
    );
  });

  it("makes the aliquot of the duplicate's sample and prints its own label", () => {
    const onChanged = vi.fn();
    renderPositions(PLAN, true, onChanged);
    utilsMock.postToOpenElisServerJsonResponse.mockImplementation(
      (_url: string, _body: string, callback: (r: unknown) => void) =>
        callback(MADE),
    );

    fireEvent.click(screen.getByTestId("run-position-aliquot-make-4"));
    expect(
      screen.getByText(
        "The duplicate at position 4 gets its own aliquot, numbered from the sample it repeats, and its label prints for the tube.",
      ),
    ).toBeInTheDocument();
    expect(screen.queryByLabelText("Duplicate of")).not.toBeInTheDocument();
    fireEvent.change(screen.getByLabelText("Volume to take (optional)"), {
      target: { value: "0.5" },
    });
    fireEvent.click(
      screen.getByRole("button", { name: "Make and print label" }),
    );

    const [url, body] =
      utilsMock.postToOpenElisServerJsonResponse.mock.calls[0];
    expect(url).toBe("/rest/result-runs/9/positions/104/aliquot");
    expect(JSON.parse(body)).toEqual({
      parentAnalysisId: null,
      quantity: "0.5",
    });
    expect(openSpy).toHaveBeenCalledTimes(1);
    expect(openSpy.mock.calls[0][0]).toMatch(
      /\/LabelMakerServlet\?labNo=DEV0126000001\.1\.1&type=specimen&quantity=1$/,
    );
    expect(screen.getByTestId("run-position-aliquot-4")).toHaveTextContent(
      "Aliquot DEV0126000001-1.1",
    );
    expect(
      screen.queryByTestId("run-position-aliquot-make-4"),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByTestId("run-position-remove-4"),
    ).not.toBeInTheDocument();
    expect(onChanged).toHaveBeenCalledTimes(1);

    fireEvent.click(screen.getByTestId("run-position-aliquot-print-4"));
    expect(openSpy).toHaveBeenCalledTimes(2);
  });

  it("asks which sample a duplicate left for the technician repeats", () => {
    const picks = PLAN.map((each) =>
      each.position === 4
        ? { ...each, parentAnalysisId: null, parentAccession: null }
        : each,
    );
    renderPositions(picks);
    utilsMock.postToOpenElisServerJsonResponse.mockImplementation(
      (_url: string, _body: string, callback: (r: unknown) => void) =>
        callback(MADE),
    );

    fireEvent.click(screen.getByTestId("run-position-aliquot-make-4"));
    const save = screen.getByRole("button", { name: "Make and print label" });
    expect(save).toBeDisabled();
    const parent = screen.getByLabelText("Duplicate of") as HTMLSelectElement;
    expect(Array.from(parent.options).map((o) => o.text)).toEqual([
      "Choose the sample it repeats",
      "DEV0126000001",
      "DEV0126000002",
    ]);
    fireEvent.change(parent, { target: { value: "502" } });
    fireEvent.click(save);

    expect(
      JSON.parse(utilsMock.postToOpenElisServerJsonResponse.mock.calls[0][1]),
    ).toEqual({ parentAnalysisId: "502", quantity: null });
  });

  it("keeps the dialog open with the server's reason when the aliquot is refused", () => {
    renderPositions();
    utilsMock.postToOpenElisServerJsonResponse.mockImplementation(
      (_url: string, _body: string, callback: (r: unknown) => void) =>
        callback({
          status: 400,
          message:
            "This sample has only 0.2 left. Take less, or leave the volume empty.",
        }),
    );

    fireEvent.click(screen.getByTestId("run-position-aliquot-make-4"));
    fireEvent.change(screen.getByLabelText("Volume to take (optional)"), {
      target: { value: "5" },
    });
    fireEvent.click(
      screen.getByRole("button", { name: "Make and print label" }),
    );

    expect(screen.getByTestId("run-position-aliquot-error")).toHaveTextContent(
      "This sample has only 0.2 left.",
    );
    expect(screen.getByTestId("run-position-aliquot-modal")).toHaveClass(
      "is-visible",
    );
    expect(openSpy).not.toHaveBeenCalled();
  });

  it("offers only the label again on a closed run", () => {
    renderPositions(MADE, false);
    expect(
      screen.queryByTestId("run-position-aliquot-make-4"),
    ).not.toBeInTheDocument();
    expect(screen.getByTestId("run-position-aliquot-4")).toHaveTextContent(
      "Aliquot DEV0126000001-1.1",
    );
  });
});
