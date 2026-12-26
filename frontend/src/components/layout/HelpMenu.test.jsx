import React from "react";
import { render, screen, fireEvent, cleanup } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import HelpMenu from "./HelpMenu";
import messages from "../../languages/en.json";
import { getFromOpenElisServer } from "../utils/Utils";

vi.mock("../utils/Utils", () => ({
  getFromOpenElisServer: vi.fn(),
}));

// Replaced inline utils require

const renderWithIntl = (component) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      {component}
    </IntlProvider>,
  );

describe("HelpMenu", () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });
  test.each([
    "javascript:alert(1)",
    "java\nscript:alert(1)",
    "data:text/html,test",
    "file:///tmp/help",
    "blob:https://example.org/id",
    {},
    "https://[",
  ])("does not open unsafe configured URLs: %s", (value) => {
    getFromOpenElisServer.mockImplementation((_, callback) =>
      callback({ "org.openelisglobal.help.manual.url": value }),
    );
    const open = vi.spyOn(window, "open").mockImplementation(() => null);
    renderWithIntl(<HelpMenu helpOpen handlePanelToggle={() => {}} />);
    const button = screen.getByRole("button", {
      name: messages["banner.menu.help.usermanual"],
    });
    expect(button).toBeDisabled();
    fireEvent.click(button);
    expect(open).not.toHaveBeenCalled();
  });
  test.each([
    "https://example.org/manual",
    "http://example.org/manual",
    "/manual",
  ])("opens a web help URL with an isolated window: %s", (value) => {
    getFromOpenElisServer.mockImplementation((_, callback) =>
      callback({ "org.openelisglobal.help.manual.url": value }),
    );
    const open = vi.spyOn(window, "open").mockImplementation(() => null);
    renderWithIntl(<HelpMenu helpOpen handlePanelToggle={() => {}} />);
    fireEvent.click(
      screen.getByRole("button", {
        name: messages["banner.menu.help.usermanual"],
      }),
    );
    expect(open).toHaveBeenCalledWith(
      new URL(value, window.location.origin).href,
      "_blank",
      "noopener,noreferrer",
    );
  });
  beforeEach(() => {
    vi.clearAllMocks();
  });

  test("does not crash when /rest/properties returns non-JSON (undefined)", () => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/properties") {
        callback(undefined);
      }
    });

    expect(() =>
      renderWithIntl(
        <HelpMenu helpOpen={false} handlePanelToggle={() => {}} />,
      ),
    ).not.toThrow();
  });

  test("does not crash when /rest/properties returns a valid object", () => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/properties") {
        callback({
          "org.openelisglobal.help.manual.url": "https://example.com/manual",
          "org.openelisglobal.help.tutorials.url":
            "https://example.com/tutorials",
          "org.openelisglobal.help.release-notes.url":
            "https://example.com/release-notes",
        });
      }
    });

    expect(() =>
      renderWithIntl(
        <HelpMenu helpOpen={false} handlePanelToggle={() => {}} />,
      ),
    ).not.toThrow();
  });

  describe("manual button routing (in-app viewer opt-in)", () => {
    const mockProperties = (properties) => {
      getFromOpenElisServer.mockImplementation((url, callback) => {
        if (url === "/rest/properties") callback(properties);
      });
    };

    const renderOpen = () => {
      const toggle = vi.fn();
      renderWithIntl(<HelpMenu helpOpen={true} handlePanelToggle={toggle} />);
      return { toggle };
    };

    const manualButton = () =>
      screen.getByRole("button", {
        name: messages["banner.menu.help.usermanual"],
      });

    let openSpy;
    beforeEach(() => {
      openSpy = vi.spyOn(window, "open").mockImplementation(() => null);
    });
    afterEach(() => {
      openSpy.mockRestore();
    });

    test("keeps opening the configured manual URL when useInApp is absent", () => {
      mockProperties({
        "org.openelisglobal.help.manual.url": "https://example.com/manual",
      });
      const { toggle } = renderOpen();
      fireEvent.click(manualButton());
      expect(openSpy).toHaveBeenCalledWith(
        "https://example.com/manual",
        "_blank",
        "noopener,noreferrer",
      );
      expect(toggle).toHaveBeenCalledWith("");
    });

    test("opens /help in a new tab when useInApp is true", () => {
      mockProperties({
        "org.openelisglobal.help.manual.url": "https://example.com/manual",
        "org.openelisglobal.help.manual.useInApp": "true",
      });
      const { toggle } = renderOpen();
      fireEvent.click(manualButton());
      expect(openSpy).toHaveBeenCalledWith("/help", "_blank");
      expect(toggle).toHaveBeenCalledWith("");
    });

    test("accepts any casing of 'true'", () => {
      mockProperties({
        "org.openelisglobal.help.manual.url": "https://example.com/manual",
        "org.openelisglobal.help.manual.useInApp": " TRUE ",
      });
      renderOpen();
      fireEvent.click(manualButton());
      expect(openSpy).toHaveBeenCalledWith("/help", "_blank");
    });

    test("opens /help when useInApp is true and no manual URL is set", () => {
      mockProperties({
        "org.openelisglobal.help.manual.useInApp": "true",
      });
      renderOpen();
      expect(manualButton()).toBeEnabled();
      fireEvent.click(manualButton());
      expect(openSpy).toHaveBeenCalledWith("/help", "_blank");
    });

    test("keeps the configured manual URL when useInApp=false", () => {
      mockProperties({
        "org.openelisglobal.help.manual.url": "https://example.com/manual",
        "org.openelisglobal.help.manual.useInApp": "false",
      });
      renderOpen();
      fireEvent.click(manualButton());
      expect(openSpy).toHaveBeenCalledWith(
        "https://example.com/manual",
        "_blank",
        "noopener,noreferrer",
      );
    });

    test("opens nothing when useInApp is off and no manual URL is set", () => {
      mockProperties({
        "org.openelisglobal.help.manual.useInApp": "false",
      });
      const { toggle } = renderOpen();
      expect(manualButton()).toBeDisabled();
      fireEvent.click(manualButton());
      expect(openSpy).not.toHaveBeenCalled();
      expect(toggle).not.toHaveBeenCalled();
    });
  });

  test("renders help actions inside the shared SlideOver panel when open and unmounts it when closed", () => {
    getFromOpenElisServer.mockImplementation((url, callback) => {
      if (url === "/rest/properties") {
        callback({
          "org.openelisglobal.help.manual.url": "https://example.com/manual",
        });
      }
    });

    const handlePanelToggle = vi.fn();
    const { rerender } = renderWithIntl(
      <HelpMenu helpOpen={false} handlePanelToggle={handlePanelToggle} />,
    );

    expect(document.querySelector(".slide-over-panel")).toBeNull();
    expect(document.querySelector(".slide-over-title")).toBeNull();
    expect(screen.queryByLabelText("Help Panel")).toBeNull();

    rerender(
      <IntlProvider locale="en" messages={messages}>
        <HelpMenu helpOpen={true} handlePanelToggle={handlePanelToggle} />
      </IntlProvider>,
    );

    expect(document.querySelector(".slide-over-panel")).toBeInTheDocument();
    expect(document.querySelector(".cds--header-panel")).toBeNull();
    expect(document.querySelector(".slide-over-title")).toHaveTextContent(
      messages["banner.menu.help"],
    );
    expect(screen.getByLabelText("Help Panel")).toBeVisible();
    expect(document.body.style.overflow).toBe("hidden");

    rerender(
      <IntlProvider locale="en" messages={messages}>
        <HelpMenu helpOpen={false} handlePanelToggle={handlePanelToggle} />
      </IntlProvider>,
    );

    expect(document.querySelector(".slide-over-panel")).toBeNull();
    expect(document.body.style.overflow).not.toBe("hidden");
  });

  test("closes the help slide-over via close button, backdrop click, Escape key, and header toggle", () => {
    getFromOpenElisServer.mockImplementation((_, callback) => callback({}));
    const handlePanelToggle = vi.fn();

    renderWithIntl(
      <HelpMenu helpOpen={true} handlePanelToggle={handlePanelToggle} />,
    );

    fireEvent.click(document.getElementById("close-slide-over"));
    expect(handlePanelToggle).toHaveBeenLastCalledWith("");

    fireEvent.click(document.querySelector(".slide-over-backdrop"));
    expect(handlePanelToggle).toHaveBeenLastCalledWith("");

    fireEvent.keyDown(document, { key: "Escape" });
    expect(handlePanelToggle).toHaveBeenLastCalledWith("");

    fireEvent.click(document.getElementById("user-Help"));
    expect(handlePanelToggle).toHaveBeenLastCalledWith("");

    expect(handlePanelToggle).toHaveBeenCalledTimes(4);
  });

  test("closes the help slide-over after opening a configured help URL", () => {
    getFromOpenElisServer.mockImplementation((_, callback) =>
      callback({
        "org.openelisglobal.help.tutorials.url":
          "https://example.org/tutorials",
      }),
    );
    const open = vi.spyOn(window, "open").mockImplementation(() => null);
    const handlePanelToggle = vi.fn();

    renderWithIntl(
      <HelpMenu helpOpen={true} handlePanelToggle={handlePanelToggle} />,
    );

    fireEvent.click(
      screen.getByRole("button", { name: messages["banner.menu.help.about"] }),
    );

    expect(open).toHaveBeenCalledWith(
      "https://example.org/tutorials",
      "_blank",
      "noopener,noreferrer",
    );
    expect(handlePanelToggle).toHaveBeenCalledWith("");
  });

  test("moves focus to the close button on open and restores focus to #user-Help on close", () => {
    getFromOpenElisServer.mockImplementation((_, callback) =>
      callback({
        "org.openelisglobal.help.manual.url": "https://example.org/manual",
      }),
    );

    const StatefulHelpMenu = () => {
      const [openPanel, setOpenPanel] = React.useState("");
      return (
        <HelpMenu
          helpOpen={openPanel === "help"}
          handlePanelToggle={setOpenPanel}
        />
      );
    };

    renderWithIntl(<StatefulHelpMenu />);
    const helpButton = document.getElementById("user-Help");

    // Close button
    helpButton.focus();
    fireEvent.click(helpButton);
    const closeButton = document.getElementById("close-slide-over");
    expect(closeButton).toBeInTheDocument();
    expect(document.querySelectorAll("#close-slide-over")).toHaveLength(1);
    expect(document.activeElement).toBe(closeButton);
    expect(document.body.style.overflow).toBe("hidden");

    fireEvent.click(closeButton);
    expect(document.getElementById("close-slide-over")).toBeNull();
    expect(document.activeElement).toBe(helpButton);
    expect(document.body.style.overflow).not.toBe("hidden");

    // Backdrop click
    fireEvent.click(helpButton);
    expect(document.activeElement).toBe(
      document.getElementById("close-slide-over"),
    );
    fireEvent.click(document.querySelector(".slide-over-backdrop"));
    expect(document.getElementById("close-slide-over")).toBeNull();
    expect(document.activeElement).toBe(helpButton);
    expect(document.body.style.overflow).not.toBe("hidden");

    // Escape key
    fireEvent.click(helpButton);
    expect(document.activeElement).toBe(
      document.getElementById("close-slide-over"),
    );
    fireEvent.keyDown(document, { key: "Escape" });
    expect(document.getElementById("close-slide-over")).toBeNull();
    expect(document.activeElement).toBe(helpButton);
    expect(document.body.style.overflow).not.toBe("hidden");
  });

  test("does not leave focus on a detached element if unmounted while open", () => {
    getFromOpenElisServer.mockImplementation((_, callback) => callback({}));
    const { unmount } = renderWithIntl(
      <HelpMenu helpOpen={true} handlePanelToggle={() => {}} />,
    );
    const closeButton = document.getElementById("close-slide-over");
    expect(document.activeElement).toBe(closeButton);

    unmount();
    expect(document.activeElement.isConnected).toBe(true);
    expect(document.body.style.overflow).not.toBe("hidden");
  });
});
