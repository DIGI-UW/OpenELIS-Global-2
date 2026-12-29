/**
 * CreateForm tests — 5-level cascading dropdowns + inline create.
 *
 * Carbon @carbon/react notes:
 *   - Dropdown trigger is a <button>, not role=combobox. Use
 *     getByLabelText('Room').
 *   - `disabled` prop sets the native `disabled` attribute on the trigger
 *     button. Assert with toBeEnabled() / toBeDisabled().
 *   - Render inside an IntlProvider; Carbon uses react-intl internally.
 */

import React from "react";
import { render, screen, fireEvent, act } from "@testing-library/react";
import { waitFor, within } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import CreateForm from "./CreateForm";
import * as Utils from "../../../utils/Utils";
import messages from "../../../../languages/en.json";

vi.mock("../../../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
  postToOpenElisServerJsonResponse: vi.fn(),
}));

const renderWithIntl = (component) =>
  render(
    <IntlProvider locale="en" messages={{}}>
      {component}
    </IntlProvider>,
  );

beforeEach(() => {
  Utils.getFromOpenElisServer.mockReset();
  Utils.postToOpenElisServerJsonResponse.mockReset();
});

const mockRoomsApi = (rooms) => {
  Utils.getFromOpenElisServer.mockImplementation((url, cb) => {
    if (url.startsWith("/rest/storage/rooms")) cb(rooms);
    else if (url.startsWith("/rest/storage/devices")) cb([]);
    else if (url.startsWith("/rest/storage/shelves")) cb([]);
    else if (url.startsWith("/rest/storage/racks")) cb([]);
    else if (url.startsWith("/rest/storage/boxes")) cb([]);
    else cb([]);
  });
};

describe("CreateForm — cascading dropdowns", () => {
  it("renders 5 dropdowns (Room/Device/Shelf/Rack/Box) by stable id", () => {
    mockRoomsApi([]);
    renderWithIntl(<CreateForm selection={{}} onLevelChange={vi.fn()} />);
    expect(document.querySelector("#location-picker-room")).toBeInTheDocument();
    expect(
      document.querySelector("#location-picker-device"),
    ).toBeInTheDocument();
    expect(
      document.querySelector("#location-picker-shelf"),
    ).toBeInTheDocument();
    expect(document.querySelector("#location-picker-rack")).toBeInTheDocument();
    expect(document.querySelector("#location-picker-box")).toBeInTheDocument();
  });

  // Carbon @carbon/react Dropdown's `disabled` prop sets the native
  // `disabled` attribute on the inner trigger button.
  const triggerOf = (level) =>
    document
      .querySelector(`#location-picker-${level}`)
      .querySelector("button.cds--list-box__field");

  it("disables descendant dropdowns until their parent is selected", () => {
    mockRoomsApi([]);
    renderWithIntl(<CreateForm selection={{}} onLevelChange={vi.fn()} />);
    expect(triggerOf("room")).toBeEnabled();
    expect(triggerOf("device")).toBeDisabled();
    expect(triggerOf("shelf")).toBeDisabled();
    expect(triggerOf("rack")).toBeDisabled();
    expect(triggerOf("box")).toBeDisabled();
  });

  it("enables Device dropdown when Room is selected", () => {
    mockRoomsApi([{ id: 1, name: "Main Lab" }]);
    renderWithIntl(
      <CreateForm
        selection={{ room: { id: 1, name: "Main Lab" } }}
        onLevelChange={vi.fn()}
      />,
    );
    expect(triggerOf("device")).toBeEnabled();
    expect(triggerOf("shelf")).toBeDisabled();
  });

  it("loads rooms on mount", () => {
    mockRoomsApi([{ id: 1, name: "Main Lab" }]);
    renderWithIntl(<CreateForm selection={{}} onLevelChange={vi.fn()} />);
    const calls = Utils.getFromOpenElisServer.mock.calls.map((c) => c[0]);
    expect(calls.some((url) => url.startsWith("/rest/storage/rooms"))).toBe(
      true,
    );
  });

  it("loads devices for the selected room", () => {
    Utils.getFromOpenElisServer.mockImplementation((url, cb) => {
      if (url.startsWith("/rest/storage/rooms"))
        cb([{ id: 1, name: "Main Lab" }]);
      else if (url.startsWith("/rest/storage/devices?roomId=1"))
        cb([{ id: 5, name: "Freezer 1" }]);
      else cb([]);
    });
    renderWithIntl(
      <CreateForm
        selection={{ room: { id: 1, name: "Main Lab" } }}
        onLevelChange={vi.fn()}
      />,
    );
    const calls = Utils.getFromOpenElisServer.mock.calls.map((c) => c[0]);
    expect(
      calls.some((url) => url.includes("/rest/storage/devices?roomId=1")),
    ).toBe(true);
  });

  it("dispatches SET_LEVEL via onLevelChange when Room is picked", () => {
    const onLevelChange = vi.fn();
    mockRoomsApi([{ id: 1, name: "Main Lab" }]);
    renderWithIntl(<CreateForm selection={{}} onLevelChange={onLevelChange} />);
    // Click the Room dropdown trigger to open the menu, then click the
    // option. Each option in Carbon's listbox has role=option.
    fireEvent.click(triggerOf("room"));
    fireEvent.click(screen.getByRole("option", { name: "Main Lab" }));
    expect(onLevelChange).toHaveBeenCalledWith("room", {
      id: 1,
      name: "Main Lab",
    });
  });
});

