import React from "react";
import { vi } from "vitest";
vi.mock("../../common/textMacro/TextMacroService", () => ({
  getTextMacros: vi.fn(() => Promise.resolve([])),
}));
import { render, screen, fireEvent, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { IntlProvider } from "react-intl";
import { format } from "date-fns";
import messages from "../../../languages/en.json";
import { labWallClock } from "../../utils/labClock";
import CaseCultureWorkspace from "../CaseCultureWorkspace";
import { getTextMacros } from "../../common/textMacro/TextMacroService";
import {
  expandedPhrase,
  offerOnePhrasePerContext,
  typePhraseCode,
} from "./phraseFields";
const sources = [
  {
    sampleItemId: "s1",
    sampleTypeId: "type1",
    label: "SPEC-1",
    specimenType: "Sputum",
  },
];
const options = {
  sources,
  requireTrackedMedia: false,
  gramStainTest: { id: "gram1", value: "Configured Gram stain" },
  gramStainSampleTypeIds: ["type1"],
  atmospheres: [{ id: "air", value: "Aerobic" }],
  readings: [{ id: "growth", value: "Growth observed" }],
  quantities: [{ id: "scant", value: "Scant" }],
  extensionReasons: [{ id: "await", value: "Awaiting growth" }],
  media: [
    {
      id: 10,
      name: "Blood agar",
      trackLots: true,
      lots: [{ id: 20, lotNumber: "LOT-20" }],
      atmosphereId: "air",
      temperature: 35,
    },
  ],
  mediaLinks: [
    {
      mediumItemId: 10,
      sampleTypeId: "type1",
      duration: 48,
      durationUnit: "HOURS",
      checkIntervalHours: 8,
      loopVolume: 1,
    },
  ],
};
const row = {
  id: "r1",
  sourceSampleItemId: "s1",
  containerIdentifier: "PLATE-1",
  mediumItemId: 10,
  mediumName: "Blood agar",
  lotId: 20,
  lotNumber: "LOT-20",
  atmosphereId: "air",
  atmosphereName: "Aerobic",
  duration: 48,
  durationUnit: "HOURS",
  inoculatedAt: "2026-10-09T10:00:00Z",
  incubationEnds: "2026-10-11T10:00:00Z",
  readings: [],
  extensions: [],
  proposals: [],
  canEditInoculatedAt: true,
};
const detail = { id: "c1", canWrite: true, samples: sources };
const api = (rows = [row]) => ({
  getCultures: vi.fn().mockResolvedValue(rows),
  getCultureOptions: vi.fn().mockResolvedValue(options),
  inoculateCulture: vi.fn().mockResolvedValue(rows),
  cultureAction: vi.fn().mockResolvedValue(rows),
  getIsolateOptions: vi.fn().mockResolvedValue({ referralOrganizations: [] }),
});
const show = (service, extra = {}) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseCultureWorkspace
        detail={detail}
        service={service}
        onSelect={vi.fn()}
        onChooseTests={vi.fn()}
        {...extra}
      />
    </IntlProvider>,
  );
const change = (label, value, options) =>
  fireEvent.change(screen.getByLabelText(label, options), {
    target: { value },
  });
