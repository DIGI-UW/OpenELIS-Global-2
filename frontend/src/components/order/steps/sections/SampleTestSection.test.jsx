import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { vi } from "vitest";
import { IntlProvider } from "react-intl";
import { ConfigurationContext } from "../../../layout/Layout";
import messages from "../../../../languages/en.json";

const { getFromOpenElisServer } = vi.hoisted(() => ({
  getFromOpenElisServer: vi.fn(),
}));

vi.mock("../../../utils/Utils", () => ({ getFromOpenElisServer }));

import SampleTestSection, { manifestColumnChars } from "./SampleTestSection";

// The sample-type-filtered catalogue the server returns for ST1: only T1 is
// configured for the sample type; the panel P1 additionally lists T2, which is
// NOT valid for ST1 (the OGC-1189 leak).
function mockPanelServer() {
  getFromOpenElisServer.mockImplementation((url, cb) => {
    if (url.startsWith("/rest/user-sample-types")) {
      cb([{ id: "ST1", value: "Serum" }]);
    } else if (url.startsWith("/rest/sample-type-tests")) {
      cb({
        tests: [{ id: "T1", name: "Alpha" }],
        panels: [{ id: "P1", name: "Panel One", testIds: "T1,T2" }],
      });
    }
  });
}

function renderPanelSection({ samples, setSamples }) {
  return render(
    <IntlProvider locale="en" messages={messages}>
      <SampleTestSection
        samples={samples}
        setSamples={setSamples}
        orderData={{}}
        setOrderData={vi.fn()}
        isReadOnly={false}
        workflowType="clinical"
      />
    </IntlProvider>,
  );
}

describe("SampleTestSection — panel selection (OGC-1189)", () => {
  beforeEach(() => {
    getFromOpenElisServer.mockReset();
    mockPanelServer();
  });

  it("adds only panel members configured for the sample type, dropping foreign ones", async () => {
    const setSamples = vi.fn();
    renderPanelSection({
      samples: [{ sampleTypeId: "ST1", tests: [], panels: [] }],
      setSamples,
    });

    const panelCheckbox = await screen.findByLabelText("Panel One");
    fireEvent.click(panelCheckbox);

    expect(setSamples).toHaveBeenCalled();
    const updatedSamples = setSamples.mock.calls.at(-1)[0];
    const addedTestIds = updatedSamples[0].tests.map((t) => t.id);

    expect(addedTestIds).toContain("T1"); // valid member added
    expect(addedTestIds).not.toContain("T2"); // foreign member dropped (the leak)
    // No raw-id-as-name fallback: every added test carries its catalogue name.
    expect(updatedSamples[0].tests).toEqual([{ id: "T1", name: "Alpha" }]);
  });
});

const cultureTest = {
  id: "42",
  name: "Blood culture",
  methods: [
    {
      methodId: "7",
      methodName: "Blood Culture Standard",
      methodCode: "BCSTD",
      isDefault: true,
    },
  ],
};

const sample = {
  index: 0,
  sampleTypeId: "5",
  sampleTypeName: "Blood",
  panels: [],
  tests: [],
  requestReferralEnabled: false,
  referralItems: [],
};

const renderSection = (
  setSamples,
  {
    currentSamples = [sample],
    orderData = {},
    setOrderData = vi.fn(),
    workflowType,
  } = {},
) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <SampleTestSection
        samples={currentSamples}
        setSamples={setSamples}
        orderData={orderData}
        setOrderData={setOrderData}
        isReadOnly={false}
        workflowType={workflowType}
      />
    </IntlProvider>,
  );

// ─────────────────────────────────────────────────────────────────────────────
// OGC-189: search behaviour. Kept in the same file as the suites above —
// they cover the same component from different angles and share no
// fixtures, so each suite carries its own mock setup.
// ─────────────────────────────────────────────────────────────────────────────

const WHOLE_BLOOD = "4";
const SERUM = "2";

const CATALOG = {
  [WHOLE_BLOOD]: {
    tests: [
      { id: "926", name: "Malaria Microscopy" },
      { id: "925", name: "Malaria Rapid Test" },
    ],
    panels: [{ id: "10", name: "Malaria Panel" }],
  },
  [SERUM]: {
    tests: [{ id: "500", name: "Glucose" }],
    panels: [{ id: "20", name: "Liver Panel" }],
  },
};

