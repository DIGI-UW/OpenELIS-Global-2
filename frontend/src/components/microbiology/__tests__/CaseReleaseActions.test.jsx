import React from "react";
import { vi } from "vitest";
import { render, screen, fireEvent, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";
import CaseReleaseActions from "../CaseReleaseActions";

const newerAttempt =
  "ISO-1 Ampicillin has a newer validated attempt than the result on the report. Release anyway.";

const readyWithNewer = (ids, agents = ["ISO-1 Ampicillin"]) => ({
  finalReleaseReady: true,
  blockers: [],
  astNewerAttemptReadingIds: ids,
  astNewerAttemptAgents: agents,
});

const openFinalRelease = async (service) => {
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseReleaseActions
        detail={{ id: "c1", canValidate: true }}
        service={service}
        readiness={{ finalReleaseReady: true, blockers: [] }}
      />
    </IntlProvider>,
  );
  fireEvent.click(
    screen.getByRole("button", {
      name: messages["microbiology.m6.finalRelease"],
    }),
  );
  const dialog = await screen.findByRole("dialog");
  return {
    dialog,
    confirm: within(dialog).getByRole("button", {
      name: messages["microbiology.release.final.confirm"],
    }),
  };
};

it("does not offer a new partial version when nothing changed since the last one", async () => {
  const service = {
    getReport: vi.fn().mockResolvedValue({ validatedResults: 1 }),
    getReportVersions: vi.fn().mockResolvedValue([{}]),
    getReadiness: vi.fn().mockResolvedValue({
      finalReleaseReady: false,
      blockers: [],
      partialReportUnchanged: true,
    }),
  };
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseReleaseActions
        detail={{ id: "c1", canWrite: true }}
        service={service}
        readiness={{ finalReleaseReady: false, blockers: [] }}
        partialReady
      />
    </IntlProvider>,
  );
  fireEvent.click(
    screen.getByRole("button", {
      name: messages["microbiology.m6.partialRelease"],
    }),
  );
  const dialog = await screen.findByRole("dialog");
  expect(
    await within(dialog).findByText(
      "Nothing has changed since the last partial report, so there is nothing new to release.",
    ),
  ).toBeInTheDocument();
  expect(
    within(dialog).queryByText(/will be released as report version/),
  ).not.toBeInTheDocument();
  expect(
    within(dialog).getByRole("button", { name: "Release partial" }),
  ).toBeDisabled();
});

it("says nothing changed when a partial release would repeat the last one", async () => {
  const service = {
    getReport: vi.fn().mockResolvedValue({ validatedResults: 1 }),
    getReportVersions: vi.fn().mockResolvedValue([{}]),
    getReadiness: vi
      .fn()
      .mockResolvedValue({ finalReleaseReady: false, blockers: [] }),
    releaseReport: vi.fn().mockRejectedValue(
      Object.assign(new Error("request failed"), {
        response: { status: 409, message: "PARTIAL_REPORT_UNCHANGED" },
      }),
    ),
  };
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseReleaseActions
        detail={{ id: "c1", canWrite: true }}
        service={service}
        readiness={{ finalReleaseReady: false, blockers: [] }}
        partialReady
      />
    </IntlProvider>,
  );
  fireEvent.click(
    screen.getByRole("button", {
      name: messages["microbiology.m6.partialRelease"],
    }),
  );
  fireEvent.click(
    await within(await screen.findByRole("dialog")).findByRole("button", {
      name: "Release partial",
    }),
  );
  expect(
    await screen.findByText(
      "Nothing has changed since the last partial report, so no new version was released.",
    ),
  ).toBeInTheDocument();
});