it("prefills medium links and requires a lot for tracked media", async () => {
  const service = api([]);
  show(service);
  fireEvent.click(
    await screen.findByRole("button", { name: "Inoculate culture" }),
  );
  expect(screen.getByRole("combobox", { name: "Medium" })).toHaveValue(
    "Blood agar · Lot tracked",
  );
  expect(
    screen.getByLabelText("Incubation duration", { exact: false }),
  ).toHaveValue(48);
  expect(screen.getByLabelText("Atmosphere", { exact: false })).toHaveValue(
    "air",
  );
  expect(screen.getByLabelText("Lot not tracked")).toBeDisabled();
  change(/^Bottle or plate identifier/, "P-NEW");
  expect(
    screen.getByRole("button", { name: "Save", exact: true }),
  ).toBeDisabled();
  change(/^Medium lot/, "20");
  fireEvent.click(screen.getByRole("button", { name: "Save", exact: true }));
  await waitFor(() =>
    expect(service.inoculateCulture).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({
        mediumItemId: 10,
        lotId: 20,
        notTracked: false,
        duration: 48,
        atmosphereId: "air",
      }),
    ),
  );
});
it("marks the fields an inoculation needs and leaves temperature, check interval and loop volume unmarked", async () => {
  show(api([]));
  fireEvent.click(
    await screen.findByRole("button", { name: "Inoculate culture" }),
  );
  const dialog = await screen.findByRole("dialog");
  const required = [
    "culture-sourceSampleItemId",
    "culture-containerIdentifier",
    "culture-mediumItemId",
    "culture-lotId",
    "culture-atmosphereId",
    "culture-duration",
    "culture-durationUnit",
    "culture-inoculatedAt",
  ];
  expect(
    Array.from(dialog.querySelectorAll(".requiredlabel"), (marker) =>
      marker.closest("label").getAttribute("for"),
    ),
  ).toEqual(required);
  expect(
    Array.from(
      dialog.querySelectorAll('[aria-required="true"]'),
      (field) => field.id,
    ),
  ).toEqual(required);
});
it("renders parent children and separate read logs", async () => {
  const parent = {
    ...row,
    readings: [
      {
        id: "read1",
        readingName: "Growth observed",
        note: "First parent reading",
        incubationDay: 1,
        by: "writer",
        at: row.inoculatedAt,
      },
    ],
  };
  const child = {
    ...row,
    id: "r2",
    parentId: "r1",
    containerIdentifier: "CHILD-1",
    outcome: "NO_GROWTH",
  };
  show(api([parent, child]));
  const parentTile = await screen.findByTestId("culture-row-r1");
  const childTile = screen.getByTestId("culture-row-r2");
  expect(parentTile).toContainElement(childTile);
  expect(within(parentTile).getByText("First parent reading")).toBeVisible();
  expect(
    within(childTile).queryByText("First parent reading"),
  ).not.toBeInTheDocument();
});
it("read-only users see history without mutation controls", async () => {
  show(api(), { detail: { ...detail, canWrite: false } });
  await screen.findByTestId("culture-row-r1");
  for (const name of [
    "Inoculate culture",
    "Add reading",
    "Record outcome",
    "Extend incubation",
    "Gram stain",
  ])
    expect(screen.queryByRole("button", { name })).not.toBeInTheDocument();
  expect(screen.getByText("LOT-20")).toBeVisible();
});
it("a first reading removes inoculated-time editing", async () => {
  show(
    api([
      {
        ...row,
        canEditInoculatedAt: false,
        readings: [
          {
            id: "first",
            readingName: "No growth observed",
            incubationDay: 1,
            by: "writer",
            at: row.inoculatedAt,
          },
        ],
      },
    ]),
  );
  await screen.findByTestId("culture-row-r1");
  expect(
    screen.queryByRole("button", { name: "Edit inoculated time" }),
  ).not.toBeInTheDocument();
});
it("an unconfirmed instrument proposal leaves the row incubating", async () => {
  const proposal = {
    id: "proposal1",
    signal: "NEGATIVE",
    receivedAt: row.inoculatedAt,
  };
  const service = api([{ ...row, proposals: [proposal] }]);
  show(service);
  await screen.findByText(/Instrument negative proposal: NEGATIVE/);
  expect(screen.getByText("Incubating")).toBeVisible();
  fireEvent.click(screen.getByRole("button", { name: "Confirm no growth" }));
  fireEvent.click(screen.getByRole("button", { name: "Save", exact: true }));
  await waitFor(() =>
    expect(service.cultureAction).toHaveBeenCalledWith("c1", "r1", "outcome", {
      outcome: "NO_GROWTH",
      proposalId: "proposal1",
    }),
  );
});
it("expands a culture-reading phrase into the reading note and saves it", async () => {
  offerOnePhrasePerContext();
  const service = api();
  show(service);
  fireEvent.click(await screen.findByRole("button", { name: "Add reading" }));
  change("Reading", "growth");
  const field = screen.getByLabelText("Note");
  await typePhraseCode(field);

  expect(field).toHaveValue("Seen Phrase for MICROBIOLOGY_CULTURE_READING ");
  expect(getTextMacros).toHaveBeenCalledWith(
    "MICROBIOLOGY_CULTURE_READING",
    expect.any(AbortSignal),
  );
  fireEvent.click(screen.getByRole("button", { name: "Save", exact: true }));
  await waitFor(() =>
    expect(service.cultureAction).toHaveBeenCalledWith(
      "c1",
      "r1",
      "reading",
      expect.objectContaining({
        note: expect.stringMatching(
          expandedPhrase("MICROBIOLOGY_CULTURE_READING"),
        ),
      }),
    ),
  );
});
it("an extension with reason Other needs a note before it saves", async () => {
  const service = api();
  service.getCultureOptions.mockResolvedValue({
    ...options,
    extensionReasons: [
      ...options.extensionReasons,
      { id: "other", value: "Other" },
    ],
    extendReasonOtherId: "other",
  });
  show(service);
  fireEvent.click(
    await screen.findByRole("button", { name: "Extend incubation" }),
  );
  change("Extend by", "12");
  change("Extension unit", "HOURS");
  change("Extension reason", "other");
  const save = screen.getByRole("button", { name: "Save", exact: true });
  expect(save).toBeDisabled();
  expect(screen.getByLabelText(/^Note/)).toHaveAttribute("aria-required");
  change(/^Note/, "Slow grower");
  expect(save).toBeEnabled();
  change("Extension reason", "await");
  change(/^Note/, "");
  expect(save).toBeEnabled();
  expect(screen.getByLabelText(/^Note/)).not.toHaveAttribute("aria-required");
});
it("shows a refused Other extension's missing note readably", async () => {
  const service = api();
  service.cultureAction.mockRejectedValue({
    response: { message: "MICROBIOLOGY_CULTURE_NOTE_REQUIRED" },
  });
  show(service);
  fireEvent.click(
    await screen.findByRole("button", { name: "Extend incubation" }),
  );
  change("Extend by", "12");
  change("Extension unit", "HOURS");
  change("Extension reason", "await");
  fireEvent.click(screen.getByRole("button", { name: "Save", exact: true }));
  await screen.findByText("Enter a note when the reason is Other.");
});
it("a failed reading save retains its input and shows validation feedback", async () => {
  const service = api();
  service.cultureAction.mockRejectedValue({
    response: { message: "MICROBIOLOGY_CULTURE_CODE" },
  });
  show(service);
  fireEvent.click(await screen.findByRole("button", { name: "Add reading" }));
  change("Reading", "growth");
  change("Note", "Keep this note");
  fireEvent.click(screen.getByRole("button", { name: "Save", exact: true }));
  await screen.findByText("Select an active dictionary option.");
  expect(screen.getByLabelText("Note")).toHaveValue("Keep this note");
});
it("Gram shortcut passes the configured catalog test and the culture source", async () => {
  const choose = vi.fn();
  show(api(), { onChooseTests: choose });
  fireEvent.click(
    await screen.findByRole("button", { name: "Gram stain", exact: true }),
  );
  expect(choose).toHaveBeenCalledWith(
    expect.objectContaining({ id: "r1", source: sources[0] }),
    options.gramStainTest,
  );
});
it("a transfer revokes access to an open mutation form", async () => {
  const service = api();
  const view = show(service);
  fireEvent.click(await screen.findByRole("button", { name: "Add reading" }));
  view.rerender(
    <IntlProvider locale="en" messages={messages}>
      <CaseCultureWorkspace
        detail={{ ...detail, canWrite: false }}
        service={service}
      />
    </IntlProvider>,
  );
  expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  expect(service.cultureAction).not.toHaveBeenCalled();
});