function renderSearchSection(sampleTypeId = WHOLE_BLOOD) {
  const samples = [
    { index: 0, sampleTypeId, tests: [], panels: [], sampleRejected: false },
  ];
  return render(
    <IntlProvider locale="en" messages={messages}>
      <SampleTestSection
        samples={samples}
        setSamples={vi.fn()}
        orderData={{ sampleOrderItems: {} }}
        setOrderData={vi.fn()}
        isReadOnly={false}
        workflowType="clinical"
      />
    </IntlProvider>,
  );
}

/**
 * Carbon's <Search> does not react to fireEvent.change — it listens for the
 * events a real keyboard produces, so state never updates and the assertions
 * pass or fail for the wrong reason. Type (and clear) the way a user would.
 */
async function typeSearch(input, value) {
  await userEvent.clear(input);
  if (value) {
    await userEvent.type(input, value);
  }
}

/**
 * Regression: searching for a test that does not exist used to break the
 * screen permanently.
 *
 * The <Search> input was rendered INSIDE the `filteredTests.length > 0`
 * branch, so a term matching nothing unmounted the search box along with the
 * list — leaving the term stuck in state with no control able to clear it.
 * Changing sample type did not help either, because nothing reset the term.
 */
describe("SampleTestSection — search with no matches", () => {
  beforeEach(() => {
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      const match = /sampleType=(\d+)/.exec(url);
      if (url.startsWith("/rest/sample-type-tests") && match) {
        callback(CATALOG[match[1]] || { tests: [], panels: [] });
      }
    });
  });

  it("keeps the test search box mounted when nothing matches", async () => {
    renderSearchSection();
    const search = await screen.findByPlaceholderText(/Choose Available Test/i);

    await typeSearch(search, "zzz");

    // The input must survive — it is the only way back out.
    await waitFor(() =>
      expect(
        screen.getByPlaceholderText(/Choose Available Test/i),
      ).toBeInTheDocument(),
    );
    expect(screen.getByText("No tests match your search")).toBeInTheDocument();
  });

  it("distinguishes 'no match' from 'none for this sample type'", async () => {
    renderSearchSection();
    const search = await screen.findByPlaceholderText(/Choose Available Test/i);

    await typeSearch(search, "zzz");

    // Blaming the sample type sent users hunting for a config problem that
    // did not exist.
    await waitFor(() =>
      expect(
        screen.getByText("No tests match your search"),
      ).toBeInTheDocument(),
    );
    expect(
      screen.queryByText("No tests available for this sample type"),
    ).not.toBeInTheDocument();
  });

  it("clearing the term brings every test back", async () => {
    renderSearchSection();
    const search = await screen.findByPlaceholderText(/Choose Available Test/i);

    await typeSearch(search, "zzz");
    await waitFor(() =>
      expect(
        screen.getByText("No tests match your search"),
      ).toBeInTheDocument(),
    );

    await typeSearch(search, "");

    await waitFor(() =>
      expect(screen.getByLabelText("Malaria Microscopy")).toBeInTheDocument(),
    );
    expect(screen.getByLabelText("Malaria Rapid Test")).toBeInTheDocument();
  });

  it("keeps the panel search box mounted when nothing matches", async () => {
    renderSearchSection();
    const panelSearch = await screen.findByPlaceholderText(
      /Choose Available panel/i,
    );

    await typeSearch(panelSearch, "qqq");

    // The panels block carried the identical flaw.
    await waitFor(() =>
      expect(
        screen.getByPlaceholderText(/Choose Available panel/i),
      ).toBeInTheDocument(),
    );
    expect(screen.getByText("No panels match your search")).toBeInTheDocument();
  });

  it("changing sample type clears a stale search term", async () => {
    // The other half of the bug: nothing reset the term, so a refetch
    // filtered the NEW sample type's tests against the old text and showed
    // nothing — with no way back.
    const { rerender } = renderSearchSection(WHOLE_BLOOD);
    const search = await screen.findByPlaceholderText(/Choose Available Test/i);
    await typeSearch(search, "zzz");
    await waitFor(() =>
      expect(
        screen.getByText("No tests match your search"),
      ).toBeInTheDocument(),
    );

    rerender(
      <IntlProvider locale="en" messages={messages}>
        <SampleTestSection
          samples={[
            {
              index: 0,
              sampleTypeId: SERUM,
              tests: [],
              panels: [],
              sampleRejected: false,
            },
          ]}
          setSamples={vi.fn()}
          orderData={{ sampleOrderItems: {} }}
          setOrderData={vi.fn()}
          isReadOnly={false}
          workflowType="clinical"
        />
      </IntlProvider>,
    );

    await waitFor(() =>
      expect(screen.getByLabelText("Glucose")).toBeInTheDocument(),
    );
    expect(screen.getByPlaceholderText(/Choose Available Test/i)).toHaveValue(
      "",
    );
  });

  it("a search matching nothing still filters correctly when it does match", async () => {
    renderSearchSection();
    const search = await screen.findByPlaceholderText(/Choose Available Test/i);

    // Positive control: without this, a render that dropped every test would
    // satisfy the no-match assertions above vacuously.
    await typeSearch(search, "microscopy");

    await waitFor(() =>
      expect(screen.getByLabelText("Malaria Microscopy")).toBeInTheDocument(),
    );
    expect(
      screen.queryByLabelText("Malaria Rapid Test"),
    ).not.toBeInTheDocument();
  });
});

