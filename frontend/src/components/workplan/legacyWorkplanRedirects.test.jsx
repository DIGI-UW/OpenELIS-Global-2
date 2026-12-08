import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { MemoryRouter, Route, Switch } from "react-router-dom";
import {
  LegacyWorkplanRedirect,
  legacyWorkplanRedirectTarget,
} from "./legacyWorkplanRedirects";

describe("legacyWorkplanRedirects", () => {
  it("sends every legacy path to the unified /Workplan route", () => {
    expect(legacyWorkplanRedirectTarget()).toBe("/Workplan");
  });

  it("renders a client redirect to /Workplan", () => {
    render(
      <MemoryRouter initialEntries={["/WorkplanByPanel"]}>
        <Switch>
          <Route path="/WorkplanByPanel" exact>
            <LegacyWorkplanRedirect />
          </Route>
          <Route path="/Workplan">
            <div data-testid="batch-workplan" />
          </Route>
        </Switch>
      </MemoryRouter>,
    );
    expect(screen.getByTestId("batch-workplan")).toBeInTheDocument();
  });
});
