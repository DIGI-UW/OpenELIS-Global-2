import React, { useState } from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";
import { getFromOpenElisServer } from "../../utils/Utils";
import QcLayoutSelect, { qcLayoutOptionsUrl } from "./QcLayoutSelect";

vi.mock("../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
}));

const plate = {
  id: 4,
  name: "Plate 12",
  capacity: 12,
  samplePlaces: 9,
  isDefault: true,
  missingRequired: [],
};
const strip = {
  id: 5,
  name: "Strip 8",
  capacity: 8,
  samplePlaces: 7,
  isDefault: false,
  missingRequired: ["BLANK", "DUPLICATE"],
};

let seen;

function Harness({ testId, testSectionId = null }) {
  const [value, setValue] = useState("");
  seen = value;
  return (
    <IntlProvider locale="en" messages={messages}>
      <QcLayoutSelect
        id="layout"
        testId={testId}
        testSectionId={testSectionId}
        value={value}
        onChange={setValue}
      />
    </IntlProvider>
  );
}

const serve = (byTest) =>
  getFromOpenElisServer.mockImplementation((url, callback) => {
    const testId = new URL(url, "http://localhost").searchParams.get("testId");
    callback(byTest[testId] ?? []);
  });

describe("QC layout of a new batch (OGC-1200 FR-I6)", () => {
  beforeEach(() => {
    getFromOpenElisServer.mockReset();
    seen = undefined;
  });

  it("asks for the test's layouts in the lab unit when one is given", () => {
    expect(qcLayoutOptionsUrl("7", "3")).toBe(
      "/rest/batch-workplans/qc-layouts?testId=7&testSectionId=3",
    );
    expect(qcLayoutOptionsUrl("7", null)).toBe(
      "/rest/batch-workplans/qc-layouts?testId=7",
    );
    expect(qcLayoutOptionsUrl(null, "3")).toBeNull();
  });

  it("chooses the test's default layout and says how many samples it holds", async () => {
    serve({ 7: [plate, strip] });
    render(<Harness testId="7" />);

    const select = await screen.findByLabelText("QC layout");
    await waitFor(() => expect(select).toHaveValue("4"));
    expect(seen).toBe("4");
    expect(
      screen.getByRole("option", {
        name: "Plate 12 (9 samples, 12 positions), default",
      }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("option", { name: "Strip 8 (7 samples, 8 positions)" }),
    ).toBeInTheDocument();
    expect(
      screen.getByText(
        "A batch laid out by this layout holds 9 samples; the rest go to a further batch.",
      ),
    ).toBeInTheDocument();
  });

  it("counts a single sample and position in the singular", async () => {
    serve({
      7: [{ ...plate, name: "Single", capacity: 1, samplePlaces: 1 }],
    });
    render(<Harness testId="7" />);

    const select = await screen.findByLabelText("QC layout");
    await waitFor(() => expect(select).toHaveValue("4"));
    expect(
      screen.getByRole("option", {
        name: "Single (1 sample, 1 position), default",
      }),
    ).toBeInTheDocument();
    expect(
      screen.getByText(
        "A batch laid out by this layout holds 1 sample; the rest go to a further batch.",
      ),
    ).toBeInTheDocument();
  });

  it("warns when the chosen layout places none of what the test's policy requires", async () => {
    serve({ 7: [plate, strip] });
    render(<Harness testId="7" />);
    const select = await screen.findByLabelText("QC layout");
    expect(screen.queryByTestId("layout-missing")).not.toBeInTheDocument();

    fireEvent.change(select, { target: { value: "5" } });

    expect(screen.getByTestId("layout-missing")).toHaveTextContent(
      "The test's QC policy asks for a blank, a duplicate in each run, and this layout places none.",
    );
  });

  it("lets the technician keep the placement rules instead", async () => {
    serve({ 7: [plate] });
    render(<Harness testId="7" />);
    const select = await screen.findByLabelText("QC layout");
    await waitFor(() => expect(seen).toBe("4"));

    fireEvent.change(select, { target: { value: "" } });

    expect(seen).toBe("");
    expect(
      screen.queryByText(/A batch laid out by this layout/),
    ).not.toBeInTheDocument();
  });

  it("chooses nothing when no layout is the test's default", async () => {
    serve({ 7: [strip] });
    render(<Harness testId="7" />);
    const select = await screen.findByLabelText("QC layout");
    expect(select).toHaveValue("");
    expect(seen).toBe("");
  });

  it("shows nothing for a test with no active layout", async () => {
    serve({});
    render(<Harness testId="8" />);
    await waitFor(() => expect(getFromOpenElisServer).toHaveBeenCalled());
    expect(screen.queryByLabelText("QC layout")).not.toBeInTheDocument();
    expect(seen).toBe("");
  });

  it("drops the chosen layout when the batch no longer holds one test", async () => {
    serve({ 7: [plate] });
    const { rerender } = render(<Harness testId="7" />);
    await waitFor(() => expect(seen).toBe("4"));

    rerender(<Harness testId={null} />);

    await waitFor(() => expect(seen).toBe(""));
    expect(screen.queryByLabelText("QC layout")).not.toBeInTheDocument();
  });

  it("offers the next test's layouts, never the last test's", async () => {
    serve({ 7: [plate], 9: [strip] });
    const { rerender } = render(<Harness testId="7" />);
    await waitFor(() => expect(seen).toBe("4"));

    rerender(<Harness testId="9" />);

    await waitFor(() => expect(seen).toBe(""));
    expect(
      screen.getByRole("option", { name: "Strip 8 (7 samples, 8 positions)" }),
    ).toBeInTheDocument();
    expect(
      screen.queryByRole("option", { name: /Plate 12/ }),
    ).not.toBeInTheDocument();
  });
});