describe("SampleTestSection selected-tag close buttons", () => {
  const catalogue = {
    tests: [cultureTest],
    panels: [{ id: "9", name: "Sepsis panel", testIds: "42" }],
  };
  const selected = {
    ...sample,
    tests: [cultureTest],
    panels: [{ id: "9", name: "Sepsis panel" }],
  };

  beforeEach(() => {
    getFromOpenElisServer.mockReset();
  });

  // The tags used to pass dismissTooltipLabel alone, so every close button was
  // named Carbon's English "Dismiss"; see removeLabel in the component for why
  // both props are needed.
  it("names each selected test and panel's close button after what it removes", async () => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/user-sample-types") {
        callback([{ id: "5", value: "Blood" }]);
      }
      if (url === "/rest/sample-type-tests?sampleType=5") {
        callback(catalogue);
      }
    });
    renderSection(vi.fn(), { currentSamples: [selected] });

    await screen.findAllByText("Blood culture");

    expect(
      screen.getByRole("button", { name: "Remove Blood culture" }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "Remove Sepsis panel" }),
    ).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Dismiss" }),
    ).not.toBeInTheDocument();
  });

  it("lets an environmental sample override the order site without changing its tests", async () => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/environmental-sample-types")
        callback([{ id: "5", value: "Swab" }]);
      if (url === "/rest/admin/vector/sampling-sites")
        callback([
          { id: 11, code: "WARD1", name: "Ward 1", active: true },
          { id: 12, code: "WARD2", name: "Ward 2", active: true },
        ]);
      if (url === "/rest/vector/dictionary/sample-containers") callback([]);
      if (url.startsWith("/rest/sample-type-tests")) callback(catalogue);
    });
    const setSamples = vi.fn();
    renderSection(setSamples, {
      currentSamples: [selected],
      workflowType: "environmental",
    });
    const site = await screen.findByLabelText("Sampling site");
    await waitFor(() =>
      expect(
        screen.getByRole("option", { name: "Ward 2 (WARD2)" }),
      ).toBeInTheDocument(),
    );
    fireEvent.change(site, { target: { value: "12" } });
    expect(setSamples).toHaveBeenCalledWith([
      expect.objectContaining({
        collectionLocationId: "12",
        tests: selected.tests,
      }),
    ]);
  });

  it("names them the same way in the per-sample manifest picker", async () => {
    const user = userEvent.setup();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/environmental-sample-types") {
        callback([{ id: "5", value: "Blood" }]);
      }
      if (url === "/rest/vector/dictionary/sample-containers") {
        callback([]);
      }
      if (url === "/rest/sample-type-tests?sampleType=5") {
        callback(catalogue);
      }
    });
    renderSection(vi.fn(), {
      currentSamples: [selected],
      workflowType: "environmental",
    });

    await user.click(
      await screen.findByRole("button", { name: /Tests & Panels/ }),
    );

    expect(
      screen.getByRole("button", { name: "Remove Blood culture" }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "Remove Sepsis panel" }),
    ).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Dismiss" }),
    ).not.toBeInTheDocument();
  });
});

