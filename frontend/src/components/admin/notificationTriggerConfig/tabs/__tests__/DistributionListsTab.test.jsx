import React from "react";
import { vi } from "vitest";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import messages from "../../../../../languages/en.json";
import DistributionListsTab from "../DistributionListsTab";

const LISTS = [
  {
    id: "L1",
    version: "100",
    name: "Duty officers",
    description: "District surveillance",
    mayReceiveIdentifiers: true,
    active: true,
    activeMemberCount: 2,
    usedBy: [
      {
        ruleId: "r1",
        ruleName: "Positive",
        testId: "5",
        testName: "SARS-CoV-2 PCR",
      },
      { ruleId: "r2", ruleName: "Critical", testId: "6", testName: "HIV VL" },
    ],
  },
  {
    id: "L2",
    version: "200",
    name: "Clinicians",
    description: "",
    mayReceiveIdentifiers: false,
    active: true,
    activeMemberCount: 1,
    usedBy: [],
  },
  {
    id: "L3",
    version: "300",
    name: "Old team",
    description: "Retired in 2025",
    mayReceiveIdentifiers: false,
    active: false,
    activeMemberCount: 0,
    usedBy: [],
  },
];

const DETAIL = {
  ...LISTS[0],
  members: [
    {
      id: "M1",
      version: "11",
      name: "Ann Officer",
      email: "ann@example.org",
      phone: null,
      active: true,
    },
    {
      id: "M2",
      version: "12",
      name: "Ben Officer",
      email: null,
      phone: "+256700111222",
      active: true,
    },
    {
      id: "M3",
      version: "13",
      name: "Cara Former",
      email: "cara@example.org",
      phone: null,
      active: false,
    },
  ],
};

let served = LISTS;
let detail = DETAIL;
const calls = [];
const answers = [];
const addNotification = vi.fn();

const respond = (status, body) => ({
  status,
  json: () =>
    body === undefined
      ? Promise.reject(new Error("no body"))
      : Promise.resolve(body),
});

vi.mock("../../../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn((url, callback) => {
    calls.push(`GET ${url}`);
    if (url === "/rest/notification/distribution-lists") {
      callback(served);
    } else if (url.startsWith("/rest/notification/distribution-lists/")) {
      callback(detail);
    } else {
      callback(undefined);
    }
  }),
  postToOpenElisServerFullResponse: vi.fn((url, body, callback) => {
    calls.push(`POST ${url} ${body}`);
    callback(answers.length ? answers.shift() : respond(201, {}));
  }),
  putToOpenElisServerFullResponse: vi.fn((url, body, callback) => {
    calls.push(`PUT ${url} ${body}`);
    callback(answers.length ? answers.shift() : respond(200, {}));
  }),
}));

vi.mock("../../../../layout/Layout", () => ({
  NotificationContext: React.createContext({
    notificationVisible: false,
    setNotificationVisible: () => {},
    addNotification: (notice) => addNotification(notice),
  }),
}));

vi.mock("../../../../common/CustomNotification", () => ({
  AlertDialog: () => null,
  NotificationKinds: { success: "success", error: "error" },
}));

const wrap = () =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <DistributionListsTab />
    </IntlProvider>,
  );

const sent = (prefix) => {
  const call = calls.find((c) => c.startsWith(prefix));
  return call ? JSON.parse(call.slice(call.indexOf("{"))) : null;
};

const expand = (name) =>
  fireEvent.click(
    screen.getByRole("button", {
      name: messages["admin.notifications.lists.expandRow"].replace(
        "{name}",
        name,
      ),
    }),
  );

