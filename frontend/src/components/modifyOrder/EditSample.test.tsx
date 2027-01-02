/**
 * Modify Order's "Current Tests" table renders each row's cells as a keyed list;
 * the Remove Sample cell used to come back wrapped in an unkeyed fragment.
 */
import React, { type SetStateAction } from "react";
import { describe, expect, it, vi, type Mock } from "vitest";
import { fireEvent, render, screen, within } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../languages/en.json";
import EditSample from "./EditSample";
import { getFromOpenElisServer } from "../utils/Utils";
import type {
  ModifyOrderForm,
  NewSample,
  OrderTest,
  SampleTypeUpdate,
} from "./types";

interface PickerProps {
  id: string;
  value?: string;
  onChange: (value: string) => void;
}

interface SampleTypeProps {
  sampleTypeObject: (update: SampleTypeUpdate) => void;
}

type SetOrderFormValues = (values: SetStateAction<ModifyOrderForm>) => void;

const { sampleTypeProps, pickerProps } = vi.hoisted(() => ({
  sampleTypeProps: [] as SampleTypeProps[],
  pickerProps: [] as Array<PickerProps & { kind: "date" | "time" }>,
}));

vi.mock("../addOrder/SampleType", () => ({
  default: (props: SampleTypeProps) => {
    sampleTypeProps.push(props);
    return <div />;
  },
}));
vi.mock("../common/CustomDatePicker", () => ({
  default: (props: PickerProps) => {
    pickerProps.push({ kind: "date", ...props });
    return <input id={props.id} readOnly value={props.value || ""} />;
  },
}));
vi.mock("../common/CustomTimePicker", () => ({
  default: (props: PickerProps) => {
    pickerProps.push({ kind: "time", ...props });
    return <input id={props.id} readOnly value={props.value || ""} />;
  },
}));
vi.mock("../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal<typeof import("../utils/Utils")>();
  return { ...actual, getFromOpenElisServer: vi.fn() };
});

const mockGet = vi.mocked(getFromOpenElisServer);

const savedForm = (setOrderFormValues: Mock<SetOrderFormValues>) =>
  setOrderFormValues.mock.lastCall![0] as ModifyOrderForm;

const test = (
  id: string,
  name: string,
  accessionNumber: string,
): OrderTest => ({
  testId: id,
  testName: name,
  accessionNumber,
  sampleType: "Whole Blood",
  collectionDate: "",
  collectionTime: "",
  removeSample: false,
  hasResults: false,
  canceled: false,
  add: false,
});

describe("EditSample current tests", () => {
  it("lists the order's tests as keyed rows and cells", () => {
    window.scrollTo = vi.fn();
    const errors = vi.spyOn(console, "error").mockImplementation(() => {});
    render(
      <IntlProvider locale="en" messages={messages}>
        <EditSample
          samples={[]}
          setSamples={vi.fn()}
          orderFormValues={{
            sampleOrderItems: {},
            existingTests: [
              test("13", "Hemoglobin", "DEV01260000000000270-1"),
              test("14", "Hematocrit", ""),
            ],
            possibleTests: [test("20", "Platelets", "DEV01260000000000270-1")],
          }}
          setOrderFormValues={vi.fn()}
          error={() => null}
        />
      </IntlProvider>,
    );

    expect(screen.getByText("Hemoglobin")).toBeInTheDocument();
    expect(screen.getByText("Hematocrit")).toBeInTheDocument();
    expect(
      errors.mock.calls.some(([message]) =>
        String(message).includes('unique "key"'),
      ),
    ).toBe(false);
    errors.mockRestore();
  });
});

