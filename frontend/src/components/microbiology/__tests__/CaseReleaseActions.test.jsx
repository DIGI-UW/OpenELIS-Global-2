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
    expect(service.releaseReport).toHaveBeenCalledWith("c1", "final", [], []),
  );
});

const reasonDialog = (
  releaseReport,
  isolate = { id: "i1", label: "ISO-1" },
) => {
  const service = {
    getReport: vi.fn().mockResolvedValue({ validatedResults: 0 }),
    getReportVersions: vi.fn().mockResolvedValue([]),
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
        readiness={{
          finalReleaseReady: false,
          releasableWithReason: true,
          blockers: ["AST_RESULTS_MISSING"],
          astMissingIsolates: [isolate],
        }}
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
