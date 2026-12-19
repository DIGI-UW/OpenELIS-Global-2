import React from "react";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import userEvent from "@testing-library/user-event";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { vi } from "vitest";
import messages from "../../../../languages/en.json";

const orderContext = {
  samples: [],
  setSamples: vi.fn(),
  orderData: {
    referralOrganizations: [
      { id: "9000101", value: "CEDRES" },
      { id: "9000102", value: "Central Reference Lab" },
    ],
    referralReasons: [
      { id: "1", value: "Test not performed here" },
      { id: "2", value: "Confirmation" },
    ],
  },
  loadOrder: vi.fn(),
  labNumber: "DEV0126000000000099",
};

vi.mock("../../OrderContext", () => ({
  useOrderContext: () => orderContext,
}));

vi.mock("../../../utils/Utils", () => ({
  postToOpenElisServerJsonResponse: vi.fn(),
}));

vi.mock("../../../layout/Layout", async () => {
  const { createContext } = await import("react");
  return {
    NotificationContext: createContext({
      addNotification: () => {},
      setNotificationVisible: () => {},
    }),
    ConfigurationContext: createContext({ configurationProperties: {} }),
  };
});

import { NotificationContext } from "../../../layout/Layout";
import { postToOpenElisServerJsonResponse } from "../../../utils/Utils";
import OrderReferOutSection from "./OrderReferOutSection";

const tube = (sampleItemId, overrides = {}) => ({
  sampleItemId,
  sampleTypeId: "2",
  sampleTypeName: "Serum",
  tests: [{ id: "7", name: "Glucose" }],
  ...overrides,
});

const renderSection = (
  notifications = { addNotification: vi.fn(), setNotificationVisible: vi.fn() },
) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <NotificationContext.Provider value={notifications}>
        <OrderReferOutSection />
      </NotificationContext.Provider>
    </IntlProvider>,
  );

const editRowReason = async (reasonId) => {
  await userEvent.click(
    screen.getByRole("button", { name: /Options|Actions/ }),
  );
  await userEvent.click(await screen.findByText("Edit"));
  fireEvent.change(screen.getByLabelText("Reason"), {
    target: { value: reasonId },
  });
  fireEvent.click(screen.getByRole("button", { name: "Save Referral" }));
  await waitFor(() => expect(orderContext.setSamples).toHaveBeenCalled());
  return orderContext.setSamples.mock.calls[0][0];
};

const pickLab = async (name) => {
  const combo = screen.getByRole("combobox", { name: "Reference lab" });
  fireEvent.click(combo);
  const option = await screen.findByText(name);
  fireEvent.click(option);
};