test("Gram stain is disabled on a source outside its specimen catalog", async () => {
  const service = api([{ ...row, sourceSampleItemId: "incompatible" }]);
  service.getCultureOptions.mockResolvedValue({
    ...options,
    sources: [
      ...sources,
      {
        sampleItemId: "incompatible",
        sampleTypeId: "type2",
        specimenType: "Other specimen",
      },
    ],
  });
  show(service);
  expect(
    await screen.findByRole("button", {
      name: messages["microbiology.culture.gramStain"],
    }),
  ).toBeDisabled();
});

test("growth still offers readings and incubation extension", async () => {
  show(api([{ ...row, outcome: "GROWTH", positiveAt: row.inoculatedAt }]));
  expect(
    await screen.findByRole("button", { name: "Add reading" }),
  ).toBeEnabled();
  expect(
    screen.getByRole("button", { name: "Extend incubation" }),
  ).toBeEnabled();
  expect(screen.queryByRole("button", { name: "Record outcome" })).toBeNull();
});

test("changing media applies source-specific incubation defaults before generic defaults", async () => {
  const service = api();
  service.getCultureOptions.mockResolvedValue({
    ...options,
    media: [
      ...options.media,
      { id: 11, name: "Long incubation medium", trackLots: false, lots: [] },
    ],
    mediaLinks: [
      ...options.mediaLinks,
      { mediumItemId: 11, duration: 3, durationUnit: "DAYS" },
      {
        mediumItemId: 11,
        sampleTypeId: "type1",
        duration: 56,
        durationUnit: "DAYS",
        checkIntervalHours: 24,
        loopVolume: 2,
      },
    ],
  });
  show(service);
  fireEvent.click(
    await screen.findByRole("button", { name: "Inoculate culture" }),
  );
  fireEvent.change(screen.getByRole("combobox", { name: "Medium" }), {
    target: { value: "Long incubation" },
  });
  fireEvent.click(
    screen.getByRole("option", {
      name: "Long incubation medium · Lot not tracked",
    }),
  );
  expect(
    screen.getByLabelText(messages["microbiology.culture.duration"], {
      exact: false,
    }),
  ).toHaveValue(56);
  expect(
    screen.getByLabelText(messages["microbiology.culture.durationUnit"], {
      exact: false,
    }),
  ).toHaveValue("DAYS");
  expect(
    screen.getByLabelText(messages["microbiology.culture.checkIntervalHours"]),
  ).toHaveValue(24);
  expect(
    screen.getByLabelText(messages["microbiology.culture.loopVolume"]),
  ).toHaveValue(2);
});
test("changing the source refreshes its media-link incubation defaults", async () => {
  const service = api();
  service.getCultureOptions.mockResolvedValue({
    ...options,
    sources: [
      ...sources,
      { sampleItemId: "s2", sampleTypeId: "type2", label: "SPEC-2" },
    ],
    mediaLinks: [
      ...options.mediaLinks,
      {
        mediumItemId: 10,
        sampleTypeId: "type2",
        duration: 7,
        durationUnit: "DAYS",
      },
    ],
  });
  show(service);
  fireEvent.click(
    await screen.findByRole("button", { name: "Inoculate culture" }),
  );
  fireEvent.change(
    screen.getByLabelText(messages["microbiology.culture.sourceSampleItemId"], {
      exact: false,
    }),
    { target: { value: "s2" } },
  );
  expect(
    screen.getByLabelText(messages["microbiology.culture.duration"], {
      exact: false,
    }),
  ).toHaveValue(7);
  expect(
    screen.getByLabelText(messages["microbiology.culture.durationUnit"], {
      exact: false,
    }),
  ).toHaveValue("DAYS");
});

it.each([null, "missing-source"])(
  "hides source-dependent actions for a historical row with source %s while preserving reading access",
  async (sourceSampleItemId) => {
    show(api([{ ...row, sourceSampleItemId }]));
    await screen.findByRole("heading", { name: /PLATE-1/ });
    expect(
      screen.queryByRole("button", { name: "Subculture", exact: true }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", {
        name: "Add test on this culture",
        exact: true,
      }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Gram stain", exact: true }),
    ).not.toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "Add reading", exact: true }),
    ).toBeEnabled();
  },
);

