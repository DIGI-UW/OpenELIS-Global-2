import React from "react";
import { vi } from "vitest";
import { render, screen, fireEvent, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";
import CaseReleaseActions from "../CaseReleaseActions";

it("asks to confirm release when validated AST results are not selected for report", async () => {
  const service = {
    getReport: vi.fn().mockResolvedValue({ validatedResults: 1 }),
    getReportVersions: vi.fn().mockResolvedValue([]),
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
    expect(service.releaseReport).toHaveBeenCalledWith("c1", "final", []),
  );
});

it("asks to confirm an amended release when a newer validated attempt is not on the report", async () => {
  const service = {
    getReport: vi.fn().mockResolvedValue({ validatedResults: 1 }),
    getReportVersions: vi.fn().mockResolvedValue([{}]),
    releaseReport: vi.fn().mockResolvedValue({}),
  };
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseReleaseActions
        detail={{ id: "c1", canValidate: true, amendmentOpen: true }}
        service={service}
        readiness={{
          finalReleaseReady: true,
          blockers: [],
          astNewerAttemptsNotReported: 1,
        }}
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
    expect(service.releaseReport).toHaveBeenCalledWith("c1", "amended", []),
  );
});