describe("culture set assignments", () => {
  beforeEach(() => {
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation((url, cb) => {
      if (url === "/rest/user-sample-types") cb([{ id: "5", value: "Blood" }]);
      if (url.startsWith("/rest/sample-type-tests"))
        cb({
          tests: [{ id: "42", name: "Blood culture", collectedInSets: true }],
          panels: [],
        });
      if (url.endsWith("sample-containers"))
        cb([{ id: "9", dictEntry: "B17" }]);
    });
  });
  it("defaults a newly selected set culture to set 1 without changing the previous state", async () => {
    const setSamples = vi.fn();
    const previous = [{ ...sample, tests: [], panels: [] }];
    renderSection(setSamples, { currentSamples: previous });
    fireEvent.click(await screen.findByLabelText("Blood culture"));
    expect(setSamples.mock.calls.at(-1)[0][0].cultureSetNumber).toBe(1);
    expect(previous[0].cultureSetNumber).toBeUndefined();
    expect(previous[0].tests).toEqual([]);
  });
  it("duplicates a bottle into the last assigned set with fresh collection identities", async () => {
    const setSamples = vi.fn();
    renderSection(setSamples, {
      currentSamples: [
        {
          ...sample,
          tests: [{ id: "42", collectedInSets: true }],
          cultureSetNumber: 3,
          sampleItemId: "81",
          sampleTypeRequestId: "17",
          clientKey: "old-key",
        },
      ],
    });
    expect(await screen.findByLabelText("Container type")).toBeInTheDocument();
    expect(screen.getByLabelText("Body site")).toBeInTheDocument();
    const duplicate = await screen.findByRole("button", { name: /duplicate/i });
    fireEvent.click(duplicate);
    expect(setSamples.mock.calls.at(-1)[0][1]).toMatchObject({
      cultureSetNumber: 3,
      sampleItemId: "",
      sampleTypeRequestId: "",
      clientKey: "",
    });
  });
});

describe("SampleTestSection sample notes", () => {
  it("shows each sample card's own note under its tests", async () => {
    mockPanelServer();
    render(
      <IntlProvider locale="en" messages={messages}>
        <SampleTestSection
          samples={[
            { index: 0, sampleTypeId: "ST1", tests: [], panels: [] },
            { index: 1, sampleTypeId: "ST1", tests: [], panels: [] },
          ]}
          setSamples={vi.fn()}
          orderData={{}}
          setOrderData={vi.fn()}
          isReadOnly={false}
          workflowType="clinical"
          renderSampleNote={(sampleIndex) => (
            <span>Note for sample {sampleIndex + 1}</span>
          )}
        />
      </IntlProvider>,
    );

    const cards = document.querySelectorAll(".sample-card");
    await waitFor(() =>
      expect(cards[0]).toHaveTextContent("Note for sample 1"),
    );
    expect(cards[1]).toHaveTextContent("Note for sample 2");
    expect(cards[0]).not.toHaveTextContent("Note for sample 2");
  });
});

describe("SampleTestSection microbiology tag", () => {
  it("tags only the tests that open a microbiology case", async () => {
    getFromOpenElisServer.mockImplementation((url, cb) => {
      if (url.startsWith("/rest/user-sample-types")) {
        cb([{ id: "ST1", value: "Sputum" }]);
      } else if (url.startsWith("/rest/sample-type-tests")) {
        cb({
          tests: [
            { id: "T1", name: "Culture", opensMicrobiologyCase: true },
            { id: "T2", name: "Glucose", opensMicrobiologyCase: false },
          ],
          panels: [],
        });
      }
    });
    render(
      <IntlProvider locale="en" messages={messages}>
        <SampleTestSection
          samples={[{ index: 0, sampleTypeId: "ST1", tests: [], panels: [] }]}
          setSamples={vi.fn()}
          orderData={{}}
          setOrderData={vi.fn()}
          isReadOnly={false}
          workflowType="clinical"
        />
      </IntlProvider>,
    );

    await waitFor(() =>
      expect(document.getElementById("test-0-T1")).toBeTruthy(),
    );
    const culture = document.getElementById("test-0-T1");
    const glucose = document.getElementById("test-0-T2");
    expect(culture.closest(".cds--checkbox-wrapper")).toHaveTextContent(
      "Microbiology case",
    );
    expect(glucose.closest(".cds--checkbox-wrapper")).not.toHaveTextContent(
      "Microbiology case",
    );
  });
});