it("asks to confirm release when validated AST results are not selected for report", async () => {
  const service = {
    getReport: vi.fn().mockResolvedValue({ validatedResults: 1 }),
    getReportVersions: vi.fn().mockResolvedValue([]),
    getReadiness: vi.fn().mockResolvedValue({
      finalReleaseReady: true,
      blockers: [],
      astResultsNotSelected: 9,
    }),
    releaseReport: vi.fn().mockResolvedValue({}),
  };
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseReleaseActions
        detail={{ id: "c1", canValidate: true }}
        service={service}
        readiness={{
          finalReleaseReady: true,
          blockers: [],
          astResultsNotSelected: 9,
        }}
      />
    </IntlProvider>,
  );
  fireEvent.click(
    screen.getByRole("button", {
      name: messages["microbiology.m6.finalRelease"],
    }),
  );
  const dialog = await screen.findByRole("dialog");
  const confirm = await within(dialog).findByRole("button", {
    name: messages["microbiology.release.final.confirm"],
  });
  await waitFor(() =>
    expect(within(dialog).getByRole("checkbox")).toBeInTheDocument(),
  );
  expect(confirm).toBeDisabled();
  fireEvent.click(
    within(dialog).getByLabelText(
      "9 validated AST/DST results are not selected for report and will not print. Release anyway.",
    ),
  );
  expect(confirm).toBeEnabled();
  fireEvent.click(confirm);
  await waitFor(() =>
    expect(service.releaseReport).toHaveBeenCalledWith(
      "c1",
      "final",
      [],
      [],
      [],
    ),
  );
});

it("asks to confirm an amended release when a newer validated attempt is not on the report", async () => {
  const service = {
    getReport: vi.fn().mockResolvedValue({ validatedResults: 1 }),
    getReportVersions: vi.fn().mockResolvedValue([{}]),
    getReadiness: vi.fn().mockResolvedValue(readyWithNewer(["r2"])),
    releaseReport: vi.fn().mockResolvedValue({}),
  };
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseReleaseActions
        detail={{ id: "c1", canValidate: true, amendmentOpen: true }}
        service={service}
        readiness={{ finalReleaseReady: true, blockers: [] }}
      />
    </IntlProvider>,
  );
  fireEvent.click(
    screen.getByRole("button", {
      name: messages["microbiology.m6.amendedRelease"],
    }),
  );
  const dialog = await screen.findByRole("dialog");
  const confirm = await within(dialog).findByRole("button", {
    name: messages["microbiology.m6.amendedRelease"],
  });
  await within(dialog).findByText(/report version 2/);
  expect(confirm).toBeDisabled();
  fireEvent.click(within(dialog).getByLabelText(newerAttempt));
  expect(confirm).toBeEnabled();
  fireEvent.click(confirm);
  await waitFor(() =>
    expect(service.releaseReport).toHaveBeenCalledWith(
      "c1",
      "amended",
      [],
      ["r2"],
      [],
    ),
  );
});

it("names every agent that has a newer validated attempt", async () => {
  const service = {
    getReport: vi.fn().mockResolvedValue({ validatedResults: 2 }),
    getReportVersions: vi.fn().mockResolvedValue([]),
    getReadiness: vi
      .fn()
      .mockResolvedValue(
        readyWithNewer(["r2", "r3"], ["ISO-1 Ampicillin", "ISO-2 Cefazolin"]),
      ),
    releaseReport: vi.fn().mockResolvedValue({}),
  };
  const { dialog } = await openFinalRelease(service);

  expect(
    await within(dialog).findByLabelText(
      "ISO-1 Ampicillin and ISO-2 Cefazolin have a newer validated attempt than the result on the report. Release anyway.",
    ),
  ).not.toBeChecked();
});

it("warns about a newer attempt another session validated after the page loaded", async () => {
  const service = {
    getReport: vi.fn().mockResolvedValue({ validatedResults: 1 }),
    getReportVersions: vi.fn().mockResolvedValue([]),
    getReadiness: vi.fn().mockResolvedValue(readyWithNewer(["r2"])),
    releaseReport: vi.fn().mockResolvedValue({}),
  };
  const { dialog, confirm } = await openFinalRelease(service);

  fireEvent.click(await within(dialog).findByLabelText(newerAttempt));
  fireEvent.click(confirm);

  await waitFor(() =>
    expect(service.releaseReport).toHaveBeenCalledWith(
      "c1",
      "final",
      [],
      ["r2"],
      [],
    ),
  );
});

