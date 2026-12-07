import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { Accordion } from "@carbon/react";
import { describe, expect, it, vi } from "vitest";
import messages from "../../../languages/en.json";
import {
  deleteFromOpenElisServer,
  getFromOpenElisServer,
  postToOpenElisServerJsonResponse,
  putToOpenElisServerFullResponse,
} from "../../utils/Utils";

vi.mock("../../utils/Utils", async () => {
  const actual = await vi.importActual("../../utils/Utils");
  return {
    ...actual,
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServerJsonResponse: vi.fn(),
    putToOpenElisServerFullResponse: vi.fn(),
    deleteFromOpenElisServer: vi.fn(),
  };
});

import { NotificationContext } from "../../layout/Layout";
import ParameterGroupAccordionItem from "./ParameterGroupAccordionItem";

const HIGH_LIMIT = {
  id: "1",
  testId: "580",
  parameterCode: "ECOLI",
  displayName: "E. coli",
  thresholdType: "MAXIMUM",
  maxValue: 0,
  units: "MPN/100 mL",
};

const LEAD = {
  id: "581",
  value: "Lead",
  code: "PB",
  resultType: "numeric",
  sampleTypes: [],
};

let serverRows = [];

const acceptRowsOfNoNegativeMaximum = () => {
  let nextId = 905;
  postToOpenElisServerJsonResponse.mockImplementation((url, body, callback) => {
    const sent = JSON.parse(body);
    if (Number(sent.maxValue) < 0) {
      callback({
        status: 400,
        errors: { maxValue: "Maximum value cannot be negative" },
      });
      return;
    }
    const row = {
      ...sent,
      id: String(nextId++),
      testId: sent.test.id,
      parameterCode: sent.parameterCode,
    };
    serverRows.push(row);
    callback(row);
  });
  deleteFromOpenElisServer.mockImplementation((url, callback) => {
    serverRows = serverRows.filter((row) => !url.endsWith(`/${row.id}`));
    callback(204);
  });
};

const linkLeadWithRefusedHighLimit = async () => {
  fireEvent.click(
    await screen.findByRole("button", { name: /Link Test to Group/ }),
  );
  fireEvent.change(await screen.findByLabelText("Search test catalog"), {
    target: { value: "Lead" },
  });
  fireEvent.click(await screen.findByRole("button", { name: /Lead/ }));
  await waitFor(() =>
    expect(document.getElementById("mlt-PB-MAXIMUM")).not.toBeNull(),
  );
  fireEvent.click(document.getElementById("mlt-PB-MAXIMUM"));
  fireEvent.change(document.getElementById("mlt-PB-MAXIMUM-upper"), {
    target: { value: "-0.5" },
  });
  fireEvent.click(document.getElementById("mlt-PB-RANGE"));
  fireEvent.change(document.getElementById("mlt-PB-RANGE-lower"), {
    target: { value: "0" },
  });
  fireEvent.change(document.getElementById("mlt-PB-RANGE-upper"), {
    target: { value: "1" },
  });
  fireEvent.click(screen.getByRole("button", { name: /Save Limits/ }));
  expect(
    await screen.findByText("Maximum value cannot be negative"),
  ).toBeInTheDocument();
};

const sentTypes = () =>
  postToOpenElisServerJsonResponse.mock.calls.map(
    ([, body]) => JSON.parse(body).thresholdType,
  );

let addNotification = vi.fn();

