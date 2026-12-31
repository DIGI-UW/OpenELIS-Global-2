import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { MemoryRouter, Route, Switch, useLocation } from "react-router-dom";
import {
  LegacyWorkplanRedirect,
  legacyWorkplanRedirectTarget,
} from "./legacyWorkplanRedirects";

const Landed = () => {
  const location = useLocation();
  return (
    <div data-testid="batch-workplan">{`${location.pathname}${location.search}`}</div>
  );
};

const landOn = (entry, routePath) =>
  render(
    <MemoryRouter initialEntries={[entry]}>
      <Switch>
        <Route path={routePath} exact>
          <LegacyWorkplanRedirect />
        </Route>
        <Route path="/Workplan">
          <Landed />
        </Route>
      </Switch>
    </MemoryRouter>,
  );

describe("legacyWorkplanRedirects (OGC-1807)", () => {
  it("keeps each retired page's own filter as the preset", () => {
    expect(
      legacyWorkplanRedirectTarget("/WorkPlanByTest", "?type=test&testId=5"),
    ).toBe("/Workplan?testId=5");
    expect(
      legacyWorkplanRedirectTarget("/WorkPlanByPanel", "?type=panel&panelId=9"),
    ).toBe("/Workplan?panelId=9");
    expect(
      legacyWorkplanRedirectTarget(
        "/WorkPlanByTestSection",
        "?type=&testSectionId=56",
      ),
    ).toBe("/Workplan?testSectionId=56");
    expect(
      legacyWorkplanRedirectTarget(
        "/WorkPlanByPriority",
        "?type=priority&priority=STAT",
      ),
    ).toBe("/Workplan?priority=STAT");
  });

  it("drops another page's filter and an empty one", () => {
    expect(
      legacyWorkplanRedirectTarget("/WorkplanByTest", "?testId=5&panelId=9"),
    ).toBe("/Workplan?testId=5");
    expect(legacyWorkplanRedirectTarget("/WorkplanByPanel", "?testId=5")).toBe(
      "/Workplan",
    );
    expect(
      legacyWorkplanRedirectTarget("/WorkPlanByTest", "?type=test&testId="),
    ).toBe("/Workplan");
    expect(legacyWorkplanRedirectTarget("/WorkPlanByTest", "")).toBe(
      "/Workplan",
    );
  });

  it("lands a bookmarked unit page on Batch Workplan with its unit preset", () => {
    landOn(
      "/WorkPlanByTestSection?type=&testSectionId=56",
      "/WorkPlanByTestSection",
    );

    expect(screen.getByTestId("batch-workplan")).toHaveTextContent(
      "/Workplan?testSectionId=56",
    );
  });

  it("lands a page with no filter on Batch Workplan as it is", () => {
    landOn("/WorkplanByPanel", "/WorkplanByPanel");

    expect(screen.getByTestId("batch-workplan")).toHaveTextContent(
      /^\/Workplan$/,
    );
  });
});
