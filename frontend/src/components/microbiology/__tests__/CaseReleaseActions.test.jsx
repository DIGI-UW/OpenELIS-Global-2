import React from "react";
import { vi } from "vitest";
import { render, screen, fireEvent, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";
import CaseReleaseActions from "../CaseReleaseActions";

const newerAttempt =
  "1 agent has a newer validated attempt than the result on the report. Release anyway.";

const readyWithNewer = (ids) => ({
  finalReleaseReady: true,
  blockers: [],
  astNewerAttemptReadingIds: ids,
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
    expect(service.releaseReport).toHaveBeenCalledWith("c1", "final", [], []),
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
  fireEvent.click(
    within(dialog).getByLabelText(
      "1 agent has a newer validated attempt than the result on the report. Release anyway.",
    ),
  );
  expect(confirm).toBeEnabled();
  fireEvent.click(confirm);
  await waitFor(() =>
    expect(service.releaseReport).toHaveBeenCalledWith(
      "c1",
      "amended",
      [],
      ["r2"],
    ),
  );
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
    ),
  );
});