const renderGroup = () => {
  serverRows = [];
  addNotification = vi.fn();
  getFromOpenElisServer.mockImplementation((url, callback) =>
    callback(
      url.startsWith("/rest/compliance/thresholds")
        ? [HIGH_LIMIT, ...serverRows]
        : url === "/rest/compliance/test-catalog"
          ? [LEAD]
          : [],
    ),
  );
  return render(
    <IntlProvider locale="en" messages={messages}>
      <NotificationContext.Provider
        value={{ setNotificationVisible: vi.fn(), addNotification }}
      >
        <Accordion>
          <ParameterGroupAccordionItem
            standardId="66"
            group={{ id: "7", name: "Microbiological" }}
            standardSampleTypes={[]}
            onDelete={vi.fn()}
            onEdit={vi.fn()}
            onMoveUp={vi.fn()}
            onMoveDown={vi.fn()}
            canMoveUp={false}
            canMoveDown={false}
          />
        </Accordion>
      </NotificationContext.Provider>
    </IntlProvider>,
  );
};

describe("Parameter group: editing a linked test's limits (OGC-1682)", () => {
  it("keeps the form and the typed value, and shows the server's reason, when the update is refused", async () => {
    putToOpenElisServerFullResponse.mockImplementation((url, body, callback) =>
      callback({
        ok: false,
        status: 400,
        json: () =>
          Promise.resolve({
            status: 400,
            errors: { maxValue: "Maximum value cannot be negative" },
          }),
      }),
    );
    renderGroup();
    fireEvent.click(screen.getByRole("button", { name: /Microbiological/ }));
    fireEvent.click(await screen.findByRole("button", { name: "Edit limits" }));
    const upper = await waitFor(() => {
      const input = document.getElementById("mlt-ECOLI-MAXIMUM-upper");
      expect(input).not.toBeNull();
      return input;
    });
    fireEvent.change(upper, { target: { value: "-2" } });

    fireEvent.click(screen.getByRole("button", { name: /Save Limits/ }));

    expect(
      await screen.findByText("Maximum value cannot be negative"),
    ).toBeInTheDocument();
    expect(document.getElementById("mlt-ECOLI-MAXIMUM-upper")).toHaveValue(
      "-2",
    );
  });
});

describe("Parameter group: linking a test (OGC-1682)", () => {
  it("shows the server's reason on a refused row, and a second Save sends only that row", async () => {
    acceptRowsOfNoNegativeMaximum();
    postToOpenElisServerJsonResponse.mockClear();
    putToOpenElisServerFullResponse.mockClear();
    renderGroup();
    fireEvent.click(screen.getByRole("button", { name: /Microbiological/ }));
    await linkLeadWithRefusedHighLimit();
    expect(
      screen.queryByText(messages["compliance.threshold.saveError"]),
    ).not.toBeInTheDocument();
    postToOpenElisServerJsonResponse.mockClear();

    fireEvent.change(document.getElementById("mlt-PB-MAXIMUM-upper"), {
      target: { value: "0" },
    });
    fireEvent.click(screen.getByRole("button", { name: /Save Limits/ }));
    await waitFor(() =>
      expect(postToOpenElisServerJsonResponse).toHaveBeenCalled(),
    );

    expect(sentTypes()).toEqual(["MAXIMUM"]);
    expect(putToOpenElisServerFullResponse).not.toHaveBeenCalled();
    await waitFor(() =>
      expect(screen.queryByRole("button", { name: /Save Limits/ })).toBeNull(),
    );
  });

  it("links a test again from scratch after it was removed from the group while the form stayed open", async () => {
    acceptRowsOfNoNegativeMaximum();
    postToOpenElisServerJsonResponse.mockClear();
    putToOpenElisServerFullResponse.mockClear();
    renderGroup();
    fireEvent.click(screen.getByRole("button", { name: /Microbiological/ }));
    await linkLeadWithRefusedHighLimit();
    fireEvent.click(screen.getAllByRole("button", { name: "Cancel" })[0]);
    const leadRow = (await screen.findAllByRole("row")).find((row) =>
      within(row).queryByText("Lead", { exact: true }),
    );
    fireEvent.click(
      within(leadRow).getByRole("button", { name: "Remove from group" }),
    );
    const removeDialog = await screen.findByRole("dialog", {
      name: "Remove Test from Group",
    });
    fireEvent.click(
      within(removeDialog).getByRole("button", { name: /Remove$/ }),
    );
    await waitFor(() => expect(serverRows).toEqual([]));
    postToOpenElisServerJsonResponse.mockClear();

    fireEvent.change(await screen.findByLabelText("Search test catalog"), {
      target: { value: "Lead" },
    });
    fireEvent.click(await screen.findByRole("button", { name: /Lead/ }));
    await waitFor(() =>
      expect(document.getElementById("mlt-PB-RANGE")).not.toBeNull(),
    );
    fireEvent.click(document.getElementById("mlt-PB-RANGE"));
    fireEvent.change(document.getElementById("mlt-PB-RANGE-lower"), {
      target: { value: "0" },
    });
    fireEvent.change(document.getElementById("mlt-PB-RANGE-upper"), {
      target: { value: "1" },
    });
    fireEvent.click(screen.getByRole("button", { name: /Save Limits/ }));
    await waitFor(() =>
      expect(screen.queryByRole("button", { name: /Save Limits/ })).toBeNull(),
    );

    expect(sentTypes()).toEqual(["RANGE"]);
    expect(putToOpenElisServerFullResponse).not.toHaveBeenCalled();
  });
});