// OGC-1657 — the environmental manifest's Collected and Received at Lab were
// native datetime-local inputs: shown in the browser's format, and blank when a
// sample had a date without a time (the lot Collection Date fills only the date).
describe("SampleTestSection — environmental manifest dates (OGC-1657)", () => {
  const manifestSample = {
    ...sample,
    collectionDate: "2026-03-05",
    collectionTime: "",
    receivedDate: "2026-03-06",
    receivedTime: "14:20",
  };

  const renderManifest = (setSamples, dateLocale) =>
    render(
      <ConfigurationContext.Provider
        value={{ configurationProperties: { DEFAULT_DATE_LOCALE: dateLocale } }}
      >
        <IntlProvider locale="en" messages={messages}>
          <SampleTestSection
            samples={[manifestSample]}
            setSamples={setSamples}
            orderData={{}}
            setOrderData={vi.fn()}
            isReadOnly={false}
            workflowType="environmental"
          />
        </IntlProvider>
      </ConfigurationContext.Provider>,
    );

  beforeEach(() => {
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/environmental-sample-types") {
        callback([{ id: "5", value: "Water" }]);
      }
      if (url === "/rest/vector/dictionary/sample-containers") callback([]);
    });
  });

  test.each([
    ["fr-FR", "05/03/2026", "06/03/2026", "dd/mm/yyyy"],
    ["en-US", "03/05/2026", "03/06/2026", "mm/dd/yyyy"],
  ])(
    "%s: a date without a time shows in the site format, beside its time",
    (dateLocale, collected, received, placeholder) => {
      renderManifest(vi.fn(), dateLocale);

      expect(screen.getByLabelText("Collection Date").value).toBe(collected);
      expect(screen.getByLabelText("Collection Date")).toHaveAttribute(
        "placeholder",
        placeholder,
      );
      expect(screen.getByLabelText("Collection Time").value).toBe("");
      expect(screen.getByLabelText("Received Date").value).toBe(received);
      expect(screen.getByLabelText("Received Time").value).toBe("14:20");
    },
  );

  test("a collection date typed day first is stored as that day, the time apart", () => {
    const setSamples = vi.fn();
    renderManifest(setSamples, "fr-FR");

    fireEvent.input(screen.getByLabelText("Collection Date"), {
      target: { value: "04/03/2026" },
    });
    expect(setSamples).toHaveBeenLastCalledWith([
      expect.objectContaining({ collectionDate: "2026-03-04" }),
    ]);

    fireEvent.change(screen.getByLabelText("Collection Time"), {
      target: { value: "09:15" },
    });
    expect(setSamples).toHaveBeenLastCalledWith([
      expect.objectContaining({
        collectionDate: "2026-03-05",
        collectionTime: "09:15",
      }),
    ]);
  });

  test("a received date typed day first is stored as that day", () => {
    const setSamples = vi.fn();
    renderManifest(setSamples, "fr-FR");

    fireEvent.input(screen.getByLabelText("Received Date"), {
      target: { value: "07/03/2026" },
    });

    expect(setSamples).toHaveBeenLastCalledWith([
      expect.objectContaining({
        receivedDate: "2026-03-07",
        receivedTime: "14:20",
      }),
    ]);
  });

  test("an order reloaded with no collection date is not marked as edited", () => {
    const setSamples = vi.fn();
    const view = renderManifest(setSamples, "fr-FR");
    view.rerender(
      <ConfigurationContext.Provider
        value={{ configurationProperties: { DEFAULT_DATE_LOCALE: "fr-FR" } }}
      >
        <IntlProvider locale="en" messages={messages}>
          <SampleTestSection
            samples={[
              { ...manifestSample, collectionDate: "", receivedDate: "" },
            ]}
            setSamples={setSamples}
            orderData={{}}
            setOrderData={vi.fn()}
            isReadOnly={false}
            workflowType="environmental"
          />
        </IntlProvider>
      </ConfigurationContext.Provider>,
    );

    expect(screen.getByLabelText("Collection Date").value).toBe("");
    expect(setSamples).not.toHaveBeenCalled();
  });

  test("a time that is no time is marked, a time on the clock is not", () => {
    const view = renderManifest(vi.fn(), "fr-FR");
    expect(
      screen.queryByText("Enter the time as hh:mm, from 00:00 to 23:59."),
    ).toBeNull();

    view.rerender(
      <ConfigurationContext.Provider
        value={{ configurationProperties: { DEFAULT_DATE_LOCALE: "fr-FR" } }}
      >
        <IntlProvider locale="en" messages={messages}>
          <SampleTestSection
            samples={[
              {
                ...manifestSample,
                collectionTime: "1430",
                receivedTime: "25:99",
              },
            ]}
            setSamples={vi.fn()}
            orderData={{}}
            setOrderData={vi.fn()}
            isReadOnly={false}
            workflowType="environmental"
          />
        </IntlProvider>
      </ConfigurationContext.Provider>,
    );

    expect(
      screen.getAllByText("Enter the time as hh:mm, from 00:00 to 23:59."),
    ).toHaveLength(2);
  });

  test("a future collection date is refused with a message", () => {
    const setSamples = vi.fn();
    renderManifest(setSamples, "fr-FR");

    fireEvent.input(screen.getByLabelText("Collection Date"), {
      target: { value: "05/03/2099" },
    });

    expect(
      screen.getByText("The date cannot be in the future."),
    ).toBeInTheDocument();
    expect(setSamples).not.toHaveBeenCalledWith([
      expect.objectContaining({ collectionDate: "2099-03-05" }),
    ]);
  });
});