describe("OrderReferOutSection", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    orderContext.samples = [tube("501"), tube("502")];
  });

  test("Save Referral stages the referral on the tube for the step's save instead of saving at once", async () => {
    renderSection();
    fireEvent.click(screen.getAllByRole("button", { name: "Refer Out" })[0]);
    await pickLab("CEDRES");
    fireEvent.change(screen.getByLabelText("Reason"), {
      target: { value: "2" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Save Referral" }));

    await waitFor(() => expect(orderContext.setSamples).toHaveBeenCalled());
    const staged = orderContext.setSamples.mock.calls[0][0];
    expect(staged[0].referralItems[0]).toMatchObject({
      referredInstituteId: "9000101",
      referralReasonId: "2",
      pendingSave: true,
    });
    expect(staged[1].referralItems).toBeUndefined();
    // No order save of its own: the step's Save carries it (FR-E5).
    expect(postToOpenElisServerJsonResponse).not.toHaveBeenCalled();
  });

  test("a staged referral shows as pending save with its laboratory", () => {
    orderContext.samples = [
      tube("501", {
        referralItems: [{ referredInstituteId: "9000101", pendingSave: true }],
      }),
      tube("502"),
    ];
    renderSection();

    const rows = screen.getAllByRole("row");
    const first = rows.find((row) =>
      within(row).queryByText("DEV0126000000000099-1"),
    );
    expect(within(first).getByText("Pending save")).toBeInTheDocument();
    expect(within(first).getByText("CEDRES")).toBeInTheDocument();
    expect(
      within(first).queryByRole("button", { name: "Refer Out" }),
    ).toBeNull();
  });

  test("Refer out all in-house samples stages one referral per tube that has none", async () => {
    orderContext.samples = [
      tube("501", {
        referralItems: [
          {
            referralId: "26",
            referredInstituteId: "9000102",
            referralStatus: "DRAFT",
          },
        ],
      }),
      tube("502"),
      tube("503"),
    ];
    renderSection();
    fireEvent.click(screen.getByTestId("refer-out-all"));
    const bulkForm = screen.getByTestId("refer-out-bulk-form");
    const combo = within(bulkForm).getByRole("combobox", {
      name: "Reference lab",
    });
    fireEvent.click(combo);
    fireEvent.click(await screen.findByText("CEDRES"));
    fireEvent.click(
      within(bulkForm).getByRole("button", { name: "Save Referral" }),
    );

    await waitFor(() => expect(orderContext.setSamples).toHaveBeenCalled());
    const staged = orderContext.setSamples.mock.calls[0][0];
    expect(staged[0].referralItems[0]).toMatchObject({
      referralId: "26",
      referredInstituteId: "9000102",
    });
    expect(staged[0].referralItems[0].pendingSave).toBeUndefined();
    expect(staged[1].referralItems[0]).toMatchObject({
      referredInstituteId: "9000101",
      pendingSave: true,
    });
    expect(staged[2].referralItems[0]).toMatchObject({
      referredInstituteId: "9000101",
      pendingSave: true,
    });
  });

  test("the bulk action is unavailable when every tube is already referred", () => {
    orderContext.samples = [
      tube("501", {
        referralItems: [{ referredInstituteId: "9000101", pendingSave: true }],
      }),
    ];
    renderSection();
    expect(screen.getByTestId("refer-out-all")).toBeDisabled();
  });

  test("keeps rendering when a tube leaves the order, listing only the tubes still on it (OGC-1745)", () => {
    const { rerender } = renderSection();
    orderContext.samples = [tube("501")];

    expect(() =>
      rerender(
        <IntlProvider locale="en" messages={messages}>
          <NotificationContext.Provider
            value={{
              addNotification: vi.fn(),
              setNotificationVisible: vi.fn(),
            }}
          >
            <OrderReferOutSection />
          </NotificationContext.Provider>
        </IntlProvider>,
      ),
    ).not.toThrow();
    expect(screen.getByText("DEV0126000000000099-1")).toBeInTheDocument();
    expect(screen.queryByText("DEV0126000000000099-2")).toBeNull();
  });

  test("names each tube by the order's lab number and its position, not the database id (OGC-1443)", () => {
    renderSection();

    expect(screen.getByText("DEV0126000000000099-1")).toBeInTheDocument();
    expect(screen.getByText("DEV0126000000000099-2")).toBeInTheDocument();
    expect(screen.queryByText("501")).toBeNull();
    expect(
      screen.getByRole("columnheader", { name: /Reference lab/ }),
    ).toBeInTheDocument();
  });

  test("refers the tube on the clicked row when an uncollected tube comes first (OGC-1443)", async () => {
    orderContext.samples = [
      { sampleTypeId: "2", sampleTypeName: "Serum", tests: [] },
      tube("502"),
      tube("503"),
    ];
    renderSection();

    const row = screen
      .getAllByRole("row")
      .find((r) => within(r).queryByText("DEV0126000000000099-3"));
    fireEvent.click(within(row).getByRole("button", { name: "Refer Out" }));
    await pickLab("CEDRES");
    fireEvent.change(screen.getByLabelText("Reason"), {
      target: { value: "2" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Save Referral" }));

    await waitFor(() => expect(orderContext.setSamples).toHaveBeenCalled());
    const staged = orderContext.setSamples.mock.calls[0][0];
    expect(staged[2].referralItems[0]).toMatchObject({
      referredInstituteId: "9000101",
      pendingSave: true,
    });
    expect(staged[0].referralItems).toBeUndefined();
    expect(staged[1].referralItems).toBeUndefined();
  });

  test("dispatches a saved referral that has no handoff time; the server records now", async () => {
    orderContext.samples = [
      tube("501", {
        referralItems: [
          {
            referralId: "41",
            referredInstituteId: "9000102",
            referralStatus: "DRAFT",
          },
        ],
      }),
    ];
    renderSection();

    await userEvent.click(
      screen.getByRole("button", { name: /Options|Actions/ }),
    );
    await userEvent.click(await screen.findByText("Dispatch"));

    await waitFor(() =>
      expect(postToOpenElisServerJsonResponse).toHaveBeenCalled(),
    );
    const [url, body] = postToOpenElisServerJsonResponse.mock.calls[0];
    expect(url).toBe("/rest/referrals/41/dispatch-subcontract");
    expect(JSON.parse(body).handoffDatetime).toBe("");
  });

  /**
   * A tube referred with several tests holds one referral per test. Dispatch
   * sends each of them, so none is left behind as a draft the row no longer
   * offers to dispatch (OGC-1750).
   */
  test("dispatches every draft referral of a tube referred with several tests", async () => {
    const accepted = (_url, _body, done) =>
      done({ referralStatus: "REQUESTED" });
    postToOpenElisServerJsonResponse
      .mockImplementationOnce(accepted)
      .mockImplementationOnce(accepted);
    orderContext.samples = [
      tube("501", {
        referralItems: [
          { referralId: "41", referredInstituteId: "9000102" },
          { referralId: "42", referredInstituteId: "9000102" },
        ].map((item) => ({ ...item, referralStatus: "DRAFT" })),
      }),
    ];
    renderSection();

    await userEvent.click(
      screen.getByRole("button", { name: /Options|Actions/ }),
    );
    await userEvent.click(await screen.findByText("Dispatch"));

    await waitFor(() => expect(orderContext.loadOrder).toHaveBeenCalled());
    expect(
      postToOpenElisServerJsonResponse.mock.calls.map(([url]) => url),
    ).toEqual([
      "/rest/referrals/41/dispatch-subcontract",
      "/rest/referrals/42/dispatch-subcontract",
    ]);
    expect(orderContext.loadOrder).toHaveBeenCalledTimes(1);
  });

  test("a tube with one referral still a draft reads Draft and dispatches only that one", async () => {
    orderContext.samples = [
      tube("501", {
        referralItems: [
          {
            referralId: "19",
            referredInstituteId: "9000102",
            referralStatus: "REQUESTED",
          },
          {
            referralId: "20",
            referredInstituteId: "9000102",
            referralStatus: "DRAFT",
          },
        ],
      }),
    ];
    renderSection();

    const row = screen
      .getAllByRole("row")
      .find((r) => within(r).queryByText("DEV0126000000000099-1"));
    expect(within(row).getByText("Draft")).toBeInTheDocument();
    await userEvent.click(
      screen.getByRole("button", { name: /Options|Actions/ }),
    );
    await userEvent.click(await screen.findByText("Dispatch"));

    await waitFor(() =>
      expect(postToOpenElisServerJsonResponse).toHaveBeenCalled(),
    );
    expect(
      postToOpenElisServerJsonResponse.mock.calls.map(([url]) => url),
    ).toEqual(["/rest/referrals/20/dispatch-subcontract"]);
  });

  /**
   * The row of a tube holding a dispatched referral and a draft shows the
   * draft, so Edit changes the draft and leaves the dispatched one as it was
   * sent (OGC-1750 review).
   */
  test("Edit on a tube with a dispatched referral and a draft changes only the draft", async () => {
    orderContext.samples = [
      tube("501", {
        referralItems: [
          {
            referralId: "52",
            referredInstituteId: "9000102",
            referralReasonId: "2",
            referralStatus: "REQUESTED",
          },
          {
            referralId: "53",
            referredInstituteId: "9000102",
            referralReasonId: "2",
            referralStatus: "DRAFT",
          },
        ],
      }),
    ];
    renderSection();

    const staged = await editRowReason("1");

    expect(staged[0].referralItems).toHaveLength(2);
    expect(staged[0].referralItems[0]).toEqual(
      orderContext.samples[0].referralItems[0],
    );
    expect(staged[0].referralItems[1]).toMatchObject({
      referralId: "53",
      referralReasonId: "1",
      referralStatus: "DRAFT",
      pendingSave: true,
    });
  });

  test("Edit changes every draft of the tube sent to the row's laboratory, and no other", async () => {
    orderContext.samples = [
      tube("501", {
        referralItems: [
          { referralId: "41", referredInstituteId: "9000102" },
          { referralId: "42", referredInstituteId: "9000102" },
          { referralId: "43", referredInstituteId: "9000101" },
        ].map((item) => ({
          ...item,
          referralReasonId: "2",
          referralStatus: "DRAFT",
        })),
      }),
    ];
    renderSection();

    const staged = await editRowReason("1");

    expect(
      staged[0].referralItems.map((item) => [
        item.referralId,
        item.referralReasonId,
        Boolean(item.pendingSave),
      ]),
    ).toEqual([
      ["41", "1", true],
      ["42", "1", true],
      ["43", "2", false],
    ]);
  });

  test("a tube whose first referral was cancelled shows and edits the one still open", async () => {
    orderContext.samples = [
      tube("501", {
        referralItems: [
          {
            referralId: "65",
            referredInstituteId: "9000101",
            referralReasonId: "2",
            referralStatus: "CANCELLED",
          },
          {
            referralId: "66",
            referredInstituteId: "9000102",
            referralReasonId: "2",
            referralStatus: "REQUESTED",
          },
        ],
      }),
    ];
    renderSection();

    const row = screen
      .getAllByRole("row")
      .find((r) => within(r).queryByText("DEV0126000000000099-1"));
    expect(within(row).getByText("Central Reference Lab")).toBeInTheDocument();
    expect(within(row).getByText("Requested")).toBeInTheDocument();

    const staged = await editRowReason("1");

    expect(staged[0].referralItems[0]).toEqual(
      orderContext.samples[0].referralItems[0],
    );
    expect(staged[0].referralItems[1]).toMatchObject({
      referralId: "66",
      referralReasonId: "1",
      pendingSave: true,
    });
  });

  test("a Dispatch that sends some drafts and is refused for one says how many were sent", async () => {
    postToOpenElisServerJsonResponse
      .mockImplementationOnce((_url, _body, done) =>
        done({ referralStatus: "REQUESTED" }),
      )
      .mockImplementationOnce((_url, _body, done) =>
        done({ error: "The reference laboratory is inactive." }),
      );
    orderContext.samples = [
      tube("501", {
        referralItems: [
          { referralId: "52", referredInstituteId: "9000102" },
          { referralId: "53", referredInstituteId: "9000102" },
        ].map((item) => ({ ...item, referralStatus: "DRAFT" })),
      }),
    ];
    const notifications = {
      addNotification: vi.fn(),
      setNotificationVisible: vi.fn(),
    };
    renderSection(notifications);

    await userEvent.click(
      screen.getByRole("button", { name: /Options|Actions/ }),
    );
    await userEvent.click(await screen.findByText("Dispatch"));

    await waitFor(() => expect(orderContext.loadOrder).toHaveBeenCalled());
    expect(notifications.addNotification).toHaveBeenCalledTimes(1);
    const [notice] = notifications.addNotification.mock.calls[0];
    expect(notice.kind).toBe("error");
    expect(notice.message).toBe(
      "Dispatched 1 of 2 referrals of this sample. Not dispatched: The reference laboratory is inactive.",
    );
  });
});
