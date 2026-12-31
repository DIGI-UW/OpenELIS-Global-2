import React from "react";
import { Redirect, useLocation } from "react-router-dom";
import { legacyOrderEntryPath } from "./externalOrder";

/**
 * The retired Add Order screen's address. Bookmarks, the QA harness and
 * links from other systems still open /SamplePatientEntry, so it sends them
 * to the order flow with what their query string asked for (OGC-1239).
 */
const LegacyOrderEntryRedirect = () => {
  const location = useLocation();
  return <Redirect to={legacyOrderEntryPath(location.search)} />;
};

export default LegacyOrderEntryRedirect;