describe("EditSample collection date and time (OGC-1681)", () => {
  const row = (
    analysisId: string,
    sampleItemId: string,
    accessionNumber: string,
  ) => ({
    ...test(analysisId, "Test " + analysisId, accessionNumber),
    analysisId,
    sampleItemId,
    collectionDate: "11/30/2026",
    collectionTime: "08:00",
  });

  const renderRows = (
    setOrderFormValues: SetOrderFormValues,
    existingTests = [
      row("276", "291", "DEV01260000000000454-2"),
      row("277", "291", ""),
      row("315", "312", "DEV01260000000000454-3"),
    ],
  ) => {
    window.scrollTo = vi.fn();
    pickerProps.length = 0;
    render(
      <IntlProvider locale="en" messages={messages}>
        <EditSample
          samples={[]}
          setSamples={vi.fn()}
          orderFormValues={{
            sampleOrderItems: {},
            existingTests,
            possibleTests: [],
          }}
          setOrderFormValues={setOrderFormValues}
          error={() => null}
        />
      </IntlProvider>,
    );
  };
  const firstPicker = (kind: "date" | "time") =>
    pickerProps.find((p) => p.kind === kind)!;

  it("gives every row of the edited sample the new date and marks it changed", () => {
    const setOrderFormValues = vi.fn<SetOrderFormValues>();
    renderRows(setOrderFormValues);

    firstPicker("date").onChange("11/28/2026");

    const saved = savedForm(setOrderFormValues).existingTests;
    expect(
      saved.map((t) => [
        t.analysisId,
        t.collectionDate,
        Boolean(t.sampleItemChanged),
      ]),
    ).toEqual([
      ["276", "11/28/2026", true],
      ["277", "11/28/2026", true],
      ["315", "11/30/2026", false],
    ]);
  });

  it("marks nothing changed when a picker reports the value the sample already has", () => {
    const setOrderFormValues = vi.fn<SetOrderFormValues>();
    renderRows(setOrderFormValues);

    firstPicker("time").onChange("08:00");
    firstPicker("date").onChange("11/30/2026");

    expect(setOrderFormValues).not.toHaveBeenCalled();
  });

  // The server fills the date and time on a tube's first row only.
  const datedOnTheFirstRowOnly = () => [
    row("276", "291", "DEV01260000000000231-1"),
    { ...row("277", "291", ""), collectionDate: "", collectionTime: "" },
    { ...row("278", "291", ""), collectionDate: "", collectionTime: "" },
  ];
  const collectionOf = (setOrderFormValues: Mock<SetOrderFormValues>) =>
    savedForm(setOrderFormValues).existingTests.map((t) => [
      t.collectionDate,
      t.collectionTime,
    ]);

  it("keeps the tube's date when only the time changes on a later row", () => {
    const setOrderFormValues = vi.fn<SetOrderFormValues>();
    renderRows(setOrderFormValues, datedOnTheFirstRowOnly());

    pickerProps.filter((p) => p.kind === "time")[2].onChange("10:15");

    expect(collectionOf(setOrderFormValues)).toEqual([
      ["11/30/2026", "10:15"],
      ["11/30/2026", "10:15"],
      ["11/30/2026", "10:15"],
    ]);
  });

  it("keeps the tube's time when only the date changes", () => {
    const setOrderFormValues = vi.fn<SetOrderFormValues>();
    renderRows(setOrderFormValues, datedOnTheFirstRowOnly());

    firstPicker("date").onChange("11/26/2026");

    expect(collectionOf(setOrderFormValues)).toEqual([
      ["11/26/2026", "08:00"],
      ["11/26/2026", "08:00"],
      ["11/26/2026", "08:00"],
    ]);
  });

  it("does not clear the stored date when the picker refuses or clears the input", () => {
    const setOrderFormValues = vi.fn<SetOrderFormValues>();
    renderRows(setOrderFormValues, datedOnTheFirstRowOnly());

    firstPicker("date").onChange("");
    firstPicker("time").onChange("");

    expect(setOrderFormValues).not.toHaveBeenCalled();
  });
});

describe("EditSample added samples (OGC-1388)", () => {
  it("an unticked test on an added sample is no longer carried", () => {
    window.scrollTo = vi.fn();
    sampleTypeProps.length = 0;
    const added: NewSample = {
      index: 1,
      sampleRejected: false,
      rejectionReason: "",
      requestReferralEnabled: false,
      sampleTypeId: "37",
      sampleXML: null,
      panels: [],
      tests: [{ id: "322", name: "Histopathology examination" }],
      referralItems: [],
    };
    const setSamples = vi.fn<(samples: SetStateAction<NewSample[]>) => void>();
    render(
      <IntlProvider locale="en" messages={messages}>
        <EditSample
          samples={[added]}
          setSamples={setSamples}
          orderFormValues={{
            existingTests: [],
            possibleTests: [],
            sampleOrderItems: {},
          }}
          setOrderFormValues={vi.fn()}
          error={() => null}
        />
      </IntlProvider>,
    );

    sampleTypeProps[0].sampleTypeObject({
      selectedTests: [],
      sampleObjectIndex: 0,
    });

    const update = setSamples.mock.calls[0][0] as (
      samples: NewSample[],
    ) => NewSample[];
    expect(update([added])[0].tests).toEqual([]);
    expect(added.tests).toHaveLength(1);
  });
});