describe("Parameter group: removing a test (OGC-1682)", () => {
  it("says the test was removed when the server deleted its thresholds", async () => {
    acceptRowsOfNoNegativeMaximum();
    renderGroup();
    fireEvent.click(screen.getByRole("button", { name: /Microbiological/ }));
    const row = (await screen.findAllByRole("row")).find((candidate) =>
      within(candidate).queryByText("E. coli", { exact: true }),
    );
    fireEvent.click(
      within(row).getByRole("button", { name: "Remove from group" }),
    );
    fireEvent.click(
      within(
        await screen.findByRole("dialog", { name: "Remove Test from Group" }),
      ).getByRole("button", { name: /Remove$/ }),
    );

    await waitFor(() =>
      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({ kind: "success" }),
      ),
    );
    expect(addNotification).not.toHaveBeenCalledWith(
      expect.objectContaining({ kind: "error" }),
    );
  });
});

describe("Parameter group: deleting a group (OGC-1682)", () => {
  it("says a group with linked tests must be emptied first, and does not delete it", async () => {
    const onDelete = vi.fn();
    getFromOpenElisServer.mockImplementation((url, callback) =>
      callback(
        url.startsWith("/rest/compliance/thresholds") ? [HIGH_LIMIT] : [],
      ),
    );
    render(
      <IntlProvider locale="en" messages={messages}>
        <NotificationContext.Provider
          value={{ setNotificationVisible: vi.fn(), addNotification: vi.fn() }}
        >
          <Accordion>
            <ParameterGroupAccordionItem
              standardId="66"
              group={{ id: "7", name: "Microbiological" }}
              standardSampleTypes={[]}
              onDelete={onDelete}
              onEdit={vi.fn()}
              onMoveUp={vi.fn()}
              onMoveDown={vi.fn()}
              canMoveUp={false}
              canMoveDown={false}
            />
          </Accordion>
        </NotificationContext.Provider>
      </IntlProvider>,
    );
    fireEvent.click(screen.getByRole("button", { name: /Microbiological/ }));
    await screen.findByText("E. coli", { exact: true });
    fireEvent.click(
      screen
        .getAllByRole("button", { name: /Delete$/ })
        .find((button) => !button.closest('[role="dialog"]')),
    );
    const dialog = await screen.findByRole("dialog", {
      name: "Delete Parameter Group",
    });

    expect(dialog).toHaveTextContent(
      "1 test is still linked to this group. Remove it from the group before deleting the group.",
    );
    expect(dialog).not.toHaveTextContent("will be removed");
    const confirm = within(dialog).getByRole("button", { name: /Delete$/ });
    expect(confirm).toBeDisabled();
    fireEvent.click(confirm);
    expect(onDelete).not.toHaveBeenCalled();
  });
});
