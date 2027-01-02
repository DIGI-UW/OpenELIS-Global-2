import React from "react";
import { render, screen } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import { IntlProvider } from "react-intl";
import { vi } from "vitest";
import CriticalCommunicationPanel from "../CriticalCommunicationPanel";
import MicrobiologyService from "../MicrobiologyService";
import { getFromOpenElisServer } from "../../utils/Utils";
vi.mock("../../utils/Utils", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(actual.getFromOpenElisServer),
  };
});
import messages from "../../../languages/en.json";
import { ConfigurationContext } from "../../layout/Layout";
import { loadLabClock, resetLabClock } from "../../utils/labClock";

const renderPanel = (service, props = {}) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <CriticalCommunicationPanel
        caseId="case-1"
        sampleItemId="sample-1"
        service={service}
        {...props}
      />
    </IntlProvider>,
  );

describe("CriticalCommunicationPanel", () => {
  it("offers projected patient-report results as communication targets", async () => {
    const user = userEvent.setup();
    const service = {
      getCriticalCommunications: vi.fn().mockResolvedValue([]),
    };

    renderPanel(service, {
      projectedResults: [
        { id: "result-1", label: "Blood culture panel - Organism" },
        { id: "result-2", label: "Blood culture panel - Gram stain" },
      ],
    });

    await user.selectOptions(
      await screen.findByLabelText("Critical result target"),
      "RESULT",
    );

    expect(
      screen.getByRole("option", { name: "Blood culture panel - Organism" }),
    ).toHaveValue("result-1");
    expect(
      screen.getByRole("option", { name: "Blood culture panel - Gram stain" }),
    ).toHaveValue("result-2");
    expect(
      screen.queryByRole("option", { name: "result-1" }),
    ).not.toBeInTheDocument();
  });

  it("offers result and isolate targets only when the case has one", async () => {
    renderPanel({ getCriticalCommunications: vi.fn().mockResolvedValue([]) });

    const targets = await screen.findByLabelText("Critical result target");
    expect([...targets.options].map((option) => option.value)).toEqual([
      "CASE",
      "SAMPLE_ITEM",
    ]);
  });

  it("locks a communication opened from a result entry point to that result", async () => {
    renderPanel(
      { getCriticalCommunications: vi.fn().mockResolvedValue([]) },
      {
        projectedResults: [
          { id: "result-1", label: "Blood culture panel - Organism" },
        ],
        entryTargetType: "RESULT",
        entryTargetId: "result-1",
      },
    );

    const targets = await screen.findByLabelText("Critical result target");
    expect(targets).toBeDisabled();
    expect(targets).toHaveValue("RESULT");
    expect(screen.getByLabelText("Target record")).toBeDisabled();
    expect(screen.getByLabelText("Target record")).toHaveValue("result-1");
    expect(
      screen.getByRole("option", { name: "Blood culture panel - Organism" }),
    ).toBeInTheDocument();
  });

  it("logs a call with its outcome and resolves its follow-up without an acknowledge step", async () => {
    const user = userEvent.setup();
    const service = {
      getCriticalCommunications: vi
        .fn()
        .mockResolvedValueOnce([])
        .mockResolvedValueOnce([
          {
            id: "comm-1",
            recipient: "Provider on call",
            message: "Positive blood culture called",
            outcome: "UNABLE_TO_REACH",
            followUpNeeded: true,
            acknowledgementStatus: "OPEN",
          },
        ])
        .mockResolvedValueOnce([
          {
            id: "comm-1",
            recipient: "Provider on call",
            message: "Positive blood culture called",
            outcome: "UNABLE_TO_REACH",
            followUpNeeded: true,
            acknowledgementStatus: "CLOSED",
            resolutionNote: "Reached the ward on the second call",
          },
        ]),
      logCriticalCommunication: vi.fn().mockResolvedValue({ id: "comm-1" }),
      closeCriticalCommunication: vi.fn().mockResolvedValue({ id: "comm-1" }),
    };

    renderPanel(service);

    await user.type(
      await screen.findByLabelText("Recipient"),
      "Provider on call",
    );
    await user.selectOptions(
      screen.getByLabelText("Call outcome"),
      "Unable to reach",
    );
    await user.type(
      screen.getByLabelText("Message"),
      "Positive blood culture called",
    );
    await user.click(screen.getByRole("button", { name: "Log communication" }));

    await waitFor(() =>
      expect(service.logCriticalCommunication).toHaveBeenCalledWith("case-1", {
        targetType: "CASE",
        targetId: "case-1",
        recipient: "Provider on call",
        recipientContact: "",
        communicationMethod: "PHONE",
        outcome: "UNABLE_TO_REACH",
        message: "Positive blood culture called",
        followUpNeeded: true,
      }),
    );
    expect(await screen.findByText("Open")).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Acknowledge" }),
    ).not.toBeInTheDocument();
    expect(screen.getByLabelText("Call outcome")).toHaveValue("");

    await user.click(screen.getByRole("button", { name: "Resolve follow-up" }));
    const save = screen.getByRole("button", { name: "Resolve follow-up" });
    expect(save).toBeDisabled();
    await user.type(
      screen.getByLabelText("Resolution note"),
      "Reached the ward on the second call",
    );
    expect(save).toBeEnabled();
    await user.click(save);

    await waitFor(() =>
      expect(service.closeCriticalCommunication).toHaveBeenCalledWith(
        "comm-1",
        {
          resolutionNote: "Reached the ward on the second call",
        },
      ),
    );
    expect(await screen.findByText("Closed")).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Resolve follow-up" }),
    ).not.toBeInTheDocument();
  });

  it("offers Resolve follow-up and a status only on a record that needs follow-up", async () => {
    const service = {
      getCriticalCommunications: vi.fn().mockResolvedValue([
        {
          id: "comm-1",
          recipient: "Provider on call",
          message: "Read back by the ward",
          outcome: "CONFIRMED",
          followUpNeeded: false,
          acknowledgementStatus: "OPEN",
        },
        {
          id: "comm-2",
          recipient: "Provider on call",
          message: "No answer on the ward",
          outcome: "UNABLE_TO_REACH",
          followUpNeeded: true,
          acknowledgementStatus: "OPEN",
        },
      ]),
    };

    renderPanel(service);

    expect(
      await screen.findByRole("button", { name: "Resolve follow-up" }),
    ).toBeInTheDocument();
    expect(
      screen.getAllByRole("button", { name: "Resolve follow-up" }),
    ).toHaveLength(1);
    expect(screen.getAllByTestId("microbiology-critical-status")).toHaveLength(
      1,
    );
  });

  it("counts calls in red only while one still needs follow-up", async () => {
    const service = {
      getCriticalCommunications: vi.fn().mockResolvedValue([
        {
          id: "comm-1",
          recipient: "Provider on call",
          message: "Read back by the ward",
          outcome: "CONFIRMED",
          followUpNeeded: false,
          acknowledgementStatus: "OPEN",
        },
      ]),
    };

    const { container } = renderPanel(service);

    const count = container.querySelector(
      ".microbiology-card__header .cds--tag",
    );
    await waitFor(() => expect(count).toHaveTextContent("1"));
    expect(count).toHaveClass("cds--tag--gray");
    expect(count).not.toHaveClass("cds--tag--red");
  });

  it("requires a call outcome before logging", async () => {
    const user = userEvent.setup();
    const service = {
      getCriticalCommunications: vi.fn().mockResolvedValue([]),
      logCriticalCommunication: vi.fn().mockResolvedValue({ id: "comm-1" }),
    };

    renderPanel(service);

    expect(await screen.findByLabelText("Call outcome")).toHaveValue("");
    await user.type(screen.getByLabelText("Recipient"), "Provider on call");
    await user.type(
      screen.getByLabelText("Message"),
      "Positive blood culture called",
    );
    await user.click(screen.getByRole("button", { name: "Log communication" }));

    expect(
      await screen.findByText(
        "Choose a target and an outcome, and provide the recipient and message.",
      ),
    ).toBeInTheDocument();
    expect(service.logCriticalCommunication).not.toHaveBeenCalled();
  });

  it("ticks follow-up for a call without read-back and unticks it for a confirmed one", async () => {
    const user = userEvent.setup();
    const service = {
      getCriticalCommunications: vi.fn().mockResolvedValue([]),
    };

    renderPanel(service);

    const outcome = await screen.findByLabelText("Call outcome");
    const followUp = screen.getByLabelText("Follow-up needed");
    await user.selectOptions(outcome, "Confirmed (read back)");
    expect(followUp).not.toBeChecked();
    await user.selectOptions(outcome, "Unable to reach");
    expect(followUp).toBeChecked();
    await user.selectOptions(outcome, "Confirmed (read back)");
    expect(followUp).not.toBeChecked();
    await user.selectOptions(outcome, "Reached, no read-back");
    expect(followUp).toBeChecked();
    await user.click(followUp);
    expect(followUp).not.toBeChecked();
  });

  it("shows each logged record's call outcome", async () => {
    const service = {
      getCriticalCommunications: vi.fn().mockResolvedValue([
        {
          id: "comm-1",
          recipient: "Provider on call",
          message: "Positive blood culture called",
          targetType: "CASE",
          communicationMethod: "PHONE",
          outcome: "REACHED_NO_READBACK",
          acknowledgementStatus: "OPEN",
        },
      ]),
    };

    renderPanel(service, { isReadOnly: true });

    expect(
      await screen.findByText("Reached, no read-back", { exact: false }),
    ).toBeInTheDocument();
  });

  it("locks a communication opened from an isolate entry point to that isolate", async () => {
    const service = {
      getCriticalCommunications: vi.fn().mockResolvedValue([]),
      logCriticalCommunication: vi.fn().mockResolvedValue({ id: "comm-1" }),
    };
    const user = userEvent.setup();

    renderPanel(service, {
      isolates: [{ id: "isolate-1", isolateLabel: "ISO-1" }],
      entryTargetType: "ISOLATE",
      entryTargetId: "isolate-1",
    });

    expect(
      await screen.findByLabelText("Critical result target"),
    ).toBeDisabled();
    expect(screen.getByLabelText("Target record")).toBeDisabled();
    await user.type(screen.getByLabelText("Recipient"), "Provider on call");
    await user.selectOptions(
      screen.getByLabelText("Call outcome"),
      "Confirmed (read back)",
    );
    await user.type(screen.getByLabelText("Message"), "Critical isolate");
    await user.click(screen.getByRole("button", { name: "Log communication" }));

    await waitFor(() =>
      expect(service.logCriticalCommunication).toHaveBeenCalledWith("case-1", {
        targetType: "ISOLATE",
        targetId: "isolate-1",
        recipient: "Provider on call",
        recipientContact: "",
        communicationMethod: "PHONE",
        outcome: "CONFIRMED",
        message: "Critical isolate",
        followUpNeeded: false,
      }),
    );
  });

  it.each([
    ["CASE", "case-1"],
    ["SAMPLE_ITEM", "sample-1"],
  ])(
    "does not show the internal id for a %s target and still sends it",
    async (targetType, targetId) => {
      const user = userEvent.setup();
      const service = {
        getCriticalCommunications: vi.fn().mockResolvedValue([]),
        logCriticalCommunication: vi.fn().mockResolvedValue({ id: "comm-1" }),
      };
      renderPanel(service);

      await user.selectOptions(
        await screen.findByLabelText("Critical result target"),
        targetType,
      );
      expect(screen.queryByLabelText("Target record")).not.toBeInTheDocument();
      expect(screen.queryByDisplayValue(targetId)).not.toBeInTheDocument();
      await user.type(screen.getByLabelText("Recipient"), "Provider on call");
      await user.selectOptions(
        screen.getByLabelText("Call outcome"),
        "Confirmed (read back)",
      );
      await user.type(screen.getByLabelText("Message"), "Critical value");
      await user.click(
        screen.getByRole("button", { name: "Log communication" }),
      );

      await waitFor(() =>
        expect(service.logCriticalCommunication).toHaveBeenCalledWith(
          "case-1",
          expect.objectContaining({ targetType, targetId }),
        ),
      );
    },
  );

  it("offers a case's specimens by label for a Sample Item target, starting on its own specimen", async () => {
    const user = userEvent.setup();
    const service = {
      getCriticalCommunications: vi.fn().mockResolvedValue([]),
      logCriticalCommunication: vi.fn().mockResolvedValue({ id: "comm-1" }),
    };
    renderPanel(service, {
      specimens: [
        { id: "sample-1", label: "DEV0127-1" },
        { id: "sample-2", label: "DEV0127-2" },
      ],
    });

    await user.selectOptions(
      await screen.findByLabelText("Critical result target"),
      "SAMPLE_ITEM",
    );
    const record = screen.getByLabelText("Target record");
    expect(record).toHaveValue("sample-1");
    await user.selectOptions(record, "DEV0127-2");
    await user.type(screen.getByLabelText("Recipient"), "Provider on call");
    await user.selectOptions(
      screen.getByLabelText("Call outcome"),
      "Confirmed (read back)",
    );
    await user.type(screen.getByLabelText("Message"), "Specimen rejected");
    await user.click(screen.getByRole("button", { name: "Log communication" }));

    await waitFor(() =>
      expect(service.logCriticalCommunication).toHaveBeenCalledWith(
        "case-1",
        expect.objectContaining({
          targetType: "SAMPLE_ITEM",
          targetId: "sample-2",
        }),
      ),
    );
  });

  it("names the result of a logged Result call on a case with several specimens", async () => {
    renderPanel(
      {
        getCriticalCommunications: vi.fn().mockResolvedValue([
          {
            id: "comm-1",
            recipient: "Provider on call",
            message: "Positive stain called",
            targetType: "RESULT",
            targetId: "result-2",
            communicationMethod: "PHONE",
            outcome: "CONFIRMED",
            acknowledgementStatus: "OPEN",
          },
        ]),
      },
      {
        isReadOnly: true,
        specimens: [
          { id: "sample-1", label: "DEV0127-1" },
          { id: "sample-2", label: "DEV0127-2" },
        ],
        projectedResults: [
          { id: "result-1", label: "Gram stain (DEV0127-1)" },
          { id: "result-2", label: "Gram stain (DEV0127-2)" },
        ],
      },
    );

    expect(
      await screen.findByText("Gram stain (DEV0127-2)", { exact: false }),
    ).toBeInTheDocument();
  });

  it("names the specimen of a logged Sample Item call", async () => {
    renderPanel(
      {
        getCriticalCommunications: vi.fn().mockResolvedValue([
          {
            id: "comm-1",
            recipient: "Provider on call",
            message: "Specimen rejected",
            targetType: "SAMPLE_ITEM",
            targetId: "sample-2",
            communicationMethod: "PHONE",
            outcome: "CONFIRMED",
            acknowledgementStatus: "OPEN",
          },
        ]),
      },
      {
        isReadOnly: true,
        specimens: [
          { id: "sample-1", label: "DEV0127-1" },
          { id: "sample-2", label: "DEV0127-2" },
        ],
      },
    );

    expect(
      await screen.findByText("DEV0127-2", { exact: false }),
    ).toBeInTheDocument();
    expect(screen.queryByText("DEV0127-1", { exact: false })).toBeNull();
  });

  it("names who closed a follow-up and when", async () => {
    renderPanel({
      getCriticalCommunications: vi.fn().mockResolvedValue([
        {
          id: "comm-1",
          recipient: "Provider on call",
          message: "Positive blood culture called",
          targetType: "CASE",
          communicationMethod: "PHONE",
          outcome: "UNABLE_TO_REACH",
          followUpNeeded: true,
          acknowledgementStatus: "CLOSED",
          resolutionNote: "Reached the ward on the second call",
          closedBy: "7",
          closedByDisplay: "Ben Okello",
          closedAt: "2026-08-04T10:00:00Z",
        },
      ]),
    });

    expect(
      await screen.findByText(/^Closed by Ben Okello · /),
    ).toBeInTheDocument();
  });

  it("shows when each logged call was made in the site's date format", async () => {
    getFromOpenElisServer.mockImplementationOnce((url, callback) =>
      callback({ timezone: "Pacific/Kiritimati" }),
    );
    await loadLabClock();
    try {
      render(
        <ConfigurationContext.Provider
          value={{ configurationProperties: { DEFAULT_DATE_LOCALE: "fr-FR" } }}
        >
          <IntlProvider locale="en" messages={messages}>
            <CriticalCommunicationPanel
              caseId="case-1"
              sampleItemId="sample-1"
              service={{
                getCriticalCommunications: vi.fn().mockResolvedValue([
                  {
                    id: "comm-1",
                    recipient: "Provider on call",
                    message: "Positive blood culture called",
                    targetType: "CASE",
                    communicationMethod: "PHONE",
                    outcome: "CONFIRMED",
                    communicatedAt: "2026-08-04T10:00:00Z",
                  },
                ]),
              }}
            />
          </IntlProvider>
        </ConfigurationContext.Provider>,
      );
      expect(
        await screen.findByText(/05\/08\/2026 00:00 GMT\+14/),
      ).toBeInTheDocument();
    } finally {
      resetLabClock();
    }
  });
});
it("keeps Log communication disabled while the browser is offline", async () => {
  const onLine = vi
    .spyOn(window.navigator, "onLine", "get")
    .mockReturnValue(false);
  try {
    renderPanel({ getCriticalCommunications: vi.fn().mockResolvedValue([]) });
    expect(
      await screen.findByRole("button", { name: "Log communication" }),
    ).toBeDisabled();
  } finally {
    onLine.mockRestore();
  }
});

it("says the calls could not be loaded instead of listing none", async () => {
  getFromOpenElisServer.mockImplementation((url, callback) =>
    callback(undefined),
  );
  try {
    renderPanel(MicrobiologyService);
    expect(
      await screen.findByText(messages["microbiology.case.loadError"]),
    ).toBeInTheDocument();
    expect(
      screen.queryByText(messages["microbiology.critical.none"]),
    ).toBeNull();
  } finally {
    getFromOpenElisServer.mockReset();
  }
});
