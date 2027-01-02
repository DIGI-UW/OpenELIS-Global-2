vi.mock("../../esignature/api", async () => ({
  ...(await vi.importActual("../../esignature/api")),
  isEsigEnabled: vi.fn(() => Promise.resolve({ enabled: false })),
  isUserCertified: vi.fn(() => Promise.resolve({ certified: true })),
  getSessionStatus: vi.fn(() =>
    Promise.resolve({ sessionActive: false, signingCount: 0 }),
  ),
  executeSignature: vi.fn(() => Promise.resolve({ signatureId: 9 })),
}));
vi.mock("../../../UserSessionDetailsContext", async () => {
  const { createContext } = await vi.importActual("react");
  return {
    default: createContext({
      userSessionDetails: { userId: "1", loginName: "admin" },
    }),
  };
});
import React from "react";
import { afterEach, vi } from "vitest";
import { render, screen, fireEvent, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";
import CaseReleaseActions from "../CaseReleaseActions";
import { executeSignature, isEsigEnabled } from "../../esignature/api";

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

const renderWithCurrentStep = (detail, readiness, extra = {}) => {
  const service = {
    getReport: vi.fn().mockResolvedValue({ validatedResults: 1 }),
    getReportVersions: vi.fn().mockResolvedValue([]),
    getReadiness: vi.fn().mockResolvedValue(readiness),
    releaseReport: vi.fn().mockResolvedValue({}),
  };
  render(
    <IntlProvider locale="en" messages={messages}>
      <p id="microbiology-case-current-step" tabIndex={-1}>
        Final report released
      </p>
      <CaseReleaseActions
        detail={detail}
        service={service}
        readiness={readiness}
        onReleased={vi.fn().mockResolvedValue()}
        {...extra}
      />
    </IntlProvider>,
  );
  return service;
};

it("after a final release moves focus to the case's current step", async () => {
  const service = renderWithCurrentStep(
    { id: "c1", canValidate: true },
    { finalReleaseReady: true, blockers: [] },
  );
  fireEvent.click(
    screen.getByRole("button", {
      name: messages["microbiology.m6.finalRelease"],
    }),
  );
  const confirm = await within(await screen.findByRole("dialog")).findByRole(
    "button",
    { name: messages["microbiology.release.final.confirm"] },
  );
  await waitFor(() => expect(confirm).toBeEnabled());
  fireEvent.click(confirm);

  await waitFor(() => expect(service.releaseReport).toHaveBeenCalled());
  await waitFor(() =>
    expect(
      document.getElementById("microbiology-case-current-step"),
    ).toHaveFocus(),
  );
});

it("a partial release returns focus to its button", async () => {
  renderWithCurrentStep(
    { id: "c1", canWrite: true },
    { finalReleaseReady: false, blockers: [] },
    { partialReady: true },
  );
  const partial = screen.getByRole("button", {
    name: messages["microbiology.m6.partialRelease"],
  });
  partial.focus();
  fireEvent.click(partial);
  const confirm = await within(await screen.findByRole("dialog")).findByRole(
    "button",
    { name: "Release partial" },
  );
  await waitFor(() => expect(confirm).toBeEnabled());
  fireEvent.click(confirm);

  await waitFor(() => expect(partial).toHaveFocus());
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
      null,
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
      null,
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
      null,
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
      null,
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

it("offers tested with no reportable result as a reason", async () => {
  reasonDialog(vi.fn(), { id: "i1", label: "ISO-1", tested: true });
  const dialog = await screen.findByRole("dialog");
  expect(
    within(dialog).getByRole("option", {
      name: "Tested, no reportable result",
    }),
  ).toHaveValue("NO_REPORTABLE_RESULT");
});

it("does not offer tested with no reportable result for an isolate never tested", async () => {
  reasonDialog(vi.fn());
  const dialog = await screen.findByRole("dialog");
  await within(dialog).findByLabelText(/no susceptibility result for ISO-1/);
  expect(
    within(dialog).queryByRole("option", {
      name: "Tested, no reportable result",
    }),
  ).not.toBeInTheDocument();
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
      null,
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
      null,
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
      null,
    ),
  );
});

const caseShell = { id: "c1", canValidate: true, sampleItemId: "55" };

const renderSigned = (readiness) => {
  isEsigEnabled.mockResolvedValue({ enabled: true });
  const service = {
    getReport: vi.fn().mockResolvedValue({ validatedResults: 1 }),
    getReportVersions: vi.fn().mockResolvedValue([]),
    getReadiness: vi.fn().mockResolvedValue(readiness),
    releaseReport: vi.fn().mockResolvedValue({}),
  };
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseReleaseActions
        detail={caseShell}
        service={service}
        readiness={readiness}
      />
    </IntlProvider>,
  );
  return service;
};