// OGC-1745: the server keeps a saved sample that an edit leaves out, so its
// Remove was a silent no-op that brought the sample back on the next load.
describe("SampleTestSection — removing a saved sample", () => {
  const SAVED_LABEL =
    "This sample is saved on the order and cannot be removed here";

  test("an environmental order offers Remove only on samples not saved yet", () => {
    getFromOpenElisServer.mockReset();
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/environmental-sample-types") {
        callback([{ id: "5", value: "Water" }]);
      }
      if (url === "/rest/vector/dictionary/sample-containers") callback([]);
    });
    const setSamples = vi.fn();
    render(
      <IntlProvider locale="en" messages={messages}>
        <SampleTestSection
          samples={[
            { ...sample, index: 0, sampleItemId: "507" },
            {
              ...sample,
              index: 1,
              sampleItemId: "509",
              qcMetadata: { qcType: "BLANK", parentSampleIndex: 0 },
            },
            { ...sample, index: 2, sampleItemId: "" },
          ]}
          setSamples={setSamples}
          orderData={{}}
          setOrderData={vi.fn()}
          isReadOnly={false}
          workflowType="environmental"
        />
      </IntlProvider>,
    );

    const saved = screen.getAllByRole("button", { name: SAVED_LABEL });
    expect(saved).toHaveLength(2);
    saved.forEach((button) => {
      expect(button).toBeDisabled();
      expect(button).toHaveAttribute("title", SAVED_LABEL);
    });
    const unsaved = screen.getByRole("button", { name: "Remove Sample" });
    expect(unsaved).toBeEnabled();
    expect(unsaved).not.toHaveAttribute("title");

    fireEvent.click(unsaved);
    expect(setSamples.mock.calls.at(-1)[0]).toHaveLength(2);
  });

  test("a clinical order offers Remove only on samples not saved yet", async () => {
    mockPanelServer();
    const setSamples = vi.fn();
    render(
      <IntlProvider locale="en" messages={messages}>
        <SampleTestSection
          samples={[
            {
              index: 0,
              sampleTypeId: "ST1",
              sampleItemId: "81",
              tests: [],
              panels: [],
            },
            { index: 1, sampleTypeId: "ST1", tests: [], panels: [] },
          ]}
          setSamples={setSamples}
          orderData={{}}
          setOrderData={vi.fn()}
          isReadOnly={false}
          workflowType="clinical"
        />
      </IntlProvider>,
    );

    const cards = document.querySelectorAll(".sample-card");
    const savedRemove = within(cards[0]).getByText("Remove Sample");
    const newRemove = within(cards[1]).getByText("Remove Sample");
    expect(savedRemove.closest("a")).toHaveAttribute("aria-disabled", "true");
    expect(savedRemove.closest("a")).toHaveAttribute("title", SAVED_LABEL);
    expect(newRemove.closest("a")).not.toHaveAttribute("aria-disabled");

    setSamples.mockClear();
    fireEvent.click(savedRemove);
    expect(setSamples).not.toHaveBeenCalled();
    fireEvent.click(newRemove);
    await waitFor(() =>
      expect(setSamples.mock.calls.at(-1)[0]).toHaveLength(1),
    );
  });
});

describe("manifestColumnChars (OGC-527)", () => {
  it("is as long as the longest label", () => {
    expect(
      manifestColumnChars(["Sea water", "Synthetic Drinking Water"], 12, 40),
    ).toBe(24);
  });

  it("keeps a short list at the floor, so the column stays usable", () => {
    expect(manifestColumnChars(["Soil"], 16, 40)).toBe(16);
    expect(manifestColumnChars([], 16, 40)).toBe(16);
  });

  it("stops at the cap; a longer label reads whole in the tooltip", () => {
    expect(manifestColumnChars(["x".repeat(120), null], 20, 48)).toBe(48);
  });
});
