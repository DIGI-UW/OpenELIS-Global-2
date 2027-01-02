import React from "react";
import { render, screen, fireEvent, within } from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import GlobalMenuManagement from "./GlobalMenuManagement";
import {
  fetchFromOpenElisServer,
  postToOpenElisServerFullResponse,
} from "../../utils/Utils";
import messages from "../../../languages/en.json";

vi.mock("../../utils/Utils", () => ({
  fetchFromOpenElisServer: vi.fn(),
  postToOpenElisServerFullResponse: vi.fn(),
}));

const editable = {
  menu: {
    elementId: "custom",
    displayKey: "banner.menu.patient",
    isActive: true,
    actionURL: "/Patient",
    icon: null,
    presentationStyle: null,
  },
  childMenus: [],
};
const configured = {
  menu: {
    elementId: "managed",
    displayKey: "sidenav.label.reports",
    isActive: true,
    actionURL: "/reports/custom-data-export",
    icon: "reports",
    presentationStyle: "section",
  },
  childMenus: [],
};

function mount() {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
    logger: { log: () => {}, warn: () => {}, error: () => {} },
  });
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <IntlProvider locale="en" messages={messages}>
          <GlobalMenuManagement />
        </IntlProvider>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

beforeEach(() => {
  vi.clearAllMocks();
  fetchFromOpenElisServer.mockResolvedValue([editable, configured]);
});

test("persists only edited entries and reloads the returned effective menu", async () => {
  postToOpenElisServerFullResponse.mockImplementation((url, body, done) => {
    const [changed] = JSON.parse(body);
    done({ ok: true, json: async () => [changed, configured] });
  });
  const view = mount();
  fireEvent.click(
    await screen.findByRole("button", { name: "Patient", exact: true }),
  );
  const patient = screen
    .getByRole("button", { name: "Patient", exact: true })
    .closest("li");
  fireEvent.change(within(patient).getByLabelText("Icon"), {
    target: { value: "patient" },
  });
  fireEvent.change(within(patient).getByLabelText("Display as"), {
    target: { value: "section" },
  });
  fireEvent.click(screen.getByRole("button", { name: "Save", exact: true }));
  expect(await screen.findByText("Menu settings saved.")).toBeTruthy();
  expect(postToOpenElisServerFullResponse).toHaveBeenCalledTimes(1);
  const [url, body] = postToOpenElisServerFullResponse.mock.calls[0];
  expect(url).toBe("/rest/admin/menu");
  expect(JSON.parse(body)).toEqual([
    {
      menu: { ...editable.menu, icon: "patient", presentationStyle: "section" },
      childMenus: [],
    },
  ]);
  expect(
    screen.getByRole("button", { name: "Save", exact: true }),
  ).toBeDisabled();
  view.unmount();
  fetchFromOpenElisServer.mockResolvedValue([
    {
      ...editable,
      menu: { ...editable.menu, icon: "patient", presentationStyle: "section" },
    },
    configured,
  ]);
  mount();
  fireEvent.click(
    await screen.findByRole("button", { name: "Patient", exact: true }),
  );
  expect(
    within(
      screen
        .getByRole("button", { name: "Patient", exact: true })
        .closest("li"),
    ).getByLabelText("Icon"),
  ).toHaveValue("patient");
});

test("a menu the configuration file seeded can be edited here, so the edit stays", async () => {
  postToOpenElisServerFullResponse.mockImplementation((url, body, done) => {
    done({ ok: true, json: async () => [editable, JSON.parse(body)[0]] });
  });
  mount();
  fireEvent.click(
    await screen.findByRole("button", { name: "Reports", exact: true }),
  );
  const reports = screen
    .getByRole("button", { name: "Reports", exact: true })
    .closest("li");
  expect(within(reports).getByLabelText("Display as")).toBeEnabled();
  fireEvent.click(within(reports).getByRole("switch"));
  fireEvent.click(screen.getByRole("button", { name: "Save", exact: true }));
  await screen.findByText("Menu settings saved.");
  expect(
    JSON.parse(postToOpenElisServerFullResponse.mock.calls[0][1])[0].menu,
  ).toMatchObject({ elementId: "managed", isActive: false });
});

