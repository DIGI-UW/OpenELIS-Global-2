import React, { useState, useEffect } from "react";
import { useIntl } from "react-intl";
import { HeaderGlobalAction } from "@carbon/react";
import { Close, Help } from "@carbon/icons-react";
import { getFromOpenElisServer } from "../utils/Utils";
import SlideOver from "../notifications/SlideOver";
import SlideOverHelp from "./SlideOverHelp";

function webUrl(value) {
  if (typeof value !== "string" || !value.trim()) return "";
  try {
    const url = new URL(value, window.location.origin);
    return ["http:", "https:"].includes(url.protocol) ? url.href : "";
  } catch {
    return "";
  }
}

// The Manual button opens the in-app viewer only when a site sets
// org.openelisglobal.help.manual.useInApp=true (any casing); otherwise it
// keeps opening the configured manual URL, so a site upgraded before its help
// content is generated never gets an empty help tab.
const parseUseInAppManual = (raw) =>
  String(raw ?? "")
    .trim()
    .toLowerCase() === "true";

const HelpMenu = ({ helpOpen, handlePanelToggle, enabled = true }) => {
  const intl = useIntl();
  const [helpUrls, setHelpUrls] = useState({
    manual: "",
    tutorials: "",
    "release-notes": "",
  });
  const [useInAppManual, setUseInAppManual] = useState(false);
  const [, setError] = useState(null);

  // Fetch help URLs on mount
  useEffect(() => {
    if (!enabled) {
      return;
    }

    let isMounted = true;

    getFromOpenElisServer("/rest/properties", (properties) => {
      if (!isMounted) return;

      // The API helper calls the callback with `undefined` when the response is
      // not JSON (e.g., auth redirect HTML). Treat that as "no configured help
      // URLs" rather than crashing the entire app.
      if (!properties || typeof properties !== "object") {
        setHelpUrls({ manual: "", tutorials: "", "release-notes": "" });
        setError(new Error("Help URL configuration unavailable"));
        return;
      }

      setHelpUrls({
        manual: webUrl(properties["org.openelisglobal.help.manual.url"]),
        tutorials: webUrl(properties["org.openelisglobal.help.tutorials.url"]),
        "release-notes": webUrl(
          properties["org.openelisglobal.help.release-notes.url"],
        ),
      });
      setUseInAppManual(
        parseUseInAppManual(
          properties["org.openelisglobal.help.manual.useInApp"],
        ),
      );
    });

    return () => {
      isMounted = false;
    };
  }, [enabled]);

  useEffect(() => {
    if (!helpOpen) {
      return;
    }

    const handleKeyDown = (event) => {
      if (event.key === "Escape") {
        handlePanelToggle("");
      }
    };

    document.addEventListener("keydown", handleKeyDown);
    return () => {
      document.removeEventListener("keydown", handleKeyDown);
    };
  }, [helpOpen, handlePanelToggle]);

  // Opens the help URL in a new window and then closes the help panel.
  // "manual" goes to the in-app viewer at /help when the site opted in.
  const openHelp = (type) => {
    if (type === "manual" && useInAppManual) {
      window.open("/help", "_blank");
      handlePanelToggle("");
      return;
    }
    const url = helpUrls[type];
    if (url) {
      window.open(url, "_blank", "noopener,noreferrer");
      handlePanelToggle("");
    }
  };

  return (
    <>
      <HeaderGlobalAction
        id="user-Help"
        aria-label={intl.formatMessage({ id: "header.icon.help" })}
        onClick={() => {
          handlePanelToggle(helpOpen ? "" : "help");
        }}
        isActive={helpOpen}
      >
        {!helpOpen ? <Help size={20} /> : <Close size={20} />}
      </HeaderGlobalAction>
      {helpOpen && (
        <SlideOver
          open={helpOpen}
          setOpen={(open) => handlePanelToggle(open ? "help" : "")}
          slideFrom="right"
          title={intl.formatMessage({ id: "banner.menu.help" })}
          dialogClass="slide-over-help-panel"
        >
          <SlideOverHelp
            helpUrls={helpUrls}
            useInAppManual={useInAppManual}
            onOpenHelp={openHelp}
          />
        </SlideOver>
      )}
    </>
  );
};

export default HelpMenu;