describe("CreateForm — translations", () => {
  it("has an en.json message for every level label", () => {
    mockRoomsApi([]);
    const onError = vi.fn();
    render(
      <IntlProvider locale="en" messages={messages} onError={onError}>
        <CreateForm selection={{}} onLevelChange={vi.fn()} />
      </IntlProvider>,
    );
    const missing = onError.mock.calls
      .map(([err]) => err)
      .filter((err) => err.code === "MISSING_TRANSLATION")
      .map((err) => err.descriptor?.id);
    expect(missing).toEqual([]);
  });

  it("labels the device-type dropdown with a real prompt, not the raw pattern", () => {
    Utils.getFromOpenElisServer.mockImplementation((url, cb) => {
      if (url.startsWith("/rest/storage/devices/types")) cb(["FREEZER"]);
      else cb([]);
    });
    render(
      <IntlProvider locale="en" messages={messages}>
        <CreateForm
          selection={{ room: { id: 1, name: "Main Lab" } }}
          onLevelChange={vi.fn()}
        />
      </IntlProvider>,
    );
    fireEvent.click(screen.getByRole("button", { name: /add new device/i }));

    expect(screen.getByText("Select device type")).toBeInTheDocument();
    expect(screen.queryByText("Select {level}")).not.toBeInTheDocument();
  });

  it("renders no 'Add new' buttons when allowCreate is false", () => {
    mockRoomsApi([]);
    renderWithIntl(
      <CreateForm selection={{}} onLevelChange={vi.fn()} allowCreate={false} />,
    );
    expect(screen.queryAllByRole("button", { name: /add new/i })).toHaveLength(
      0,
    );
  });
});