it.each(["NO_GROWTH", "CONTAMINATED"])(
  "hides new culture work for %s",
  async (outcome) => {
    show(api([{ ...row, outcome, canEditInoculatedAt: false }]));
    await screen.findByText("PLATE-1");
    expect(
      screen.queryByRole("button", { name: "Subculture", exact: true }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Test on culture", exact: true }),
    ).not.toBeInTheDocument();
  },
);

test.each([{}, { atmosphereId: "air", temperature: 37 }])(
  "changing to an unlinked medium clears old conditions and applies its own defaults %j",
  async (environment) => {
    const service = api([]);
    service.getCultureOptions.mockResolvedValue({
      ...options,
      media: [
        ...options.media,
        {
          id: 11,
          name: "Unlinked medium",
          trackLots: false,
          lots: [],
          ...environment,
        },
      ],
    });
    show(service);
    fireEvent.click(
      await screen.findByRole("button", { name: "Inoculate culture" }),
    );
    fireEvent.change(
      screen.getByRole("combobox", { name: "Medium", exact: true }),
      { target: { value: "Unlinked" } },
    );
    fireEvent.click(
      screen.getByRole("option", { name: "Unlinked medium · Lot not tracked" }),
    );
    for (const key of ["duration", "checkIntervalHours", "loopVolume"])
      expect(
        screen.getByLabelText(messages[`microbiology.culture.${key}`], {
          exact: false,
        }),
      ).toHaveValue(null);
    expect(
      screen.getByLabelText(messages["microbiology.culture.durationUnit"], {
        exact: false,
      }),
    ).toHaveValue("");
    expect(
      screen.getByLabelText(messages["microbiology.culture.atmosphereId"], {
        exact: false,
      }),
    ).toHaveValue(environment.atmosphereId || "");
    expect(
      screen.getByLabelText(messages["microbiology.culture.temperature"]),
    ).toHaveValue(environment.temperature ?? null);
    expect(
      screen.getByRole("button", { name: "Save", exact: true }),
    ).toBeDisabled();
  },
);

test("changing source preserves an explicitly tracked lot on the same optional medium", async () => {
  const service = api([]);
  service.getCultureOptions.mockResolvedValue({
    ...options,
    sources: [
      ...sources,
      { sampleItemId: "s2", sampleTypeId: "type1", label: "SPEC-2" },
    ],
    media: [{ ...options.media[0], trackLots: false }],
  });
  show(service);
  fireEvent.click(
    await screen.findByRole("button", { name: "Inoculate culture" }),
  );
  fireEvent.click(screen.getByLabelText("Lot not tracked"));
  change(/^Medium lot/, "20");
  change(/^Source sample or aliquot/, "s2");
  expect(screen.getByLabelText("Lot not tracked")).not.toBeChecked();
  expect(screen.getByLabelText("Medium lot", { exact: false })).toHaveValue(
    "20",
  );
  change(/^Bottle or plate identifier/, "P-TRACKED");
  fireEvent.click(screen.getByRole("button", { name: "Save", exact: true }));
  await waitFor(() =>
    expect(service.inoculateCulture).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({
        sourceSampleItemId: "s2",
        mediumItemId: 10,
        lotId: 20,
        notTracked: false,
      }),
    ),
  );
});

test("changing source keeps a chosen atmosphere that the medium does not set", async () => {
  const service = api([]);
  service.getCultureOptions.mockResolvedValue({
    ...options,
    sources: [
      ...sources,
      { sampleItemId: "s2", sampleTypeId: "type1", label: "SPEC-2" },
    ],
    media: [
      { ...options.media[0], atmosphereId: undefined, temperature: undefined },
    ],
  });
  show(service);
  fireEvent.click(
    await screen.findByRole("button", { name: "Inoculate culture" }),
  );
  const atmosphere = () =>
    screen.getByLabelText(messages["microbiology.culture.atmosphereId"], {
      exact: false,
    });
  const heat = () =>
    screen.getByLabelText(messages["microbiology.culture.temperature"]);
  fireEvent.change(atmosphere(), { target: { value: "air" } });
  fireEvent.change(heat(), { target: { value: "37" } });

  change(/^Source sample or aliquot/, "s2");

  expect(atmosphere()).toHaveValue("air");
  expect(heat()).toHaveValue(37);
});

test("changing source with no medium chosen keeps the typed atmosphere and temperature", async () => {
  const service = api([]);
  service.getCultureOptions.mockResolvedValue({
    ...options,
    sources: [
      ...sources,
      { sampleItemId: "s2", sampleTypeId: "type1", label: "SPEC-2" },
    ],
    mediaLinks: [],
  });
  show(service);
  fireEvent.click(
    await screen.findByRole("button", { name: "Inoculate culture" }),
  );
  const atmosphere = () =>
    screen.getByLabelText(messages["microbiology.culture.atmosphereId"], {
      exact: false,
    });
  const heat = () =>
    screen.getByLabelText(messages["microbiology.culture.temperature"]);
  fireEvent.change(atmosphere(), { target: { value: "air" } });
  fireEvent.change(heat(), { target: { value: "37" } });

  change(/^Source sample or aliquot/, "s2");

  expect(atmosphere()).toHaveValue("air");
  expect(heat()).toHaveValue(37);
});

test("Inoculate culture shows when the chosen source was received", async () => {
  const service = api([]);
  service.getCultureOptions.mockResolvedValue({
    ...options,
    sources: [{ ...sources[0], receivedAt: "2026-10-08T09:00:00Z" }],
  });
  show(service);
  fireEvent.click(
    await screen.findByRole("button", { name: "Inoculate culture" }),
  );

  expect(screen.getByText(/^Sample received /)).toBeInTheDocument();
});

test("ticking lot not tracked clears the chosen lot", async () => {
  const service = api([]);
  service.getCultureOptions.mockResolvedValue({
    ...options,
    media: [{ ...options.media[0], trackLots: false }],
  });
  show(service);
  fireEvent.click(
    await screen.findByRole("button", { name: "Inoculate culture" }),
  );
  fireEvent.click(screen.getByLabelText("Lot not tracked"));
  change("Medium lot", "20", { exact: false });
  fireEvent.click(screen.getByLabelText("Lot not tracked"));
  change("Bottle or plate identifier", "P-UNTRACKED", { exact: false });
  fireEvent.click(screen.getByRole("button", { name: "Save", exact: true }));
  await waitFor(() =>
    expect(service.inoculateCulture).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({ notTracked: true, lotId: null }),
    ),
  );
});