it("asks again when another session validates a newer attempt while the dialog is open", async () => {
  const service = {
    getReport: vi.fn().mockResolvedValue({ validatedResults: 1 }),
    getReportVersions: vi.fn().mockResolvedValue([]),
    getReadiness: vi
      .fn()
      .mockResolvedValueOnce(readyWithNewer(["r2"]))
      .mockResolvedValue(readyWithNewer(["r3"])),
    releaseReport: vi
      .fn()
      .mockRejectedValueOnce(
        Object.assign(new Error("request failed"), {
          response: {
            message: "MICROBIOLOGY_AST_NEWER_ATTEMPT_CONFIRM_RELEASE",
          },
        }),
      )
      .mockResolvedValue({}),
  };
  const { dialog, confirm } = await openFinalRelease(service);
  fireEvent.click(await within(dialog).findByLabelText(newerAttempt));
  fireEvent.click(confirm);

  await waitFor(() =>
    expect(within(dialog).getByLabelText(newerAttempt)).not.toBeChecked(),
  );
  expect(confirm).toBeDisabled();
  await within(dialog).findByText(/report version 1/);
  expect(service.getReadiness).toHaveBeenCalledTimes(2);
  fireEvent.click(within(dialog).getByLabelText(newerAttempt));
  fireEvent.click(confirm);

  await waitFor(() =>
    expect(service.releaseReport).toHaveBeenLastCalledWith(
      "c1",
      "final",
      [],
      ["r3"],
      [],
    ),
  );
});

const reasonDialog = (
  releaseReport,
  isolate = { id: "i1", label: "ISO-1" },
) => {
  const readiness = {
    finalReleaseReady: false,
    releasableWithReason: true,
    blockers: ["AST_RESULTS_MISSING"],
    astMissingIsolates: [isolate],
  };
  const service = {
    getReport: vi.fn().mockResolvedValue({ validatedResults: 0 }),
    getReportVersions: vi.fn().mockResolvedValue([]),
    getReadiness: vi.fn().mockResolvedValue(readiness),
    getIsolateOptions: vi.fn().mockResolvedValue({
      referralOrganizations: [{ id: "lab1", value: "National reference lab" }],
    }),
    releaseReport,
  };
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseReleaseActions
        detail={{ id: "c1", canValidate: true }}
        service={service}
        readiness={readiness}
      />
    </IntlProvider>,
  );
  const final = screen.getByRole("button", { name: /Release final report/ });
  expect(final).toBeEnabled();
  fireEvent.click(final);
  return service;
};

it("offers susceptibility testing not indicated as a reason", async () => {
  reasonDialog(vi.fn());
  const dialog = await screen.findByRole("dialog");
  expect(
    within(dialog).getByRole("option", {
      name: "Susceptibility testing not indicated for this organism",
    }),
  ).toHaveValue("NOT_INDICATED");
});

it("offers the reason recorded at the last release", async () => {
  const previous = {
    isolateId: "i1",
    reason: "REFERRED",
    organizationId: null,
    note: null,
  };
  const service = reasonDialog(vi.fn().mockResolvedValue({}), {
    id: "i1",
    label: "ISO-1",
    previous,
  });
  const dialog = await screen.findByRole("dialog");
  expect(
    within(dialog).getByLabelText(/no susceptibility result for ISO-1/),
  ).toHaveValue("REFERRED");
  const confirm = await within(dialog).findByRole("button", {
    name: messages["microbiology.release.final.confirm"],
  });
  await waitFor(() => expect(confirm).toBeEnabled());
  fireEvent.click(confirm);
  await waitFor(() =>
    expect(service.releaseReport).toHaveBeenCalledWith(
      "c1",
      "final",
      [],
      [],
      [previous],
    ),
  );
});

