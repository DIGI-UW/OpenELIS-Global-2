import React from "react";
import { render, screen, fireEvent, act } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../../languages/en.json";
import ManualEntryHelper from "../ManualEntryHelper";
import { getFromOpenElisServer } from "../../../utils/Utils";

const MOCK_VIEW = {
  periodStart: "2026-02-02",
  periodEnd: "2026-02-08",
  siteId: null,
  rows: [
    {
      metricKey: "POOLS_TESTED",
      label: "Pools tested",
      portalTag: "PT",
      value: "12",
      lowConfidence: false,
    },
    {
      metricKey: "POOLS_POSITIVE",
      label: "Pools positive",
      portalTag: null,
      value: "3",
      lowConfidence: false,
    },
    {
      metricKey: "SPOROZOITE_RATE",
      label: "Sporozoite rate",
      portalTag: null,
      value: "1.20",
      lowConfidence: true,
    },
  ],
};

const submitMock = vi.fn((url, payload, callback) => {
  callback({ status: 201 });
});

vi.mock("../../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn((url, callback) => {
    callback(MOCK_VIEW);
  }),
  postToOpenElisServerFullResponse: (url, payload, callback) =>
    submitMock(url, payload, callback),
}));

vi.mock("../../../../config.json", () => ({
  default: { serverBaseUrl: "http://localhost:8080" },
}));

const renderWithIntl = (component) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      {component}
    </IntlProvider>,
  );

beforeEach(() => {
  submitMock.mockClear();
  getFromOpenElisServer.mockImplementation((url, callback) => {
    callback(MOCK_VIEW);
  });
  Object.assign(navigator, {
    clipboard: { writeText: vi.fn().mockResolvedValue(undefined) },
  });
});