const releaseButton = () =>
  screen.getByRole("button", {
    name: messages["microbiology.m6.finalRelease"],
  });

const sign = async () => {
  const password = await screen.findByLabelText("Password");
  fireEvent.change(password, { target: { value: "adminADMIN!" } });
  fireEvent.keyDown(password, { key: "Enter", code: "Enter" });
};

it("moves focus into the release dialog when it opens", async () => {
  const readiness = { finalReleaseReady: true, blockers: [] };
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseReleaseActions
        detail={caseShell}
        service={{
          getReport: vi.fn().mockResolvedValue({ validatedResults: 1 }),
          getReportVersions: vi.fn().mockResolvedValue([]),
          getReadiness: vi.fn().mockResolvedValue(readiness),
          releaseReport: vi.fn(),
        }}
        readiness={readiness}
      />
    </IntlProvider>,
  );
  await new Promise((resolve) => setTimeout(resolve, 0));
  releaseButton().focus();
  fireEvent.click(releaseButton());

  const dialog = await screen.findByRole("dialog");
  await waitFor(() => expect(dialog).toContainElement(document.activeElement));
});

describe("with e-signatures on", () => {
  afterEach(() =>
    isEsigEnabled.mockReset().mockResolvedValue({ enabled: false }),
  );

  it("Release opens the sign dialog as the confirmation and releases with that signature", async () => {
    const service = renderSigned({ finalReleaseReady: true, blockers: [] });

    fireEvent.click(releaseButton());
    await screen.findByLabelText("Password");
    expect(
      screen.queryByText(messages["microbiology.release.final.confirmTitle"]),
    ).not.toBeInTheDocument();
    await sign();

    await waitFor(() =>
      expect(executeSignature).toHaveBeenCalledWith(
        expect.objectContaining({
          recordType: "REPORT",
          recordId: 55,
          signatureMeaning: "VALIDATED_AND_RELEASED",
        }),
      ),
    );
    await waitFor(() =>
      expect(service.releaseReport).toHaveBeenCalledWith(
        "c1",
        "final",
        [],
        [],
        [],
        9,
      ),
    );
  });

  it("closes the confirm dialog before the sign dialog opens when results need confirming", async () => {
    const service = renderSigned({
      finalReleaseReady: true,
      blockers: [],
      pendingIncomingIds: ["i1"],
    });

    fireEvent.click(releaseButton());
    fireEvent.click(
      await screen.findByLabelText(
        messages["microbiology.incoming.confirmRelease"],
      ),
    );
    const confirm = screen.getByRole("button", {
      name: messages["microbiology.release.final.confirm"],
    });
    await waitFor(() => expect(confirm).toBeEnabled());
    fireEvent.click(confirm);

    await screen.findByLabelText("Password");
    expect(
      screen.queryByText(messages["microbiology.release.final.confirmTitle"]),
    ).not.toBeInTheDocument();
    await sign();
    await waitFor(() =>
      expect(service.releaseReport).toHaveBeenCalledWith(
        "c1",
        "final",
        ["i1"],
        [],
        [],
        9,
      ),
    );
  });

  it("asks to confirm a newer attempt another session validated after the page loaded", async () => {
    isEsigEnabled.mockResolvedValue({ enabled: true });
    render(
      <IntlProvider locale="en" messages={messages}>
        <CaseReleaseActions
          detail={caseShell}
          service={{
            getReport: vi.fn().mockResolvedValue({ validatedResults: 1 }),
            getReportVersions: vi.fn().mockResolvedValue([]),
            getReadiness: vi.fn().mockResolvedValue(readyWithNewer(["r2"])),
            releaseReport: vi.fn().mockResolvedValue({}),
          }}
          readiness={{ finalReleaseReady: true, blockers: [] }}
        />
      </IntlProvider>,
    );

    fireEvent.click(releaseButton());

    expect(await screen.findByLabelText(newerAttempt)).toBeInTheDocument();
    expect(screen.queryByLabelText("Password")).not.toBeInTheDocument();
  });

  it("does not ask for a signature when the case became blocked after the page loaded", async () => {
    isEsigEnabled.mockResolvedValue({ enabled: true });
    const onReleased = vi.fn();
    const service = {
      getReport: vi.fn().mockResolvedValue({ validatedResults: 1 }),
      getReportVersions: vi.fn().mockResolvedValue([]),
      getReadiness: vi.fn().mockResolvedValue({
        finalReleaseReady: false,
        blockers: ["CULTURE_OUTCOME_REQUIRED"],
      }),
      releaseReport: vi.fn().mockResolvedValue({}),
    };
    render(
      <IntlProvider locale="en" messages={messages}>
        <CaseReleaseActions
          detail={caseShell}
          service={service}
          readiness={{ finalReleaseReady: true, blockers: [] }}
          onReleased={onReleased}
        />
      </IntlProvider>,
    );

    fireEvent.click(releaseButton());

    expect(
      await screen.findByText(
        messages["microbiology.m6.blocker.CULTURE_OUTCOME_REQUIRED"],
      ),
    ).toBeInTheDocument();
    expect(screen.queryByLabelText("Password")).not.toBeInTheDocument();
    expect(onReleased).toHaveBeenCalled();
    expect(service.releaseReport).not.toHaveBeenCalled();
  });

  it("moves focus to what blocks the release when the case became blocked after the page loaded", async () => {
    isEsigEnabled.mockResolvedValue({ enabled: true });
    const service = {
      getReport: vi.fn().mockResolvedValue({ validatedResults: 1 }),
      getReportVersions: vi.fn().mockResolvedValue([]),
      getReadiness: vi.fn().mockResolvedValue({
        finalReleaseReady: false,
        blockers: ["CULTURE_OUTCOME_REQUIRED"],
      }),
      releaseReport: vi.fn().mockResolvedValue({}),
    };
    const Refreshing = () => {
      const [readiness, setReadiness] = React.useState({
        finalReleaseReady: true,
        blockers: [],
      });
      return (
        <CaseReleaseActions
          detail={caseShell}
          service={service}
          readiness={readiness}
          onBlocked={() =>
            setReadiness({
              finalReleaseReady: false,
              blockers: ["CULTURE_OUTCOME_REQUIRED"],
            })
          }
        />
      );
    };
    render(
      <IntlProvider locale="en" messages={messages}>
        <Refreshing />
      </IntlProvider>,
    );
    releaseButton().focus();
    fireEvent.click(releaseButton());

    const blocker = await screen.findByText(
      messages["microbiology.m6.blocker.CULTURE_OUTCOME_REQUIRED"],
    );
    await waitFor(() =>
      expect(document.activeElement).toContainElement(blocker),
    );
  });

  it("names what blocks a signed release the server refused", async () => {
    const service = renderSigned({ finalReleaseReady: true, blockers: [] });
    service.releaseReport.mockRejectedValue(
      Object.assign(new Error("request failed"), {
        response: {
          status: 409,
          error: "MICROBIOLOGY_RELEASE_BLOCKED",
          message: "Final release is blocked",
          blockers: ["CULTURE_OUTCOME_REQUIRED"],
        },
      }),
    );

    fireEvent.click(releaseButton());
    await sign();

    expect(
      await screen.findByText(
        messages["microbiology.m6.blocker.CULTURE_OUTCOME_REQUIRED"],
      ),
    ).toBeInTheDocument();
  });

  it("Escape closes only the sign dialog and returns focus to Release", async () => {
    const service = renderSigned({ finalReleaseReady: true, blockers: [] });

    fireEvent.click(releaseButton());
    const password = await screen.findByLabelText("Password");
    fireEvent.keyDown(password, { key: "Escape", code: "Escape" });

    await waitFor(() => expect(releaseButton()).toHaveFocus());
    expect(screen.queryByLabelText("Password")).not.toBeInTheDocument();
    expect(service.releaseReport).not.toHaveBeenCalled();
  });
});
