import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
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
import TestComplianceThresholds from "./TestComplianceThresholds";

const ANSWERS = {
  "/rest/compliance/test-catalog": [
    { id: "580", value: "E. coli", code: "ECOLI", resultType: "numeric" },
  ],
  "/rest/compliance/test-catalog/with-compliance": [],
  "/rest/tests/580/compliance-thresholds": [],
  "/rest/compliance/standards": [
    {
      id: "66",
      name: "National Drinking Water Quality Standard",
      regulationNumber: "NDWQS",
      status: "ACTIVE",
    },
  ],
  "/rest/compliance/standards/active": [
    {
      id: "66",
      name: "National Drinking Water Quality Standard",
      regulationNumber: "NDWQS",
      status: "ACTIVE",
    },
    {
      id: "91",
      name: "Recreational Water Standard",
      regulationNumber: "RWS",
      status: "ACTIVE",
    },
  ],
  "/rest/compliance/standards/66/parameter-groups": [
    { id: "7", name: "Microbiological" },
  ],
};

let testRows = [];

const OLD_LIMIT = {
  id: "700",
  testId: "580",
  parameterCode: "ECOLI",
  thresholdType: "MAXIMUM",
  maxValue: 9,
  group: { id: "3", name: "Chemical" },
};

let addNotification = vi.fn();

const renderEditor = (initialRows = []) => {
  testRows = [...initialRows];
  addNotification = vi.fn();
  getFromOpenElisServer.mockImplementation((url, callback) =>
    callback(
      url === "/rest/tests/580/compliance-thresholds"
        ? [...testRows]
        : (ANSWERS[url] ?? []),
    ),
  );
  return render(
    <IntlProvider locale="en" messages={messages}>
      <NotificationContext.Provider
        value={{ setNotificationVisible: vi.fn(), addNotification }}
      >
        <TestComplianceThresholds embeddedTestId="580" />
      </NotificationContext.Provider>
    </IntlProvider>,
  );
};

const saveHighLimit = async (upper) => {
  fireEvent.click(await screen.findByRole("button", { name: /Add Threshold/ }));
  fireEvent.change(await screen.findByLabelText("Compliance standard"), {
    target: { value: "66" },
  });
  fireEvent.change(await screen.findByLabelText("Parameter group"), {
    target: { value: "7" },
  });
  const highLimit = await waitFor(() => {
    const box = document.getElementById("mlt-ECOLI-MAXIMUM");
    expect(box).not.toBeNull();
    return box;
  });
  fireEvent.click(highLimit);
  fireEvent.change(document.getElementById("mlt-ECOLI-MAXIMUM-upper"), {
    target: { value: upper },
  });
  fireEvent.click(screen.getByRole("button", { name: /Save Limits/ }));
};

const postedTypes = () =>
  postToOpenElisServerJsonResponse.mock.calls.map(
    ([, body]) => JSON.parse(body).thresholdType,
  );

const storeRow = (row) => {
  testRows.push(row);
  return row;
};

const unlinkRowShowing = async (threshold) => {
  const row = (await screen.findAllByRole("row")).find((candidate) =>
    within(candidate).queryByText(threshold, { exact: true }),
  );
  fireEvent.click(within(row).getByRole("button", { name: "Unlink" }));
  const dialog = await screen.findByRole("dialog", {
    name: "Unlink Threshold",
  });
  fireEvent.click(within(dialog).getByRole("button", { name: /Unlink$/ }));
  await waitFor(() =>
    expect(screen.queryByText(threshold, { exact: true })).toBeNull(),
  );
};