describe("DistributionListsTab", () => {
  beforeEach(() => {
    served = LISTS;
    detail = DETAIL;
    calls.length = 0;
    answers.length = 0;
    addNotification.mockClear();
  });

  it("shows the active lists with members, identifiers, the rules that use them and their state", async () => {
    wrap();

    const row = await screen.findByTestId("list-row-L1");
    expect(row).toHaveTextContent("Duty officers");
    expect(row).toHaveTextContent("District surveillance");
    expect(row).toHaveTextContent("2 members");
    expect(row).toHaveTextContent("Yes");
    expect(row).toHaveTextContent(
      "Positive (SARS-CoV-2 PCR); Critical (HIV VL)",
    );
    expect(within(row).getByText("Active")).toBeInTheDocument();
    expect(screen.getByTestId("list-row-L2")).toHaveTextContent("1 member");
    expect(screen.getByTestId("list-row-L2")).toHaveTextContent(
      messages["admin.notifications.lists.usedBy.none"],
    );
    expect(screen.queryByTestId("list-row-L3")).toBeNull();
  });

  it("filters by status and by text in the name or description, and clears the filters", async () => {
    wrap();
    await screen.findByTestId("list-row-L1");

    fireEvent.change(screen.getByLabelText(messages["common.status"]), {
      target: { value: "inactive" },
    });
    expect(screen.getByTestId("list-row-L3")).toBeInTheDocument();
    expect(screen.queryByTestId("list-row-L1")).toBeNull();

    fireEvent.change(screen.getByLabelText(messages["common.status"]), {
      target: { value: "all" },
    });
    fireEvent.change(screen.getByRole("searchbox"), {
      target: { value: "surveillance" },
    });
    expect(screen.getByTestId("list-row-L1")).toBeInTheDocument();
    expect(screen.queryByTestId("list-row-L2")).toBeNull();

    fireEvent.change(screen.getByRole("searchbox"), {
      target: { value: "nobody" },
    });
    expect(screen.getByTestId("lists-no-match")).toHaveTextContent(
      'No lists match "nobody".',
    );
    fireEvent.click(
      screen.getByRole("button", {
        name: messages["admin.notifications.lists.clearFilters"],
      }),
    );
    expect(screen.getByTestId("list-row-L1")).toBeInTheDocument();
    expect(screen.getByTestId("list-row-L3")).toBeInTheDocument();
  });

  it("explains an empty page and offers Add list", async () => {
    served = [];
    wrap();

    expect(await screen.findByTestId("lists-empty")).toHaveTextContent(
      messages["admin.notifications.lists.empty"],
    );
    expect(
      screen.getByRole("button", {
        name: messages["admin.notifications.lists.add"],
      }),
    ).toBeInTheDocument();
  });

  it("names a failed load and retries it", async () => {
    served = undefined;
    wrap();

    expect(await screen.findByTestId("lists-load-failed")).toHaveTextContent(
      messages["admin.notifications.lists.loadFailed"],
    );
    served = LISTS;
    fireEvent.click(
      screen.getByRole("button", { name: messages["common.retry"] }),
    );
    expect(await screen.findByTestId("list-row-L1")).toBeInTheDocument();
    expect(
      calls.filter((c) => c === "GET /rest/notification/distribution-lists"),
    ).toHaveLength(2);
  });

  it("adds a list only with a name, sending what was typed with identifiers off by default", async () => {
    wrap();
    await screen.findByTestId("list-row-L1");
    fireEvent.click(
      screen.getByRole("button", {
        name: messages["admin.notifications.lists.add"],
      }),
    );
    fireEvent.click(
      screen.getByRole("button", { name: messages["label.button.save"] }),
    );

    expect(
      await screen.findByText(
        messages["admin.notifications.lists.nameRequired"],
      ),
    ).toBeInTheDocument();
    expect(sent("POST")).toBeNull();

    fireEvent.change(screen.getByLabelText(messages["common.name"]), {
      target: { value: "  Contact tracers " },
    });
    fireEvent.change(screen.getByLabelText(messages["common.description"]), {
      target: { value: "Province team" },
    });
    fireEvent.click(
      screen.getByRole("button", { name: messages["label.button.save"] }),
    );

    await waitFor(() =>
      expect(sent("POST /rest/notification/distribution-lists")).toEqual({
        name: "Contact tracers",
        description: "Province team",
        mayReceiveIdentifiers: false,
      }),
    );
    await waitFor(() =>
      expect(addNotification).toHaveBeenCalledWith(
        expect.objectContaining({
          kind: "success",
          message: messages["admin.notifications.lists.saved"],
        }),
      ),
    );
  });

  it("shows the server's refusal of a name another list has on the name field", async () => {
    answers.push(
      respond(409, {
        conflict: "nameTaken",
        field: "name",
        messageKey: "admin.notifications.lists.nameTaken",
        messageArgs: { name: "Duty Officers" },
      }),
    );
    wrap();
    await screen.findByTestId("list-row-L1");
    fireEvent.click(
      screen.getByRole("button", {
        name: messages["admin.notifications.lists.add"],
      }),
    );
    fireEvent.change(screen.getByLabelText(messages["common.name"]), {
      target: { value: "Duty Officers" },
    });
    fireEvent.click(
      screen.getByRole("button", { name: messages["label.button.save"] }),
    );

    expect(
      await screen.findByText('A list named "Duty Officers" already exists.'),
    ).toBeInTheDocument();
    expect(addNotification).not.toHaveBeenCalled();
  });

  it("reloads the lists after a refused stale list edit without saying it was saved", async () => {
    answers.push(respond(409, { conflict: "stale" }));
    wrap();
    await screen.findByTestId("list-row-L1");
    expand("Duty officers");
    const panel = await screen.findByTestId("list-members-L1");
    fireEvent.click(
      within(panel).getByRole("button", {
        name: messages["admin.notifications.lists.edit"],
      }),
    );
    fireEvent.change(screen.getByLabelText(messages["common.description"]), {
      target: { value: "My stale edit" },
    });
    fireEvent.click(
      screen.getByRole("button", { name: messages["label.button.save"] }),
    );
    const notice = await screen.findByTestId("list-stale-save");
    const listLoads = () =>
      calls.filter((c) => c === "GET /rest/notification/distribution-lists")
        .length;
    const loadsBefore = listLoads();

    fireEvent.click(
      within(notice).getByRole("button", {
        name: messages["label.results.refresh"],
      }),
    );

    await waitFor(() => expect(listLoads()).toBe(loadsBefore + 1));
    expect(screen.queryByTestId("list-stale-save")).toBeNull();
    expect(addNotification).not.toHaveBeenCalled();
  });

  it("reloads the members after a refused stale member edit without saying it was saved", async () => {
    answers.push(respond(409, { conflict: "stale" }));
    wrap();
    await screen.findByTestId("list-row-L1");
    expand("Duty officers");
    const panel = await screen.findByTestId("list-members-L1");
    const row = await within(panel).findByTestId("member-row-M2");
    fireEvent.click(
      within(row).getByRole("button", { name: messages["common.edit"] }),
    );
    fireEvent.change(
      screen.getByLabelText(messages["admin.notifications.lists.member.phone"]),
      { target: { value: "+256700999888" } },
    );
    fireEvent.click(
      screen.getByRole("button", { name: messages["label.button.save"] }),
    );
    const notice = await screen.findByTestId("member-stale-save");
    const memberLoads = () =>
      calls.filter((c) => c === "GET /rest/notification/distribution-lists/L1")
        .length;
    const loadsBefore = memberLoads();

    fireEvent.click(
      within(notice).getByRole("button", {
        name: messages["label.results.refresh"],
      }),
    );

    await waitFor(() => expect(memberLoads()).toBe(loadsBefore + 1));
    expect(screen.queryByTestId("member-stale-save")).toBeNull();
    expect(addNotification).not.toHaveBeenCalled();
  });

  it("asks before deactivating a list that rules use, naming how many", async () => {
    wrap();
    await screen.findByTestId("list-row-L1");
    expand("Duty officers");
    const panel = await screen.findByTestId("list-members-L1");

    fireEvent.click(
      within(panel).getByRole("button", {
        name: new RegExp(
          `${messages["admin.notifications.lists.deactivate"]}$`,
        ),
      }),
    );
    const dialog = await screen.findByRole("dialog", {
      name: messages["admin.notifications.lists.deactivate"],
    });
    expect(dialog).toHaveTextContent(
      "2 alert rules use this list. A deactivated list receives no alerts. Deactivate it?",
    );
    expect(sent("PUT")).toBeNull();

    fireEvent.click(
      within(dialog).getByRole("button", {
        name: new RegExp(
          `${messages["admin.notifications.lists.deactivate"]}$`,
        ),
      }),
    );
    await waitFor(() =>
      expect(sent("PUT /rest/notification/distribution-lists/L1")).toEqual({
        version: "100",
        name: "Duty officers",
        description: "District surveillance",
        mayReceiveIdentifiers: true,
        active: false,
      }),
    );
  });

  it("deactivates a list no rule uses without asking", async () => {
    detail = { ...LISTS[1], members: [] };
    wrap();
    await screen.findByTestId("list-row-L2");
    expand("Clinicians");
    const panel = await screen.findByTestId("list-members-L2");

    fireEvent.click(
      within(panel).getByRole("button", {
        name: new RegExp(
          `${messages["admin.notifications.lists.deactivate"]}$`,
        ),
      }),
    );

    await waitFor(() =>
      expect(sent("PUT /rest/notification/distribution-lists/L2")).toEqual(
        expect.objectContaining({ version: "200", active: false }),
      ),
    );
    expect(
      screen.queryByRole("dialog", {
        name: messages["admin.notifications.lists.deactivate"],
      }),
    ).toBeNull();
    expect(within(panel).getByTestId("members-none")).toHaveTextContent(
      messages["admin.notifications.lists.member.none"],
    );
  });

  it("hides inactive members until asked and deactivates a member with its version", async () => {
    wrap();
    await screen.findByTestId("list-row-L1");
    expand("Duty officers");
    const panel = await screen.findByTestId("list-members-L1");

    await within(panel).findByTestId("member-row-M1");
    expect(within(panel).queryByTestId("member-row-M3")).toBeNull();
    fireEvent.click(
      within(panel).getByText(
        messages["admin.notifications.lists.member.showInactive"],
      ),
    );
    expect(within(panel).getByTestId("member-row-M3")).toHaveTextContent(
      "Inactive",
    );

    fireEvent.click(
      within(within(panel).getByTestId("member-row-M2")).getByRole("button", {
        name: messages["common.deactivate"],
      }),
    );
    await waitFor(() =>
      expect(
        sent("PUT /rest/notification/distribution-lists/L1/members/M2"),
      ).toEqual({
        version: "12",
        name: "Ben Officer",
        email: "",
        phone: "+256700111222",
        active: false,
      }),
    );
  });

  it("says when every member of a list is inactive", async () => {
    detail = {
      ...DETAIL,
      members: DETAIL.members.map((m) => ({ ...m, active: false })),
    };
    wrap();
    await screen.findByTestId("list-row-L1");
    expand("Duty officers");

    expect(await screen.findByTestId("members-all-inactive")).toHaveTextContent(
      messages["admin.notifications.lists.member.allInactive"],
    );
  });

  it("adds a member only with a name and an email address or phone number that are well formed", async () => {
    wrap();
    await screen.findByTestId("list-row-L1");
    expand("Duty officers");
    const panel = await screen.findByTestId("list-members-L1");
    fireEvent.click(
      within(panel).getByRole("button", {
        name: messages["admin.notifications.lists.addMember"],
      }),
    );
    const dialog = await screen.findByRole("dialog", {
      name: messages["admin.notifications.lists.addMember"],
    });
    fireEvent.change(within(dialog).getByLabelText(messages["common.name"]), {
      target: { value: "Dan New" },
    });
    fireEvent.click(
      within(dialog).getByRole("button", {
        name: messages["label.button.save"],
      }),
    );
    expect(
      within(dialog).getAllByText(
        messages["admin.notifications.lists.member.needAddress"],
      ),
    ).toHaveLength(2);

    fireEvent.change(within(dialog).getByLabelText(messages["common.email"]), {
      target: { value: "dan-at-example" },
    });
    fireEvent.change(
      within(dialog).getByLabelText(
        messages["admin.notifications.lists.member.phone"],
      ),
      { target: { value: "12345" } },
    );
    fireEvent.click(
      within(dialog).getByRole("button", {
        name: messages["label.button.save"],
      }),
    );
    expect(
      within(dialog).getByText(
        messages["admin.notifications.lists.member.emailInvalid"],
      ),
    ).toBeInTheDocument();
    expect(
      within(dialog).getByText(
        messages["admin.notifications.lists.member.phoneInvalid"],
      ),
    ).toBeInTheDocument();
    expect(sent("POST")).toBeNull();

    fireEvent.change(within(dialog).getByLabelText(messages["common.email"]), {
      target: { value: "dan@example.org" },
    });
    fireEvent.change(
      within(dialog).getByLabelText(
        messages["admin.notifications.lists.member.phone"],
      ),
      { target: { value: "+256 (700) 123-456" } },
    );
    fireEvent.click(
      within(dialog).getByRole("button", {
        name: messages["label.button.save"],
      }),
    );
    await waitFor(() =>
      expect(
        sent("POST /rest/notification/distribution-lists/L1/members"),
      ).toEqual({
        name: "Dan New",
        email: "dan@example.org",
        phone: "+256 (700) 123-456",
      }),
    );
  });
});
