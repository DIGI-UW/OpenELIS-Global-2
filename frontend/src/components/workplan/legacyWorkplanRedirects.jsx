import React from "react";
import { Redirect } from "react-router-dom";

/**
 * Issue #3491: the four legacy workplan pages share one React route at
 * `/Workplan` (Batch Workplan). Bookmarks and menu links on the old paths
 * should land there until those URLs are retired.
 */
export const LEGACY_WORKPLAN_PATHS = [
  "/WorkplanByTest",
  "/WorkplanByPanel",
  "/WorkPlanByTestSection",
  "/WorkplanByPriority",
];

export const legacyWorkplanRedirectTarget = () => "/Workplan";

export const LegacyWorkplanRedirect = () => (
  <Redirect to={legacyWorkplanRedirectTarget()} />
);