const saveHighZeroAndLowNegative = async (initialRows = []) => {
  postToOpenElisServerJsonResponse.mockImplementation((url, body, callback) =>
    callback(
      JSON.parse(body).thresholdType === "MINIMUM" &&
        Number(JSON.parse(body).minValue) < 0
        ? {
            status: 400,
            errors: { minValue: "Minimum value cannot be negative" },
          }
        : storeRow({ ...JSON.parse(body), id: "902" }),
    ),
  );
  postToOpenElisServerJsonResponse.mockClear();
  putToOpenElisServerFullResponse.mockClear();
  deleteFromOpenElisServer.mockClear();
  renderEditor(initialRows);
  fireEvent.click(await screen.findByRole("button", { name: /Add Threshold/ }));
  fireEvent.change(await screen.findByLabelText("Compliance standard"), {
    target: { value: "66" },
  });
  fireEvent.change(await screen.findByLabelText("Parameter group"), {
    target: { value: "7" },
  });
  await waitFor(() =>
    expect(document.getElementById("mlt-ECOLI-MAXIMUM")).not.toBeNull(),
  );
  fireEvent.click(document.getElementById("mlt-ECOLI-MAXIMUM"));
  fireEvent.change(document.getElementById("mlt-ECOLI-MAXIMUM-upper"), {
    target: { value: "0" },
  });
  fireEvent.click(document.getElementById("mlt-ECOLI-MINIMUM"));
  fireEvent.change(document.getElementById("mlt-ECOLI-MINIMUM-lower"), {
    target: { value: "-1" },
  });
  fireEvent.click(screen.getByRole("button", { name: /Save Limits/ }));
  expect(
    await screen.findByText("Minimum value cannot be negative"),
  ).toBeInTheDocument();
  const firstTry = postedTypes().sort();
  postToOpenElisServerJsonResponse.mockClear();
  return firstTry;
};

describe("Compliance tab: a refused threshold row (OGC-1682)", () => {
  it("shows the server's reason for the refused field on the row", async () => {
    postToOpenElisServerJsonResponse.mockImplementation((url, body, callback) =>
      callback({
        status: 400,
        errors: { maxValue: "Maximum value cannot be negative" },
      }),
    );
    renderEditor();

    await saveHighLimit("-1");

    expect(
      await screen.findByText("Maximum value cannot be negative"),
    ).toBeInTheDocument();
    expect(
      screen.queryByText(messages["compliance.threshold.saveError"]),
    ).not.toBeInTheDocument();
  });

  it("after a partial save, Save Limits again sends only the rows that were refused", async () => {
    const firstTry = await saveHighZeroAndLowNegative();

    fireEvent.change(document.getElementById("mlt-ECOLI-MINIMUM-lower"), {
      target: { value: "0" },
    });
    fireEvent.click(screen.getByRole("button", { name: /Save Limits/ }));
    await waitFor(() =>
      expect(postToOpenElisServerJsonResponse).toHaveBeenCalled(),
    );

    expect(firstTry).toEqual(["MAXIMUM", "MINIMUM"]);
    expect(postedTypes()).toEqual(["MINIMUM"]);
    expect(putToOpenElisServerFullResponse).not.toHaveBeenCalled();
    expect(deleteFromOpenElisServer).not.toHaveBeenCalled();
  });

  it("after a partial save, a stored row whose value was changed is updated", async () => {
    putToOpenElisServerFullResponse.mockImplementation((url, body, callback) =>
      callback({
        ok: true,
        status: 200,
        json: () => Promise.resolve({ ...JSON.parse(body) }),
      }),
    );
    await saveHighZeroAndLowNegative();

    fireEvent.change(document.getElementById("mlt-ECOLI-MAXIMUM-upper"), {
      target: { value: "5" },
    });
    fireEvent.change(document.getElementById("mlt-ECOLI-MINIMUM-lower"), {
      target: { value: "0" },
    });
    fireEvent.click(screen.getByRole("button", { name: /Save Limits/ }));
    await waitFor(() =>
      expect(putToOpenElisServerFullResponse).toHaveBeenCalledTimes(1),
    );

    const [url, body] = putToOpenElisServerFullResponse.mock.calls[0];
    expect(url).toBe("/rest/compliance/thresholds/902");
    expect(JSON.parse(body)).toMatchObject({
      id: "902",
      thresholdType: "MAXIMUM",
      maxValue: "5",
    });
    expect(postedTypes()).toEqual(["MINIMUM"]);
  });

  it("after a partial save, a stored row that was unticked is removed", async () => {
    deleteFromOpenElisServer.mockImplementation((url, callback) =>
      callback(204),
    );
    await saveHighZeroAndLowNegative();

    fireEvent.click(document.getElementById("mlt-ECOLI-MAXIMUM"));
    fireEvent.change(document.getElementById("mlt-ECOLI-MINIMUM-lower"), {
      target: { value: "0" },
    });
    fireEvent.click(screen.getByRole("button", { name: /Save Limits/ }));
    await waitFor(() =>
      expect(deleteFromOpenElisServer).toHaveBeenCalledTimes(1),
    );

    expect(deleteFromOpenElisServer.mock.calls[0][0]).toBe(
      "/rest/compliance/thresholds/902",
    );
    expect(postedTypes()).toEqual(["MINIMUM"]);
    expect(putToOpenElisServerFullResponse).not.toHaveBeenCalled();
  });

  it("after a partial save, a stored row unlinked below the form is posted again", async () => {
    deleteFromOpenElisServer.mockImplementation((url, callback) => {
      testRows = testRows.filter((row) => !url.endsWith(`/${row.id}`));
      callback(204);
    });
    await saveHighZeroAndLowNegative([OLD_LIMIT]);
    await unlinkRowShowing("≤ 9");
    await unlinkRowShowing("≤ 0");

    fireEvent.change(document.getElementById("mlt-ECOLI-MINIMUM-lower"), {
      target: { value: "0" },
    });
    fireEvent.click(screen.getByRole("button", { name: /Save Limits/ }));
    await waitFor(() =>
      expect(postToOpenElisServerJsonResponse).toHaveBeenCalledTimes(2),
    );

    expect(postedTypes().sort()).toEqual(["MAXIMUM", "MINIMUM"]);
    expect(putToOpenElisServerFullResponse).not.toHaveBeenCalled();
  });

  it("after a partial save, the table lists the row that was stored", async () => {
    await saveHighZeroAndLowNegative();

    expect(await screen.findByText("≤ 0", { exact: true })).toBeInTheDocument();
  });

  it("sends a high limit of 0 as 0", async () => {
    postToOpenElisServerJsonResponse.mockImplementation((url, body, callback) =>
      callback({ id: "901" }),
    );
    renderEditor();

    await saveHighLimit("0");

    await waitFor(() =>
      expect(postToOpenElisServerJsonResponse).toHaveBeenCalled(),
    );
    const payload = JSON.parse(
      postToOpenElisServerJsonResponse.mock.calls.at(-1)[1],
    );
    expect(payload.thresholdType).toBe("MAXIMUM");
    expect(Number(payload.maxValue)).toBe(0);
    expect(payload.maxValue).not.toBeNull();
  });
});