describe("ManualEntryHelper", () => {
  it("renders the helper title and a single genus-agnostic metric list", () => {
    renderWithIntl(<ManualEntryHelper />);
    expect(screen.getByText(/Manual Entry Helper/i)).toBeInTheDocument();
    // The decorative species tabs were removed (no per-genus data); the metrics
    // render as one list.
    expect(screen.queryByRole("tab")).not.toBeInTheDocument();
    expect(screen.getByText("Pools tested")).toBeInTheDocument();
  });

  it("renders metric tiles with values and portal tag", () => {
    renderWithIntl(<ManualEntryHelper />);
    expect(screen.getAllByText("Pools tested").length).toBeGreaterThan(0);
    expect(screen.getAllByText("12").length).toBeGreaterThan(0);
    expect(screen.getAllByText("PT").length).toBeGreaterThan(0);
  });

  it("shows the sporozoite value with a low-confidence caveat (not withheld)", () => {
    renderWithIntl(<ManualEntryHelper />);
    // The rate is shown...
    expect(screen.getAllByText("1.20").length).toBeGreaterThan(0);
    // ...accompanied by the caveat (superseding the old "withheld" behavior),
    // and the literal null is never rendered.
    expect(screen.getAllByText(/Confidence reduced/i).length).toBeGreaterThan(0);
    expect(screen.queryByText("null")).not.toBeInTheDocument();
  });

  it("copies a metric value to the clipboard", () => {
    renderWithIntl(<ManualEntryHelper />);
    const copyButtons = screen.getAllByRole("button", { name: /Copy value/i });
    fireEvent.click(copyButtons[0]);
    expect(navigator.clipboard.writeText).toHaveBeenCalledWith("12");
  });

  it("keeps the low-confidence sporozoite row copyable (copy button not hidden)", () => {
    renderWithIntl(<ManualEntryHelper />);
    const copyButtons = screen.getAllByRole("button", { name: /Copy value/i });
    // All three rows expose a copy button now — including the low-confidence
    // sporozoite row (row 2), which the old code hid while it was gated. A
    // regression to conditional rendering would drop this to 2 buttons.
    expect(copyButtons.length).toBe(3);
    fireEvent.click(copyButtons[2]);
    expect(navigator.clipboard.writeText).toHaveBeenCalledWith("1.20");
  });

  it("POSTs a snapshot when the week is marked submitted", async () => {
    renderWithIntl(<ManualEntryHelper />);

    // Pick ISO week 2026-W06 (Mon 2026-02-02 .. Sun 2026-02-08).
    fireEvent.change(screen.getByLabelText(/Reporting week/i), {
      target: { value: "2026-W06" },
    });

    fireEvent.click(
      screen.getByRole("button", { name: /Mark week submitted/i }),
    );
    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: /^Confirm$/i }));
    });

    expect(submitMock).toHaveBeenCalledTimes(1);
    const [url, payload] = submitMock.mock.calls[0];
    expect(url).toMatch(/manual-entry\/submit$/);
    const body = JSON.parse(payload);
    expect(body.periodStart).toBe("2026-02-02");
    expect(body.periodEnd).toBe("2026-02-08");
    // snapshot carries the actual figures, including the low-confidence sporozoite value
    expect(body.valueSnapshot.POOLS_TESTED).toBe("12");
    expect(body.valueSnapshot.SPOROZOITE_RATE).toBe("1.20");
    expect(screen.getByText(/Week marked submitted/i)).toBeInTheDocument();
  });

  const setupDeferredWeekLoads = () => {
    const requests = [];
    getFromOpenElisServer.mockImplementation((url, callback, signal) => {
      requests.push({ url, callback, signal });
    });
    const deliverResponse = (req, data) => {
      // Match Utils.getFromOpenElisServer: aborted requests never invoke callback.
      if (!req.signal?.aborted) {
        req.callback(data);
      }
    };
    return { requests, deliverResponse };
  };

  it("clears the submission notice when the reporting week changes", () => {
    renderWithIntl(<ManualEntryHelper />);
    const weekInput = screen.getByLabelText(/Reporting week/i);
    fireEvent.change(weekInput, { target: { value: "2026-W06" } });
    fireEvent.click(
      screen.getByRole("button", { name: /Mark week submitted/i }),
    );
    fireEvent.click(screen.getByRole("button", { name: /^Confirm$/i }));
    expect(screen.getByText(/Week marked submitted/i)).toBeInTheDocument();

    fireEvent.change(weekInput, { target: { value: "2026-W07" } });

    expect(screen.queryByText(/Week marked submitted/i)).not.toBeInTheDocument();
  });

  it("does not show a submission notice after switching away from the submitted week", () => {
    submitMock.mockImplementationOnce(() => {});
    renderWithIntl(<ManualEntryHelper />);
    const weekInput = screen.getByLabelText(/Reporting week/i);
    fireEvent.change(weekInput, { target: { value: "2026-W06" } });
    fireEvent.click(
      screen.getByRole("button", { name: /Mark week submitted/i }),
    );
    fireEvent.click(screen.getByRole("button", { name: /^Confirm$/i }));
    const [, , completeSubmission] = submitMock.mock.calls[0];

    fireEvent.change(weekInput, { target: { value: "2026-W07" } });
    act(() => completeSubmission({ status: 201 }));

    expect(screen.queryByText(/Week marked submitted/i)).not.toBeInTheDocument();
  });

  it("ignores stale responses when the reporting week changes", () => {
    const { requests, deliverResponse } = setupDeferredWeekLoads();

    renderWithIntl(<ManualEntryHelper />);

    const weekInput = screen.getByLabelText(/Reporting week/i);
    fireEvent.change(weekInput, { target: { value: "2026-W06" } });
    fireEvent.change(weekInput, { target: { value: "2026-W07" } });

    const week6Req = requests.find((r) => r.url.includes("2026-02-02"));
    const week7Req = requests.find((r) => r.url.includes("2026-02-09"));
    expect(week6Req.signal).toBeInstanceOf(AbortSignal);
    expect(week6Req.signal.aborted).toBe(true);
    expect(week7Req.signal).toBeInstanceOf(AbortSignal);
    expect(week7Req.signal.aborted).toBe(false);

    // While week 7 is still loading, a late week 6 response must not populate
    // stale data or reset loading (re-enabling "Mark week submitted").
    expect(
      screen.getByRole("button", { name: /Mark week submitted/i }),
    ).toBeDisabled();

    act(() => {
      deliverResponse(week6Req, {
        ...MOCK_VIEW,
        rows: [
          {
            metricKey: "POOLS_TESTED",
            label: "Pools tested",
            portalTag: "PT",
            value: "11",
            lowConfidence: false,
          },
        ],
      });
    });

    expect(screen.queryByText("11")).not.toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: /Mark week submitted/i }),
    ).toBeDisabled();

    act(() => {
      deliverResponse(week7Req, {
        ...MOCK_VIEW,
        rows: [
          {
            metricKey: "POOLS_TESTED",
            label: "Pools tested",
            portalTag: "PT",
            value: "99",
            lowConfidence: false,
          },
        ],
      });
    });

    expect(screen.getByText("99")).toBeInTheDocument();
    expect(screen.queryByText("11")).not.toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: /Mark week submitted/i }),
    ).toBeEnabled();
  });

  it("clears the previous week's view when the reporting week is cleared", () => {
    renderWithIntl(<ManualEntryHelper />);
    expect(screen.getByText("12")).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText(/Reporting week/i), {
      target: { value: "" },
    });

    expect(screen.queryByText("12")).not.toBeInTheDocument();
    expect(
      screen.getByText(/No metrics configured for this period/i),
    ).toBeInTheDocument();
  });

  it("submits the selected week's values after a stale response arrives", async () => {
    const { requests, deliverResponse } = setupDeferredWeekLoads();

    renderWithIntl(<ManualEntryHelper />);

    const weekInput = screen.getByLabelText(/Reporting week/i);
    fireEvent.change(weekInput, { target: { value: "2026-W06" } });
    fireEvent.change(weekInput, { target: { value: "2026-W07" } });

    const week6Req = requests.find((r) => r.url.includes("2026-02-02"));
    const week7Req = requests.find((r) => r.url.includes("2026-02-09"));

    act(() => {
      deliverResponse(week7Req, {
        ...MOCK_VIEW,
        rows: [
          {
            metricKey: "POOLS_TESTED",
            label: "Pools tested",
            portalTag: "PT",
            value: "22",
            lowConfidence: false,
          },
        ],
      });
    });

    act(() => {
      deliverResponse(week6Req, {
        ...MOCK_VIEW,
        rows: [
          {
            metricKey: "POOLS_TESTED",
            label: "Pools tested",
            portalTag: "PT",
            value: "11",
            lowConfidence: false,
          },
        ],
      });
    });

    fireEvent.click(
      screen.getByRole("button", { name: /Mark week submitted/i }),
    );
    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: /^Confirm$/i }));
    });

    expect(submitMock).toHaveBeenCalledTimes(1);
    const [, payload] = submitMock.mock.calls[0];
    const body = JSON.parse(payload);
    expect(body.periodStart).toBe("2026-02-09");
    expect(body.periodEnd).toBe("2026-02-15");
    expect(body.valueSnapshot.POOLS_TESTED).toBe("22");
  });
});
