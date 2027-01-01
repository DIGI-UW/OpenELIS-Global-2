import React from "react";
import { Redirect, useLocation } from "react-router-dom";

/**
 * The retired workplan pages (By Test Type, By Panel, By Unit, By Priority)
 * open Batch Workplan (#3491, OGC-1807). Each page's own filter, under the same
 * name it used (testId, panelId, testSectionId, priority), comes along as
 * Pending Tests' preset, so a bookmark lands on the tests it listed.
 */
export const LEGACY_WORKPLAN_PATHS = [
  "/WorkplanByTest",
  "/WorkplanByPanel",
  "/WorkPlanByTestSection",
  "/WorkplanByPriority",
];

const FILTER_OF_PAGE = {
  "/workplanbytest": "testId",
  "/workplanbypanel": "panelId",
  "/workplanbytestsection": "testSectionId",
  "/workplanbypriority": "priority",
};

/**
 * Batch Workplan's address for a retired page's address. The paths are matched
 * without regard to case, as the router and the menu's spellings do.
 */
export const legacyWorkplanRedirectTarget = (pathname = "", search = "") => {
  const filter = FILTER_OF_PAGE[pathname.replace(/\/+$/, "").toLowerCase()];
  const value = filter ? new URLSearchParams(search).get(filter) : null;
  return value
    ? `/Workplan?${new URLSearchParams({ [filter]: value })}`
    : "/Workplan";
};

export const LegacyWorkplanRedirect = () => {
  const location = useLocation();
  return (
    <Redirect
      to={legacyWorkplanRedirectTarget(location.pathname, location.search)}
    />
  );
};