test("changing to a source without a medium link drops the previous source's defaults", async () => {
  const service = api([]);
  service.getCultureOptions.mockResolvedValue({
    ...options,
    sources: [
      ...sources,
      { sampleItemId: "s2", sampleTypeId: "type2", label: "SPEC-2" },
    ],
  });
  show(service);
  fireEvent.click(
    await screen.findByRole("button", { name: "Inoculate culture" }),
  );
  const marked = (key) =>
    screen.getByLabelText(messages[`microbiology.culture.${key}`], {
      exact: false,
    });
  expect(marked("duration")).toHaveValue(48);
  change(messages["microbiology.culture.sourceSampleItemId"], "s2", {
    exact: false,
  });
  for (const key of ["duration", "checkIntervalHours", "loopVolume"])
    expect(marked(key)).toHaveValue(null);
  expect(marked("durationUnit")).toHaveValue("");
  expect(marked("atmosphereId")).toHaveValue("air");
  expect(
    screen.getByLabelText(messages["microbiology.culture.temperature"]),
  ).toHaveValue(35);
});

it("preserves received-isolate provenance while allowing a real subculture", async () => {
  const service = api([
    {
      ...row,
      receivedIsolate: true,
      outcome: "GROWTH",
      positiveAt: row.inoculatedAt,
    },
  ]);
  show(service, { onPickIsolate: vi.fn() });
  const tile = await screen.findByTestId("culture-row-r1");
  expect(
    within(tile).queryByRole("button", {
      name: "Container labels",
      exact: true,
    }),
  ).not.toBeInTheDocument();
  expect(
    within(tile).getAllByText("Growth (received isolate)"),
  ).not.toHaveLength(0);
  expect(
    within(tile).queryByRole("button", { name: "Pick isolate" }),
  ).not.toBeInTheDocument();
  expect(
    within(tile).queryByRole("button", {
      name: messages["microbiology.culture.action.positive-time"],
    }),
  ).not.toBeInTheDocument();
  expect(
    within(tile).queryByRole("button", {
      name: messages["microbiology.culture.action.reading"],
    }),
  ).not.toBeInTheDocument();
  expect(
    within(tile).getByRole("button", {
      name: messages["microbiology.culture.subculture"],
    }),
  ).toBeEnabled();
});

it("lists a received isolate as viability not checked until a culture is inoculated from it", async () => {
  const received = {
    ...options,
    sources: [{ ...sources[0], receivedIsolate: true }],
  };
  const unplated = api([]);
  unplated.getCultureOptions.mockResolvedValue(received);
  const { unmount } = show(unplated);
  expect(
    await screen.findByText("SPEC-1: Received, viability not checked"),
  ).toBeInTheDocument();
  expect(
    screen.getByRole("button", { name: "Inoculate culture" }),
  ).toBeEnabled();
  unmount();
  const plated = api([row]);
  plated.getCultureOptions.mockResolvedValue(received);
  show(plated);
  expect(await screen.findByTestId("culture-row-r1")).toBeInTheDocument();
  expect(screen.queryByText(/viability not checked/)).not.toBeInTheDocument();
});

it("previews an extension from the existing end without resetting inoculation", async () => {
  show(api());
  fireEvent.click(
    await screen.findByRole("button", { name: "Extend incubation" }),
  );
  change("Extend by", "12");
  change("Extension unit", "HOURS");
  const preview = screen.getByText(/New incubation end:/);
  expect(preview).toHaveTextContent(
    format(labWallClock("2026-10-11T22:00:00Z"), "MM/dd/yyyy HH:mm"),
  );
  change("Extend by", "0");
  expect(screen.getByText(/New incubation end:/)).toHaveTextContent(
    "Not available",
  );
});

it.each([
  ["mark-positive", "GROWTH"],
  ["mark-no-growth", "NO_GROWTH"],
])(
  "opens the routed %s outcome and saves it on its culture row",
  async (entryAction, outcome) => {
    const service = api();
    const changed = vi.fn();
    const consumed = vi.fn();
    show(service, {
      entryAction,
      onChanged: changed,
      onEntryActionConsumed: consumed,
    });
    const dialog = await screen.findByRole("dialog");
    expect(within(dialog).getByLabelText("Culture row")).toHaveValue("r1");
    expect(within(dialog).getByLabelText("Outcome")).toHaveValue(outcome);
    fireEvent.click(
      within(dialog).getByRole("button", { name: "Save", exact: true }),
    );
    await waitFor(() =>
      expect(service.cultureAction).toHaveBeenCalledWith(
        "c1",
        "r1",
        "outcome",
        expect.objectContaining({ outcome }),
      ),
    );
    expect(service.cultureAction.mock.calls[0][3]).not.toHaveProperty(
      "cultureRowId",
    );
    expect(changed).toHaveBeenCalledTimes(1);
    expect(consumed).toHaveBeenCalledTimes(1);
  },
);

it("requires an explicit culture selection when a routed outcome has multiple eligible rows", async () => {
  const service = api([
    row,
    { ...row, id: "r2", containerIdentifier: "PLATE-2" },
  ]);
  show(service, { entryAction: "mark-no-growth" });
  const dialog = await screen.findByRole("dialog");
  const save = within(dialog).getByRole("button", {
    name: "Save",
    exact: true,
  });
  expect(save).toBeDisabled();
  fireEvent.change(within(dialog).getByLabelText("Culture row"), {
    target: { value: "r2" },
  });
  fireEvent.click(save);
  await waitFor(() =>
    expect(service.cultureAction).toHaveBeenCalledWith(
      "c1",
      "r2",
      "outcome",
      expect.objectContaining({ outcome: "NO_GROWTH" }),
    ),
  );
});

it("explains a routed outcome without eligible cultures", async () => {
  const service = api([]);
  show(service, { entryAction: "mark-positive" });
  await screen.findByText(
    messages["microbiology.culture.noEligibleOutcomeRows"],
  );
  expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  expect(service.cultureAction).not.toHaveBeenCalled();
});