describe("EditSample rows for a test on two samples", () => {
  const glucose = (
    analysisId: string,
    sampleItemId: string,
    accessionNumber: string,
  ) => ({
    ...test("3", "Glucose", accessionNumber),
    analysisId,
    sampleItemId,
    sampleType: "Plasma",
  });
  const possible = (sampleItemId: string, accessionNumber: string) => ({
    ...test("9", "Platelets", accessionNumber),
    sampleItemId,
  });

  const renderTwoSamples = (setOrderFormValues: SetOrderFormValues) => {
    window.scrollTo = vi.fn();
    return render(
      <IntlProvider locale="en" messages={messages}>
        <EditSample
          samples={[]}
          setSamples={vi.fn()}
          orderFormValues={{
            sampleOrderItems: {},
            existingTests: [
              glucose("276", "291", "DEV01260000000000454-2"),
              glucose("315", "312", "DEV01260000000000454-3"),
            ],
            possibleTests: [
              possible("291", "DEV01260000000000454-2"),
              possible("312", "DEV01260000000000454-3"),
            ],
          }}
          setOrderFormValues={setOrderFormValues}
          error={() => null}
        />
      </IntlProvider>,
    );
  };

  it("shows each sample's row and cancels only the ticked one", () => {
    const setOrderFormValues = vi.fn<SetOrderFormValues>();
    const { container } = renderTwoSamples(setOrderFormValues);

    const currentTests = within(container.querySelectorAll("table")[0]);
    expect(
      currentTests.getByText("DEV01260000000000454-2"),
    ).toBeInTheDocument();
    expect(
      currentTests.getByText("DEV01260000000000454-3"),
    ).toBeInTheDocument();
    const cancelBoxes = container.querySelectorAll('input[name="canceled"]');
    expect(new Set([...cancelBoxes].map((box) => box.id)).size).toBe(2);

    fireEvent.click(cancelBoxes[1]);

    const saved = savedForm(setOrderFormValues).existingTests;
    expect(saved.map((t) => [t.analysisId, t.canceled])).toEqual([
      ["276", false],
      ["315", true],
    ]);
  });

  it("adds a test to only the sample it was ticked on", () => {
    const setOrderFormValues = vi.fn<SetOrderFormValues>();
    const { container } = renderTwoSamples(setOrderFormValues);

    fireEvent.click(container.querySelectorAll('input[name="add"]')[0]);

    const saved = savedForm(setOrderFormValues).possibleTests;
    expect(saved!.map((t) => [t.sampleItemId, t.add])).toEqual([
      ["291", true],
      ["312", false],
    ]);
  });

  /**
   * OGC-1514: the available tests are a search per existing sample, not one
   * paged checkbox table for the whole order.
   */
  it("offers each sample its own test search and adds the picked test to that sample", () => {
    const setOrderFormValues = vi.fn<SetOrderFormValues>();
    renderTwoSamples(setOrderFormValues);

    expect(
      screen.getByRole("heading", {
        name: "DEV01260000000000454-2 (Whole Blood)",
      }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("heading", {
        name: "DEV01260000000000454-3 (Whole Blood)",
      }),
    ).toBeInTheDocument();
    expect(screen.queryByRole("table", { name: "Available Tests" })).toBeNull();

    const searches = screen.getAllByPlaceholderText("Choose Available Test");
    expect(searches).toHaveLength(2);
    fireEvent.change(searches[1], { target: { value: "plat" } });
    fireEvent.click(screen.getByRole("menuitem", { name: "Platelets" }));

    const saved = savedForm(setOrderFormValues).possibleTests;
    expect(saved!.map((t) => [t.sampleItemId, t.add])).toEqual([
      ["291", false],
      ["312", true],
    ]);
  });

  it("says so when no test can be added", () => {
    window.scrollTo = vi.fn();
    render(
      <IntlProvider locale="en" messages={messages}>
        <EditSample
          samples={[]}
          setSamples={vi.fn()}
          orderFormValues={{
            sampleOrderItems: {},
            existingTests: [glucose("276", "291", "DEV01260000000000454-2")],
            possibleTests: [],
          }}
          setOrderFormValues={vi.fn()}
          error={() => null}
        />
      </IntlProvider>,
    );

    expect(
      screen.getByText(
        "Every orderable test of the existing samples is already on this order.",
      ),
    ).toBeInTheDocument();
  });

  it("does not claim every test is ordered when the order has no samples yet (OGC-1239)", () => {
    window.scrollTo = vi.fn();
    render(
      <IntlProvider locale="en" messages={messages}>
        <EditSample
          samples={[]}
          setSamples={vi.fn()}
          orderFormValues={{
            sampleOrderItems: {},
            accessionNumber: "DEV01260000000000412",
            existingTests: [],
            possibleTests: [],
          }}
          setOrderFormValues={vi.fn()}
          error={() => null}
        />
      </IntlProvider>,
    );

    expect(
      screen.queryByText(
        "Every orderable test of the existing samples is already on this order.",
      ),
    ).not.toBeInTheDocument();
  });
});

describe("EditSample on an order whose samples are not prepared (OGC-1239)", () => {
  it("names the specimens the order still asks for", async () => {
    window.scrollTo = vi.fn();
    mockGet.mockImplementation((url, callback) => {
      if (url.startsWith("/rest/order/search")) {
        callback({ id: "286", workflowType: "clinical" });
      } else if (url === "/rest/sample-type-requests/sample/286/pending") {
        callback([
          {
            id: "68",
            typeOfSampleName: "Serum",
            requestedTestNames: "Creatinine",
            status: "REQUESTED",
          },
        ]);
      }
    });
    render(
      <IntlProvider locale="en" messages={messages}>
        <EditSample
          samples={[]}
          setSamples={vi.fn()}
          orderFormValues={{
            sampleOrderItems: {},
            accessionNumber: "DEV01260000000000412",
            existingTests: [],
            possibleTests: [],
          }}
          setOrderFormValues={vi.fn()}
          error={() => null}
        />
      </IntlProvider>,
    );

    expect(
      await screen.findByTestId("modify-order-pending-specimens"),
    ).toHaveTextContent("Serum: Creatinine");
    expect(getFromOpenElisServer).toHaveBeenCalledWith(
      "/rest/order/search?labNumber=DEV01260000000000412",
      expect.any(Function),
    );
  });
});
