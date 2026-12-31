import React from "react";
import { vi } from "vitest";
import { act, render, screen, fireEvent, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { IntlProvider } from "react-intl";
import messages from "../../../languages/en.json";
import CaseIncomingWorkspace from "../CaseIncomingWorkspace";

const components = [
  { componentId: "one", value: "90" },
  { componentId: "two", value: "-3" },
  { componentId: "three", value: "12" },
];
const refusal = {
  response: {
    status: 422,
    code: "ACKNOWLEDGEMENT_REQUIRED",
    acknowledgementRequired: [
      { kind: "CRITICAL", componentId: "one", value: "90" },
      { kind: "INVALID", componentId: "two", value: "-3" },
    ],
  },
};
function show() {
  const service = {
    getIncoming: vi.fn().mockResolvedValue([
      {
        id: "incoming",
        testName: "Culture measurement",
        state: "WAITING",
        sampleItemId: "sample",
        receivedAt: "2026-10-22T12:00:00Z",
        result: { components, note: "Instrument note" },
      },
    ]),
    placeIncoming: vi.fn().mockRejectedValueOnce(refusal).mockResolvedValue({}),
  };
  const onChanged = vi.fn();
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseIncomingWorkspace
        detail={{
          id: "case",
          canWrite: true,
          samples: [{ sampleItemId: "sample", label: "Tube 1" }],
        }}
        service={service}
        onChanged={onChanged}
      />
    </IntlProvider>,
  );
  return { service, onChanged };
}
it("confirms only the refused components and preserves the incoming values and note", async () => {
  const { service, onChanged } = show();
  fireEvent.click(
    await screen.findByRole("button", {
      name: messages["microbiology.incoming.review"],
    }),
  );
  fireEvent.click(
    screen.getByRole("button", {
      name: messages["microbiology.incoming.place"],
    }),
  );
  expect(await screen.findByTestId("result-alert-modal")).toBeInTheDocument();
  expect(onChanged).not.toHaveBeenCalled();
  fireEvent.click(
    screen.getByRole("button", {
      name: /Acknowledge and save/,
    }),
  );
  await waitFor(() => expect(onChanged).toHaveBeenCalledOnce());
  expect(service.placeIncoming).toHaveBeenLastCalledWith("case", "incoming", {
    sampleItemId: "sample",
    targetCaseId: "case",
    reason: "",
    result: {
      note: "Instrument note",
      components: [
        {
          ...components[0],
          criticalAcknowledged: true,
          invalidResultConfirmed: false,
        },
        {
          ...components[1],
          criticalAcknowledged: false,
          invalidResultConfirmed: true,
        },
        {
          ...components[2],
          criticalAcknowledged: false,
          invalidResultConfirmed: false,
        },
      ],
    },
  });
});
it("keeps the item open without retrying when acknowledgement is declined", async () => {
  const { service, onChanged } = show();
  fireEvent.click(
    await screen.findByRole("button", {
      name: messages["microbiology.incoming.review"],
    }),
  );
  fireEvent.click(
    screen.getByRole("button", {
      name: messages["microbiology.incoming.place"],
    }),
  );
  await screen.findByTestId("result-alert-modal");
  fireEvent.click(
    screen.getByRole("button", {
      name: messages["label.results.alert.correct"],
    }),
  );
  expect(screen.queryByTestId("result-alert-modal")).not.toBeInTheDocument();
  expect(service.placeIncoming).toHaveBeenCalledTimes(1);
  expect(onChanged).not.toHaveBeenCalled();
  expect(
    screen.getByRole("button", {
      name: messages["microbiology.incoming.place"],
    }),
  ).toBeEnabled();
});
it("moves keyboard focus to the destination search and back to Review when the dialog closes", async () => {
  show();
  const trigger = await screen.findByRole("button", {
    name: messages["microbiology.incoming.review"],
  });
  trigger.focus();
  fireEvent.click(trigger);
  expect(
    screen.getByLabelText(messages["microbiology.incoming.findDestination"]),
  ).toHaveFocus();
  fireEvent.keyDown(screen.getByRole("dialog"), { key: "Escape" });
  await waitFor(() =>
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument(),
  );
  await waitFor(() =>
    expect(
      screen.getByRole("button", {
        name: messages["microbiology.incoming.review"],
      }),
    ).toHaveFocus(),
  );
});
it("turns Place off and says why when the network drops with the dialog open", async () => {
  const onLine = vi.spyOn(window.navigator, "onLine", "get");
  try {
    show();
    fireEvent.click(
      await screen.findByRole("button", {
        name: messages["microbiology.incoming.review"],
      }),
    );
    const dialog = screen.getByRole("dialog");
    const place = within(dialog).getByRole("button", {
      name: messages["microbiology.incoming.place"],
    });
    expect(place).toBeEnabled();
    onLine.mockReturnValue(false);
    act(() => {
      window.dispatchEvent(new Event("offline"));
    });
    expect(place).toBeDisabled();
    expect(
      within(dialog).getByText(
        "You are offline. Changes can't be saved until the connection returns.",
      ),
    ).toBeVisible();
  } finally {
    onLine.mockRestore();
  }
});
it("says the incoming results could not be loaded instead of a placing failure", async () => {
  render(
    <IntlProvider locale="en" messages={messages}>
      <CaseIncomingWorkspace
        detail={{ id: "case", canWrite: true, samples: [] }}
        service={{
          getIncoming: vi.fn().mockRejectedValue(new Error("offline")),
        }}
      />
    </IntlProvider>,
  );
  expect(
    await screen.findByText(messages["microbiology.incoming.loadError"]),
  ).toBeInTheDocument();
  expect(
    screen.queryByText(messages["microbiology.incoming.error"]),
  ).toBeNull();
});
it("says a failed destination search could not be loaded, not that placing failed", async () => {
  const { service } = show();
  service.searchCases = vi.fn().mockRejectedValue(new Error("offline"));
  fireEvent.click(
    await screen.findByRole("button", {
      name: messages["microbiology.incoming.review"],
    }),
  );
  const dialog = screen.getByRole("dialog");
  fireEvent.change(
    within(dialog).getByLabelText(
      messages["microbiology.incoming.findDestination"],
    ),
    { target: { value: "MB-1" } },
  );

  expect(
    await within(dialog).findByText(messages["microbiology.case.loadError"]),
  ).toBeInTheDocument();
  expect(
    within(dialog).queryByText(messages["microbiology.incoming.error"]),
  ).toBeNull();
});
const placeError = messages["microbiology.incoming.error"];
const review = async () => {
  fireEvent.click(
    await screen.findByRole("button", {
      name: messages["microbiology.incoming.review"],
    }),
  );
  return screen.getByRole("dialog");
};
it("shows a refused placement inside the open dialog and clears it on cancel", async () => {
  const { service } = show();
  service.placeIncoming.mockReset().mockRejectedValue({ response: {} });
  const dialog = await review();
  fireEvent.click(
    within(dialog).getByRole("button", {
      name: messages["microbiology.incoming.place"],
    }),
  );
  expect(await within(dialog).findByText(placeError)).toBeInTheDocument();
  expect(screen.getAllByText(placeError)).toHaveLength(1);
  fireEvent.click(
    within(dialog).getByRole("button", { name: messages["common.cancel"] }),
  );
  await waitFor(() =>
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument(),
  );
  expect(screen.queryByText(placeError)).not.toBeInTheDocument();
});
it("shows a refused acknowledged placement inside the reopened dialog and clears it on close", async () => {
  const { service } = show();
  service.placeIncoming
    .mockReset()
    .mockRejectedValueOnce(refusal)
    .mockRejectedValue({ response: {} });
  const dialog = await review();
  fireEvent.click(
    within(dialog).getByRole("button", {
      name: messages["microbiology.incoming.place"],
    }),
  );
  fireEvent.click(
    await screen.findByRole("button", { name: /Acknowledge and save/ }),
  );
  expect(
    await within(screen.getByRole("dialog")).findByText(placeError),
  ).toBeInTheDocument();
  expect(screen.getAllByText(placeError)).toHaveLength(1);
  fireEvent.click(
    within(screen.getByRole("dialog")).getByRole("button", {
      name: messages["button.close"],
    }),
  );
  await waitFor(() =>
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument(),
  );
  expect(screen.queryByText(placeError)).not.toBeInTheDocument();
});