it("does not open a routed outcome for a read-only viewer", async () => {
  const service = api();
  show(service, {
    entryAction: "mark-positive",
    detail: { ...detail, canWrite: false },
  });
  await screen.findByTestId("culture-row-r1");
  expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  expect(service.cultureAction).not.toHaveBeenCalled();
});

it("opens and consumes the routed primary inoculation action", async () => {
  const consumed = vi.fn();
  show(api([]), {
    entryAction: "start-inoculation",
    onEntryActionConsumed: consumed,
  });
  await screen.findByRole("dialog");
  expect(
    screen.getByLabelText(messages["microbiology.culture.sourceSampleItemId"], {
      exact: false,
    }),
  ).toBeInTheDocument();
  expect(
    screen.queryByLabelText("Parent culture", { exact: false }),
  ).not.toBeInTheDocument();
  expect(consumed).toHaveBeenCalledTimes(1);
});
it("routed subculture requires an eligible parent and preserves its specimen", async () => {
  const consumed = vi.fn();
  const service = api([
    row,
    {
      ...row,
      id: "r2",
      sourceSampleItemId: "s2",
      containerIdentifier: "PLATE-2",
    },
    {
      ...row,
      id: "r3",
      containerIdentifier: "CONCLUDED",
      outcome: "NO_GROWTH",
    },
  ]);
  service.getCultureOptions.mockResolvedValue({
    ...options,
    sources: [
      ...sources,
      { ...sources[0], sampleItemId: "s2", label: "SPEC-2" },
    ],
  });
  show(service, {
    entryAction: "add-subculture",
    onEntryActionConsumed: consumed,
  });
  const parent = await screen.findByLabelText("Parent culture", {
    exact: false,
  });
  expect(parent).toHaveAttribute("aria-required", "true");
  expect(
    screen.queryByRole("option", { name: "CONCLUDED" }),
  ).not.toBeInTheDocument();
  expect(
    screen.getByRole("button", { name: messages["microbiology.culture.save"] }),
  ).toBeDisabled();
  fireEvent.change(parent, { target: { value: "r2" } });
  expect(
    screen.getByLabelText(messages["microbiology.culture.sourceSampleItemId"], {
      exact: false,
    }),
  ).toHaveValue("s2");
  expect(
    screen.getByLabelText(messages["microbiology.culture.sourceSampleItemId"], {
      exact: false,
    }),
  ).toBeDisabled();
  change(/^Bottle or plate identifier/, "SUB-2");
  change(/^Medium lot/, "20");
  fireEvent.click(screen.getByRole("button", { name: "Save", exact: true }));
  await waitFor(() =>
    expect(service.inoculateCulture).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({ parentId: "r2", sourceSampleItemId: "s2" }),
    ),
  );
  expect(consumed).toHaveBeenCalledTimes(1);
});
it("moves keyboard focus into the culture dialog and back to its trigger when it closes", async () => {
  show(api([]));
  const trigger = await screen.findByRole("button", {
    name: "Inoculate culture",
  });
  trigger.focus();
  fireEvent.click(trigger);
  const dialog = screen.getByRole("dialog");
  expect(
    within(dialog).getByLabelText("Source sample or aliquot", { exact: false }),
  ).toHaveFocus();
  fireEvent.keyDown(dialog, { key: "Escape" });
  await waitFor(() =>
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument(),
  );
  await waitFor(() =>
    expect(
      screen.getByRole("button", { name: "Inoculate culture" }),
    ).toHaveFocus(),
  );
});

it("keeps Save off while the browser is offline", async () => {
  const onLine = vi
    .spyOn(window.navigator, "onLine", "get")
    .mockReturnValue(false);
  try {
    show(api([]));
    fireEvent.click(
      await screen.findByRole("button", { name: "Inoculate culture" }),
    );
    change(/^Bottle or plate identifier/, "P-OFFLINE");
    change(/^Medium lot/, "20");
    const dialog = screen.getByRole("dialog");
    expect(
      within(dialog).getByText(
        "You are offline. Changes can't be saved until the connection returns.",
      ),
    ).toBeInTheDocument();
    expect(
      within(dialog).getByRole("button", { name: "Save", exact: true }),
    ).toBeDisabled();
  } finally {
    onLine.mockRestore();
  }
});

