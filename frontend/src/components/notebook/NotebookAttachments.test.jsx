import React from "react";
import {
  render,
  screen,
  fireEvent,
  cleanup,
  createEvent,
  within,
} from "@testing-library/react";
import { waitFor } from "@testing-library/dom";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import messages from "../../languages/en.json";
import UserSessionDetailsContext from "../../UserSessionDetailsContext";
import { NotificationContext } from "../layout/Layout";

const { utilsMock, route } = vi.hoisted(() => ({
  route: { params: {} },
  utilsMock: {
    getFromOpenElisServer: vi.fn(),
    postToOpenElisServerFullResponse: vi.fn(),
    toBase64: vi.fn(),
  },
}));

vi.mock("../utils/Utils", () => utilsMock);

vi.mock("react-router-dom", async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    useParams: () => route.params,
    useHistory: () => ({ push: vi.fn() }),
  };
});

import NoteBookEntryForm from "./NoteBookEntryForm";
import NoteBookInstanceEntryForm from "./NoteBookInstanceEntryForm";

const NOTEBOOK = {
  id: 1,
  title: "Notebook",
  status: "DRAFT",
  isTemplate: true,
  pages: [],
  samples: [],
  comments: [],
  tags: [],
  files: [
    {
      id: 5,
      fileName: "saved.txt",
      fileType: "data:text/plain",
      fileData: btoa("saved"),
    },
  ],
  analyzers: [],
};

const addNotification = vi.fn();

const openAttachments = async (Form) => {
  const { container } = render(
    <IntlProvider locale="en" messages={messages}>
      <UserSessionDetailsContext.Provider
        value={{ userSessionDetails: { userId: "1", roles: [] } }}
      >
        <NotificationContext.Provider
          value={{
            notificationVisible: false,
            setNotificationVisible: vi.fn(),
            addNotification,
          }}
        >
          <MemoryRouter>
            <Form />
          </MemoryRouter>
        </NotificationContext.Provider>
      </UserSessionDetailsContext.Provider>
    </IntlProvider>,
  );
  fireEvent.click(
    await screen.findByRole("tab", {
      name: messages["notebook.tab.attachments"],
    }),
  );
  await screen.findByText("saved.txt");
  return container;
};

const textFile = (name) => new File(["text"], name, { type: "text/plain" });

const drop = (...files) => {
  const target = screen.getByRole("button", {
    name: messages["notebook.attachments.uploadPrompt"],
  });
  const event = createEvent.drop(target);
  Object.defineProperty(event, "dataTransfer", { value: { files } });
  fireEvent(target, event);
};

const choose = (container, ...files) =>
  fireEvent.change(container.querySelector('input[type="file"]'), {
    target: { files },
  });

const removeButtons = () =>
  screen
    .queryAllByText(messages["label.button.remove"])
    .map((text) => text.closest("button"));

const attached = () =>
  removeButtons().map(
    (button) => button.parentElement.querySelector("p").textContent,
  );

const remove = (name) =>
  fireEvent.click(removeButtons()[attached().indexOf(name)]);

const uploadRows = (container) =>
  [...container.querySelectorAll(".cds--file__selected-file")].map(
    (row) => within(row).getByText(/\.\w+$/).textContent,
  );

beforeEach(() => {
  addNotification.mockReset();
  utilsMock.toBase64.mockResolvedValue("data:text/plain;base64,dGV4dA==");
  utilsMock.getFromOpenElisServer.mockImplementation((url, callback) =>
    callback(url === "/rest/notebook/view/1" ? NOTEBOOK : []),
  );
});

afterEach(cleanup);

describe.each([
  ["notebook", NoteBookEntryForm, { notebookid: "1" }],
  ["notebook entry", NoteBookInstanceEntryForm, { notebookentryid: "1" }],
])("%s attachments", (_, Form, params) => {
  beforeEach(() => {
    route.params = params;
  });

  it("attaches files that are chosen and files that are dropped", async () => {
    const container = await openAttachments(Form);

    choose(container, textFile("chosen.txt"));
    await waitFor(() =>
      expect(attached()).toEqual(["saved.txt", "chosen.txt"]),
    );

    drop(textFile("dropped.txt"), textFile("second.txt"));
    await waitFor(() =>
      expect(attached()).toEqual([
        "saved.txt",
        "chosen.txt",
        "dropped.txt",
        "second.txt",
      ]),
    );
    expect(addNotification).not.toHaveBeenCalled();
  });

  it("accepts a photo with either JPEG extension", async () => {
    await openAttachments(Form);

    drop(
      new File(["x"], "camera.jpg", { type: "image/jpeg" }),
      new File(["x"], "scanner.JPEG", { type: "image/jpeg" }),
    );

    await waitFor(() =>
      expect(attached()).toEqual(["saved.txt", "camera.jpg", "scanner.JPEG"]),
    );
    expect(addNotification).not.toHaveBeenCalled();
  });

  it("names the allowed types when a dropped file is not one of them", async () => {
    await openAttachments(Form);

    drop(
      new File(["x"], "sheet.xlsx", { type: "application/vnd.ms-excel" }),
      textFile("dropped.txt"),
    );

    await waitFor(() =>
      expect(attached()).toEqual(["saved.txt", "dropped.txt"]),
    );
    expect(addNotification).toHaveBeenCalledTimes(1);
    expect(addNotification.mock.calls[0][0].message).toBe(
      "Allowed file types: .pdf, .png, .jpg, .jpeg, .txt",
    );
  });

  it("drops the upload row of the file that is removed, and only that one", async () => {
    const container = await openAttachments(Form);
    choose(container, textFile("first.txt"), textFile("second.txt"));
    await waitFor(() => expect(attached()).toHaveLength(3));
    expect(uploadRows(container)).toEqual(["first.txt", "second.txt"]);

    remove("saved.txt");
    expect(attached()).toEqual(["first.txt", "second.txt"]);
    expect(uploadRows(container)).toEqual(["first.txt", "second.txt"]);

    remove("first.txt");
    expect(attached()).toEqual(["second.txt"]);
    expect(uploadRows(container)).toEqual(["second.txt"]);
  });
});