test("offers the current menu as a configuration file to download", async () => {
  mount();
  const exportLink = await screen.findByTestId("menu-configuration-export");
  expect(exportLink.getAttribute("href")).toMatch(
    /\/rest\/admin\/menu\/configuration$/,
  );
  expect(exportLink.textContent).toBe("Export menu file");
});

test("a failed save retains edits and lets the user retry", async () => {
  postToOpenElisServerFullResponse.mockImplementation((url, body, done) =>
    done({ ok: false }),
  );
  mount();
  fireEvent.click(
    await screen.findByRole("button", { name: "Patient", exact: true }),
  );
  const patient = screen
    .getByRole("button", { name: "Patient", exact: true })
    .closest("li");
  fireEvent.change(within(patient).getByLabelText("Icon"), {
    target: { value: "patient" },
  });
  fireEvent.click(screen.getByRole("button", { name: "Save", exact: true }));
  await screen.findByText("Save failed");
  expect(within(patient).getByLabelText("Icon")).toHaveValue("patient");
  await waitFor(() =>
    expect(
      screen.getByRole("button", { name: "Save", exact: true }),
    ).toBeEnabled(),
  );
  expect(fetchFromOpenElisServer).toHaveBeenCalledTimes(1);
  postToOpenElisServerFullResponse.mockImplementation((url, body, done) => {
    done({ ok: true, json: async () => [JSON.parse(body)[0], configured] });
  });
  fireEvent.click(screen.getByRole("button", { name: "Save", exact: true }));
  await screen.findByText("Menu settings saved.");
  expect(postToOpenElisServerFullResponse.mock.calls[1][1]).toBe(
    postToOpenElisServerFullResponse.mock.calls[0][1],
  );
});

test("OGC-1418: does not offer the retired Validation entries, so they cannot be switched back on", async () => {
  const validation = {
    menu: {
      elementId: "menu_resultvalidation",
      displayKey: "banner.menu.resultvalidation",
      isActive: true,
      actionURL: "/validation",
      icon: null,
      presentationStyle: null,
    },
    childMenus: [
      {
        menu: {
          elementId: "menu_resultvalidation_routine",
          displayKey: "banner.menu.resultvalidation.routine",
          isActive: false,
          actionURL: "/ResultValidation?type=&test=",
        },
        childMenus: [],
      },
      {
        menu: {
          elementId: "menu_accession_validation",
          displayKey: "banner.menu.accession.validation",
          isActive: false,
          actionURL: "/AccessionValidation",
        },
        childMenus: [],
      },
    ],
  };
  fetchFromOpenElisServer.mockResolvedValue([validation]);
  mount();

  expect(
    await screen.findByTestId("menu-settings-menu_resultvalidation"),
  ).toBeTruthy();
  expect(
    screen.queryByTestId("menu-settings-menu_resultvalidation_routine"),
  ).toBeNull();
  expect(
    screen.queryByTestId("menu-settings-menu_accession_validation"),
  ).toBeNull();
});

test("issue #5901: menu_administration and menu_home cannot be switched off, but their other fields stay editable", async () => {
  const administration = {
    menu: {
      elementId: "menu_administration",
      displayKey: "sidenav.label.admin",
      isActive: true,
      actionURL: "/MasterListsPage",
      icon: "settings",
      presentationStyle: null,
    },
    childMenus: [],
  };
  const home = {
    menu: {
      elementId: "menu_home",
      displayKey: "home.label",
      isActive: true,
      actionURL: "/",
      icon: "home",
      presentationStyle: null,
    },
    childMenus: [],
  };
  fetchFromOpenElisServer.mockResolvedValue([administration, home, editable]);
  mount();

  const adminEntry = await screen.findByTestId(
    "menu-settings-menu_administration",
  );
  fireEvent.click(
    within(adminEntry).getByRole("button", { name: "Admin", exact: true }),
  );
  expect(within(adminEntry).getByRole("switch")).toBeDisabled();
  expect(
    screen.getByTestId("menu-protected-note-menu_administration"),
  ).toHaveTextContent(
    "This entry must stay on so there is always a way into it.",
  );
  // The lock is scoped to the active switch only; other fields stay editable.
  expect(within(adminEntry).getByLabelText("Display as")).toBeEnabled();

  const homeEntry = screen.getByTestId("menu-settings-menu_home");
  fireEvent.click(within(homeEntry).getByRole("button", { name: "Home" }));
  expect(within(homeEntry).getByRole("switch")).toBeDisabled();
  expect(
    screen.getByTestId("menu-protected-note-menu_home"),
  ).toBeInTheDocument();

  // An ordinary entry keeps its switch enabled, proving the lock did not leak.
  const patient = screen.getByTestId("menu-settings-custom");
  fireEvent.click(
    within(patient).getByRole("button", { name: "Patient", exact: true }),
  );
  expect(within(patient).getByRole("switch")).toBeEnabled();
  expect(
    screen.queryByTestId("menu-protected-note-custom"),
  ).not.toBeInTheDocument();

  expect(
    screen.getByRole("button", { name: "Save", exact: true }),
  ).toBeDisabled();
});