it.each([
  [
    "Edit positive time",
    "MICROBIOLOGY_CULTURE_POSITIVE_TIME",
    /^Positive at/,
    "Positive time must be between inoculation and now.",
  ],
  [
    "Edit inoculated time",
    "MICROBIOLOGY_CULTURE_INOCULATED_TIME",
    /^Inoculated at/,
    "Inoculated time must be between sample receipt and now.",
  ],
])(
  "%s shows a refused time inside the dialog on the field",
  async (action, code, label, text) => {
    const service = api([
      { ...row, outcome: "GROWTH", positiveAt: row.incubationEnds },
    ]);
    service.cultureAction.mockRejectedValue({ response: { message: code } });
    show(service);
    fireEvent.click(await screen.findByRole("button", { name: action }));
    const dialog = screen.getByRole("dialog");
    fireEvent.click(
      within(dialog).getByRole("button", { name: "Save", exact: true }),
    );
    expect(await within(dialog).findByText(text)).toBeInTheDocument();
    expect(within(dialog).getByLabelText(label)).toHaveAttribute(
      "aria-invalid",
      "true",
    );
    fireEvent.click(within(dialog).getByRole("button", { name: "Cancel" }));
    await waitFor(() =>
      expect(screen.queryByRole("dialog")).not.toBeInTheDocument(),
    );
    expect(screen.queryByText(text)).not.toBeInTheDocument();
  },
);
it("Inoculate culture shows a refused time inside the dialog on the field", async () => {
  const service = api([]);
  service.inoculateCulture.mockRejectedValue({
    response: { message: "MICROBIOLOGY_CULTURE_INOCULATED_TIME" },
  });
  show(service);
  fireEvent.click(
    await screen.findByRole("button", { name: "Inoculate culture" }),
  );
  const dialog = screen.getByRole("dialog");
  change(/^Bottle or plate identifier/, "P-NEW");
  change(/^Medium lot/, "20");
  fireEvent.click(
    within(dialog).getByRole("button", { name: "Save", exact: true }),
  );
  expect(
    await within(dialog).findByText(
      "Inoculated time must be between sample receipt and now.",
    ),
  ).toBeInTheDocument();
  expect(within(dialog).getByLabelText(/^Inoculated at/)).toHaveAttribute(
    "aria-invalid",
    "true",
  );
});
it("Add reading shows a refused save inside the dialog", async () => {
  const service = api();
  service.cultureAction.mockRejectedValue({
    response: { message: "MICROBIOLOGY_CULTURE_CODE" },
  });
  show(service);
  fireEvent.click(await screen.findByRole("button", { name: "Add reading" }));
  const dialog = screen.getByRole("dialog");
  change("Reading", "growth");
  fireEvent.click(
    within(dialog).getByRole("button", { name: "Save", exact: true }),
  );
  expect(
    await within(dialog).findByText("Select an active dictionary option."),
  ).toBeInTheDocument();
});
it("Edit inoculated time shows a refused positive time inside the dialog", async () => {
  const service = api([
    { ...row, outcome: "GROWTH", positiveAt: row.incubationEnds },
  ]);
  service.cultureAction.mockRejectedValue({
    response: { message: "MICROBIOLOGY_CULTURE_POSITIVE_TIME" },
  });
  show(service);
  fireEvent.click(
    await screen.findByRole("button", { name: "Edit inoculated time" }),
  );
  const dialog = screen.getByRole("dialog");
  fireEvent.click(
    within(dialog).getByRole("button", { name: "Save", exact: true }),
  );
  expect(
    await within(dialog).findByText(
      "Positive time must be between inoculation and now.",
    ),
  ).toBeInTheDocument();
});