describe("CreateForm — inline create", () => {
  it("renders an 'Add new' button per level", () => {
    mockRoomsApi([]);
    renderWithIntl(<CreateForm selection={{}} onLevelChange={vi.fn()} />);
    // 5 levels = 5 "Add new" buttons (only the Room one is enabled when
    // nothing is selected; the rest are disabled)
    expect(
      screen.getAllByRole("button", { name: /add new/i }).length,
    ).toBeGreaterThanOrEqual(5);
  });

  it("renders the inline-create form when 'Add new' for Room is clicked", () => {
    mockRoomsApi([]);
    renderWithIntl(<CreateForm selection={{}} onLevelChange={vi.fn()} />);
    const addButtons = screen.getAllByRole("button", { name: /add new/i });
    fireEvent.click(addButtons[0]);
    // The form is now rendered inline as a <section role="group"> directly
    // under the corresponding level row (no nested Carbon Modal — that pattern
    // had focus-trap conflicts with the outer LocationPickerModal).
    expect(
      screen.getByRole("group", { name: /create new room/i }),
    ).toBeInTheDocument();
    expect(screen.getByLabelText(/^name$/i)).toBeInTheDocument();
  });

  it("POSTs to the level endpoint and dispatches the new option on submit", async () => {
    mockRoomsApi([]);
    Utils.postToOpenElisServerJsonResponse.mockImplementation(
      (url, body, cb) => {
        cb({ id: 99, name: "New Room", code: "NEW", active: true });
      },
    );
    const onLevelChange = vi.fn();
    renderWithIntl(<CreateForm selection={{}} onLevelChange={onLevelChange} />);
    fireEvent.click(screen.getAllByRole("button", { name: /add new/i })[0]);
    fireEvent.change(screen.getByLabelText(/^name$/i), {
      target: { value: "New Room" },
    });
    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: /^create$/i }));
    });
    await waitFor(() => {
      expect(Utils.postToOpenElisServerJsonResponse).toHaveBeenCalledWith(
        "/rest/storage/rooms",
        expect.stringContaining("New Room"),
        expect.any(Function),
      );
      expect(onLevelChange).toHaveBeenCalledWith("room", {
        id: 99,
        name: "New Room",
      });
    });
  });

  it("Cancel closes the inline-create form without dispatching", () => {
    mockRoomsApi([]);
    const onLevelChange = vi.fn();
    renderWithIntl(<CreateForm selection={{}} onLevelChange={onLevelChange} />);
    fireEvent.click(screen.getAllByRole("button", { name: /add new/i })[0]);
    fireEvent.click(screen.getByRole("button", { name: /^cancel$/i }));
    expect(
      screen.queryByRole("group", { name: /create new room/i }),
    ).not.toBeInTheDocument();
    expect(onLevelChange).not.toHaveBeenCalled();
  });

  it("surfaces a Carbon InlineNotification when the backend rejects the create", async () => {
    mockRoomsApi([]);
    // Simulate backend rejection: useCreateLocation treats a body without `id`
    // as a failure and rejects with the server-provided message.
    Utils.postToOpenElisServerJsonResponse.mockImplementation(
      (url, body, cb) => {
        cb({ error: "Duplicate name 'Main Lab'" });
      },
    );
    const onLevelChange = vi.fn();
    renderWithIntl(<CreateForm selection={{}} onLevelChange={onLevelChange} />);
    fireEvent.click(screen.getAllByRole("button", { name: /add new/i })[0]);
    fireEvent.change(screen.getByLabelText(/^name$/i), {
      target: { value: "Main Lab" },
    });
    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: /^create$/i }));
    });
    await waitFor(() => {
      // Inline form stays open on error so the user can retry or correct.
      const inlineForm = screen.getByRole("group", {
        name: /create new room/i,
      });
      expect(inlineForm).toBeInTheDocument();
      // Carbon's TextInput also renders a hidden counter span with role="alert",
      // so locate the error InlineNotification specifically inside the inline form.
      const notification = within(inlineForm)
        .getByText(/Duplicate name/i)
        .closest('[role="alert"]');
      expect(notification).toBeInTheDocument();
      expect(notification).toHaveTextContent(/Duplicate name 'Main Lab'/i);
    });
    expect(onLevelChange).not.toHaveBeenCalled();
  });

  it("clears the error when the user edits the name and retries successfully", async () => {
    mockRoomsApi([]);
    let callCount = 0;
    Utils.postToOpenElisServerJsonResponse.mockImplementation(
      (url, body, cb) => {
        callCount += 1;
        if (callCount === 1) {
          cb({ error: "Duplicate name" });
        } else {
          cb({ id: 42, name: "Fresh Lab", active: true });
        }
      },
    );
    const onLevelChange = vi.fn();
    renderWithIntl(<CreateForm selection={{}} onLevelChange={onLevelChange} />);
    fireEvent.click(screen.getAllByRole("button", { name: /add new/i })[0]);
    fireEvent.change(screen.getByLabelText(/^name$/i), {
      target: { value: "Main Lab" },
    });
    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: /^create$/i }));
    });
    await waitFor(() => {
      const inlineForm = screen.getByRole("group", {
        name: /create new room/i,
      });
      expect(
        within(inlineForm)
          .getByText(/Duplicate name/i)
          .closest('[role="alert"]'),
      ).toBeInTheDocument();
    });

    fireEvent.change(screen.getByLabelText(/^name$/i), {
      target: { value: "Fresh Lab" },
    });
    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: /^create$/i }));
    });
    await waitFor(() => {
      expect(onLevelChange).toHaveBeenCalledWith("room", {
        id: 42,
        name: "Fresh Lab",
      });
      expect(
        screen.queryByRole("group", { name: /create new room/i }),
      ).not.toBeInTheDocument();
    });
  });

  it("clears the error when the user cancels and reopens the inline-create form", async () => {
    mockRoomsApi([]);
    Utils.postToOpenElisServerJsonResponse.mockImplementation(
      (url, body, cb) => {
        cb({ error: "Duplicate name" });
      },
    );
    renderWithIntl(<CreateForm selection={{}} onLevelChange={vi.fn()} />);
    fireEvent.click(screen.getAllByRole("button", { name: /add new/i })[0]);
    fireEvent.change(screen.getByLabelText(/^name$/i), {
      target: { value: "Main Lab" },
    });
    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: /^create$/i }));
    });
    await waitFor(() => {
      const inlineForm = screen.getByRole("group", {
        name: /create new room/i,
      });
      expect(
        within(inlineForm)
          .getByText(/Duplicate name/i)
          .closest('[role="alert"]'),
      ).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole("button", { name: /^cancel$/i }));
    fireEvent.click(screen.getAllByRole("button", { name: /add new/i })[0]);
    const reopenedForm = screen.getByRole("group", {
      name: /create new room/i,
    });
    expect(
      within(reopenedForm).queryByText(/Duplicate name/i),
    ).not.toBeInTheDocument();
    expect(
      reopenedForm.querySelector(".cds--inline-notification"),
    ).not.toBeInTheDocument();
  });
});