describe("Compliance tab: choosing the standard (OGC-1682)", () => {
  it("offers every active standard, not only those on the first page of the standards list", async () => {
    renderEditor();
    fireEvent.click(
      await screen.findByRole("button", { name: /Add Threshold/ }),
    );
    const picker = await screen.findByLabelText("Compliance standard");

    expect(
      await within(picker).findByRole("option", {
        name: /Recreational Water Standard/,
      }),
    ).toBeInTheDocument();
    expect(
      within(picker).getByRole("option", {
        name: /National Drinking Water Quality Standard/,
      }),
    ).toBeInTheDocument();
  });
});

describe("Compliance tab: unlinking a threshold (OGC-1682)", () => {
  it("says the threshold was unlinked when the server removed it", async () => {
    deleteFromOpenElisServer.mockImplementation((url, callback) => {
      testRows = testRows.filter((row) => !url.endsWith(`/${row.id}`));
      callback(204);
    });
    renderEditor([OLD_LIMIT]);

    await unlinkRowShowing("≤ 9");

    await waitFor(() =>
      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({ kind: "success" }),
      ),
    );
    expect(addNotification).not.toHaveBeenCalledWith(
      expect.objectContaining({ kind: "error" }),
    );
  });

  it("says in its dialog that unlinking deletes the threshold", async () => {
    renderEditor([OLD_LIMIT]);
    const row = (await screen.findAllByRole("row")).find((candidate) =>
      within(candidate).queryByText("≤ 9", { exact: true }),
    );
    fireEvent.click(within(row).getByRole("button", { name: "Unlink" }));
    const dialog = await screen.findByRole("dialog", {
      name: "Unlink Threshold",
    });

    expect(dialog).toHaveTextContent(
      messages["compliance.testEditor.unlinkConfirm"].replace(
        "{test}",
        "E. coli",
      ),
    );
    expect(dialog).not.toHaveTextContent("stays on the standard");
  });

  it("says the threshold could not be unlinked when the server refused", async () => {
    deleteFromOpenElisServer.mockImplementation((url, callback) =>
      callback(409),
    );
    renderEditor([OLD_LIMIT]);
    const row = (await screen.findAllByRole("row")).find((candidate) =>
      within(candidate).queryByText("≤ 9", { exact: true }),
    );
    fireEvent.click(within(row).getByRole("button", { name: "Unlink" }));
    fireEvent.click(
      within(
        await screen.findByRole("dialog", { name: "Unlink Threshold" }),
      ).getByRole("button", { name: /Unlink$/ }),
    );

    await waitFor(() =>
      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({ kind: "error" }),
      ),
    );
  });
});