it("reports a received isolate that did not grow as non-viable on receipt", async () => {
  const received = [{ ...sources[0], label: "TUBE-1", receivedIsolate: true }];
  const service = {
    ...api([
      { ...row, outcome: "NO_GROWTH" },
      { ...row, id: "r2", parentId: "r1", outcome: "NO_GROWTH" },
    ]),
    getCultureOptions: vi
      .fn()
      .mockResolvedValue({ ...options, sources: received }),
  };
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseCultureWorkspace
        detail={{
          ...detail,
          accessionNumber: "DEV01",
          requesterOrganization: "Ward 3",
          referringSite: "Lae Provincial Lab",
        }}
        service={service}
        onSelect={vi.fn()}
        onChooseTests={vi.fn()}
      />
    </IntlProvider>,
  );

  const links = await screen.findAllByRole("link", {
    name: "Report non-viable isolate",
  });
  expect(links).toHaveLength(1);
  const link = new URL(links[0].getAttribute("href"), "http://lab");
  expect(link.searchParams.get("labNumber")).toBe("DEV01");
  expect(link.searchParams.get("category")).toBe("nce.category.sample");
  expect(link.searchParams.get("description")).toBe(
    "TUBE-1 from Lae Provincial Lab did not grow when plated on receipt (PLATE-1).",
  );
});
const referralLabs = { referralOrganizations: [{ id: "7", value: "QMRL" }] };
it("a subculture of a culture done at a reference laboratory defaults to that laboratory", async () => {
  const service = api([
    { ...row, performingLabId: "7", referenceLabNumber: "QM-1" },
  ]);
  service.getIsolateOptions = vi.fn().mockResolvedValue(referralLabs);
  show(service);
  fireEvent.click(
    await screen.findByRole("button", {
      name: messages["microbiology.culture.subculture"],
    }),
  );
  const dialog = within(screen.getByRole("dialog"));
  await waitFor(() =>
    expect(
      dialog.getByLabelText(messages["order.tests.testedElsewhere.lab"]),
    ).toHaveValue("7"),
  );
  expect(
    dialog.getByLabelText(messages["microbiology.performingLab.number"]),
  ).toHaveValue("QM-1");
  change(/^Bottle or plate identifier/, "SUB-1");
  change(/^Medium lot/, "20");
  fireEvent.click(screen.getByRole("button", { name: "Save", exact: true }));
  await waitFor(() =>
    expect(service.inoculateCulture).toHaveBeenCalledWith(
      "c1",
      expect.objectContaining({
        parentId: "r1",
        performingLabId: "7",
        referenceLabNumber: "QM-1",
      }),
    ),
  );
});
it("choosing another reference laboratory clears the previous laboratory's number", async () => {
  const service = api([
    { ...row, performingLabId: "7", referenceLabNumber: "QM-1" },
  ]);
  service.getIsolateOptions = vi.fn().mockResolvedValue({
    referralOrganizations: [
      { id: "7", value: "QMRL" },
      { id: "8", value: "NRL" },
    ],
  });
  show(service);
  fireEvent.click(
    await screen.findByRole("button", {
      name: messages["microbiology.culture.subculture"],
    }),
  );
  const dialog = within(screen.getByRole("dialog"));
  const lab = dialog.getByLabelText(
    messages["order.tests.testedElsewhere.lab"],
  );
  await waitFor(() => expect(lab).toHaveValue("7"));
  fireEvent.change(lab, { target: { value: "8" } });
  expect(
    dialog.getByLabelText(messages["microbiology.performingLab.number"]),
  ).toHaveValue("");
});
it("records a different performing laboratory for a culture", async () => {
  const service = api();
  service.getIsolateOptions = vi.fn().mockResolvedValue(referralLabs);
  show(service);
  fireEvent.click(
    await screen.findByRole("button", {
      name: messages["microbiology.culture.action.performing-lab"],
    }),
  );
  const dialog = within(screen.getByRole("dialog"));
  await dialog.findByRole("option", { name: "QMRL" });
  fireEvent.change(
    dialog.getByLabelText(messages["order.tests.testedElsewhere.lab"]),
    { target: { value: "7" } },
  );
  fireEvent.change(
    dialog.getByLabelText(messages["microbiology.performingLab.number"]),
    { target: { value: "QM-9" } },
  );
  fireEvent.click(dialog.getByRole("button", { name: "Save", exact: true }));
  await waitFor(() =>
    expect(service.cultureAction).toHaveBeenCalledWith(
      "c1",
      "r1",
      "performing-lab",
      { performingLabId: "7", referenceLabNumber: "QM-9" },
    ),
  );
});
it.each([
  "MICROBIOLOGY_PERFORMING_LAB",
  "MICROBIOLOGY_PERFORMING_LAB_REQUIRED",
  "MICROBIOLOGY_REFERENCE_LAB_NUMBER",
])("explains a performing laboratory refused with %s", async (code) => {
  const service = api();
  service.getIsolateOptions = vi.fn().mockResolvedValue(referralLabs);
  service.cultureAction.mockRejectedValue({ response: { message: code } });
  show(service);
  fireEvent.click(
    await screen.findByRole("button", {
      name: messages["microbiology.culture.action.performing-lab"],
    }),
  );
  const dialog = within(screen.getByRole("dialog"));
  fireEvent.click(dialog.getByRole("button", { name: "Save", exact: true }));
  expect(
    await dialog.findByText(messages[`microbiology.m6.error.${code}`]),
  ).toBeInTheDocument();
});
it("a subculture of a culture done at a laboratory no longer in the active list shows that a laboratory is still chosen", async () => {
  const service = api([
    { ...row, performingLabId: "9", referenceLabNumber: "OLD-1" },
  ]);
  service.getIsolateOptions = vi.fn().mockResolvedValue(referralLabs);
  show(service);
  fireEvent.click(
    await screen.findByRole("button", {
      name: messages["microbiology.culture.subculture"],
    }),
  );
  const dialog = within(screen.getByRole("dialog"));
  await dialog.findByRole("option", { name: "QMRL" });
  expect(
    dialog.getByLabelText(messages["order.tests.testedElsewhere.lab"]),
  ).toHaveValue("9");
  expect(
    dialog.getByRole("option", {
      name: messages["microbiology.performingLab.notListed"],
    }).selected,
  ).toBe(true);
});
it("offers no non-viable report for a received isolate once another of its plates grew", async () => {
  const received = [
    { ...sources[0], label: "TUBE-1", receivedIsolate: true },
    {
      ...sources[0],
      sampleItemId: "s2",
      label: "TUBE-2",
      receivedIsolate: true,
    },
  ];
  const service = {
    ...api([
      { ...row, outcome: "NO_GROWTH" },
      { ...row, id: "r2", containerIdentifier: "PLATE-2", outcome: "GROWTH" },
      {
        ...row,
        id: "r3",
        sourceSampleItemId: "s2",
        containerIdentifier: "PLATE-3",
        outcome: "NO_GROWTH",
      },
    ]),
    getCultureOptions: vi
      .fn()
      .mockResolvedValue({ ...options, sources: received }),
  };
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseCultureWorkspace
        detail={{ ...detail, referringSite: "Lae Provincial Lab" }}
        service={service}
        onSelect={vi.fn()}
        onChooseTests={vi.fn()}
      />
    </IntlProvider>,
  );

  const links = await screen.findAllByRole("link", {
    name: "Report non-viable isolate",
  });
  expect(links).toHaveLength(1);
  expect(
    new URL(links[0].getAttribute("href"), "http://lab").searchParams.get(
      "description",
    ),
  ).toBe(
    "TUBE-2 from Lae Provincial Lab did not grow when plated on receipt (PLATE-3).",
  );
});
it("names the source specimen on each culture card when the case has several specimens", async () => {
  const second = { ...sources[0], sampleItemId: "s2", label: "SPEC-2" };
  const service = {
    ...api([
      row,
      {
        ...row,
        id: "r2",
        sourceSampleItemId: "s2",
        containerIdentifier: "PLATE-2",
      },
    ]),
    getCultureOptions: vi
      .fn()
      .mockResolvedValue({ ...options, sources: [...sources, second] }),
  };
  show(service, { detail: { ...detail, samples: [...sources, second] } });
  const card = await screen.findByTestId("culture-row-r2");
  expect(within(card).getByText("Source sample or aliquot")).toBeTruthy();
  expect(within(card).getByText("SPEC-2")).toBeTruthy();
});
it("names a rejected source specimen on its culture card", async () => {
  const rejected = {
    ...sources[0],
    sampleItemId: "s2",
    label: "SPEC-2",
    sampleRejected: true,
  };
  show(
    api([
      row,
      {
        ...row,
        id: "r2",
        sourceSampleItemId: "s2",
        containerIdentifier: "PLATE-2",
      },
    ]),
    { detail: { ...detail, samples: [...sources, rejected] } },
  );
  const card = await screen.findByTestId("culture-row-r2");
  expect(within(card).getByText("SPEC-2")).toBeTruthy();
});
it("leaves the source specimen off the culture card when the case has one specimen", async () => {
  show(api());
  const card = await screen.findByTestId("culture-row-r1");
  expect(within(card).queryByText("Source sample or aliquot")).toBeNull();
});