it("releases a significant isolate without AST once a complete reason is given", async () => {
  const service = reasonDialog(vi.fn().mockResolvedValue({}));
  const dialog = await screen.findByRole("dialog");
  const confirm = await within(dialog).findByRole("button", {
    name: messages["microbiology.release.final.confirm"],
  });
  expect(confirm).toBeDisabled();
  expect(
    within(dialog).getByLabelText(/no susceptibility result for ISO-1/),
  ).toHaveAttribute("aria-required", "true");
  fireEvent.change(
    within(dialog).getByLabelText(/no susceptibility result for ISO-1/),
    { target: { value: "REFERENCE_LAB" } },
  );
  expect(confirm).toBeDisabled();
  await within(dialog).findByRole("option", {
    name: "National reference lab",
  });
  fireEvent.change(
    within(dialog).getByLabelText(/Laboratory that performed the testing/),
    {
      target: { value: "lab1" },
    },
  );
  expect(confirm).toBeEnabled();
  fireEvent.click(confirm);
  await waitFor(() =>
    expect(service.releaseReport).toHaveBeenCalledWith(
      "c1",
      "final",
      [],
      [],
      [
        {
          isolateId: "i1",
          reason: "REFERENCE_LAB",
          organizationId: "lab1",
          note: null,
        },
      ],
    ),
  );
});

it("explains a refused reason inside the release dialog", async () => {
  reasonDialog(
    vi.fn().mockRejectedValue(
      Object.assign(new Error("request failed"), {
        response: {
          status: 400,
          message: "MICROBIOLOGY_AST_NOT_PERFORMED_INVALID",
        },
      }),
    ),
  );
  const dialog = await screen.findByRole("dialog");
  fireEvent.change(
    within(dialog).getByLabelText(/no susceptibility result for ISO-1/),
    { target: { value: "OTHER" } },
  );
  fireEvent.change(within(dialog).getByLabelText(/^Reason/), {
    target: { value: "Culture sent for whole genome sequencing" },
  });
  fireEvent.click(
    within(dialog).getByRole("button", {
      name: messages["microbiology.release.final.confirm"],
    }),
  );
  expect(
    await within(dialog).findByText(
      messages["microbiology.release.astNotPerformed.invalid"],
    ),
  ).toBeInTheDocument();
});

it("needs both the newer-attempt confirmation and a reason before releasing, and sends both", async () => {
  const readiness = {
    finalReleaseReady: false,
    releasableWithReason: true,
    blockers: ["AST_RESULTS_MISSING"],
    astMissingIsolates: [{ id: "i2", label: "ISO-2" }],
    astNewerAttemptReadingIds: ["r2"],
    astNewerAttemptAgents: ["ISO-1 Ampicillin"],
  };
  const service = {
    getReport: vi.fn().mockResolvedValue({ validatedResults: 1 }),
    getReportVersions: vi.fn().mockResolvedValue([]),
    getReadiness: vi.fn().mockResolvedValue(readiness),
    getIsolateOptions: vi.fn().mockResolvedValue({ referralOrganizations: [] }),
    releaseReport: vi.fn().mockResolvedValue({}),
  };
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseReleaseActions
        detail={{ id: "c1", canValidate: true }}
        service={service}
        readiness={readiness}
      />
    </IntlProvider>,
  );
  fireEvent.click(screen.getByRole("button", { name: /Release final report/ }));
  const dialog = await screen.findByRole("dialog");
  const confirm = await within(dialog).findByRole("button", {
    name: messages["microbiology.release.final.confirm"],
  });
  await within(dialog).findByText(/report version 1/);

  fireEvent.click(within(dialog).getByLabelText(newerAttempt));
  expect(confirm).toBeDisabled();
  fireEvent.change(
    within(dialog).getByLabelText(/no susceptibility result for ISO-2/),
    { target: { value: "NOT_INDICATED" } },
  );
  expect(confirm).toBeEnabled();
  fireEvent.click(within(dialog).getByLabelText(newerAttempt));
  expect(confirm).toBeDisabled();
  fireEvent.click(within(dialog).getByLabelText(newerAttempt));
  fireEvent.click(confirm);

  await waitFor(() =>
    expect(service.releaseReport).toHaveBeenCalledWith(
      "c1",
      "final",
      [],
      ["r2"],
      [
        {
          isolateId: "i2",
          reason: "NOT_INDICATED",
          organizationId: null,
          note: null,
        },
      ],
    ),
  );
});