test("issue #5901: clicking the locked menu_home switch has no effect", async () => {
  const home = {
    menu: {
      elementId: "menu_home",
      displayKey: "home.label",
      isActive: true,
      actionURL: "/",
      icon: "home",
      presentationStyle: null,
    },
    childMenus: [],
  };
  fetchFromOpenElisServer.mockResolvedValue([home]);
  mount();

  const homeEntry = await screen.findByTestId("menu-settings-menu_home");
  fireEvent.click(within(homeEntry).getByRole("button", { name: "Home" }));
  const toggle = within(homeEntry).getByRole("switch");
  expect(toggle).toBeChecked();
  fireEvent.click(toggle);
  // A disabled input does not fire a change event, so it must still be on and
  // nothing should have become a pending edit to save.
  expect(toggle).toBeChecked();
  expect(
    screen.getByRole("button", { name: "Save", exact: true }),
  ).toBeDisabled();
});

test("issue #5901: an already-off protected entry's switch can still be turned back on", async () => {
  // A lab whose Administration entry was already off (legacy data, or switched
  // off before this fix shipped) must have a way out: the lock only applies
  // while the entry is on, never while it is already off.
  const administration = {
    menu: {
      elementId: "menu_administration",
      displayKey: "sidenav.label.admin",
      isActive: false,
      actionURL: "/MasterListsPage",
      icon: "settings",
      presentationStyle: null,
    },
    childMenus: [],
  };
  fetchFromOpenElisServer.mockResolvedValue([administration]);
  mount();

  const adminEntry = await screen.findByTestId(
    "menu-settings-menu_administration",
  );
  fireEvent.click(
    within(adminEntry).getByRole("button", { name: "Admin", exact: true }),
  );
  const toggle = within(adminEntry).getByRole("switch");
  expect(toggle).toBeEnabled();
  expect(toggle).not.toBeChecked();

  fireEvent.click(toggle);
  expect(toggle).toBeChecked();
  expect(
    screen.getByRole("button", { name: "Save", exact: true }),
  ).toBeEnabled();
});

test("a module's entry is shown read-only with a note pointing to User Management", async () => {
  const contributed = {
    menu: {
      elementId: "menu_mod_alpha",
      displayKey: "mod.alpha.menu.title",
      isActive: true,
      actionURL: "/m/alpha/home",
      icon: null,
      presentationStyle: null,
    },
    childMenus: [],
  };
  fetchFromOpenElisServer.mockResolvedValue([editable, contributed]);
  mount();

  const entry = await screen.findByTestId("menu-settings-menu_mod_alpha");
  fireEvent.click(
    within(entry).getByRole("button", { name: "mod.alpha.menu.title" }),
  );

  expect(within(entry).getByRole("switch")).toBeDisabled();
  expect(
    screen.getByTestId("menu-module-note-menu_mod_alpha"),
  ).toHaveTextContent("User Management");
  const patient = screen.getByTestId("menu-settings-custom");
  fireEvent.click(
    within(patient).getByRole("button", { name: "Patient", exact: true }),
  );
  expect(within(patient).getByRole("switch")).toBeEnabled();
});
