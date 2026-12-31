import React from "react";
import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { MemoryRouter, Route, Switch, useLocation } from "react-router-dom";
import { describe, expect, it } from "vitest";
import LegacyOrderEntryRedirect from "./LegacyOrderEntryRedirect";

const Landed = () => {
  const location = useLocation();
  return (
    <div data-testid="landed">{`${location.pathname}${location.search}`}</div>
  );
};

const open = (url) =>
  render(
    <MemoryRouter initialEntries={[url]}>
      <Switch>
        <Route
          path="/SamplePatientEntry"
          exact
          component={LegacyOrderEntryRedirect}
        />
        <Route component={Landed} />
      </Switch>
    </MemoryRouter>,
  );

// OGC-1239 A5: the legacy Add Order screen is gone; its address opens the
// order flow with what the link asked for.
describe("LegacyOrderEntryRedirect", () => {
  it.each([
    ["/SamplePatientEntry", "/order/clinical/enter"],
    [
      "/SamplePatientEntry?ID=QA1239-PH17",
      "/order/clinical/enter?externalOrder=QA1239-PH17",
    ],
    [
      "/SamplePatientEntry?ID=QA1239-PH17&labNumber=DEV01260000000000042&attemptAutoSave=true",
      "/order/clinical/enter?externalOrder=QA1239-PH17&labNo=DEV01260000000000042",
    ],
    ["/SamplePatientEntry?isEQA=true", "/order/clinical/enter?eqa=true"],
    [
      "/SamplePatientEntry?isEQA=true&cycleId=9&enrollmentId=3",
      "/order/clinical/enter?eqa=true&cycleId=9",
    ],
    ["/SamplePatientEntry?accessionNumber=DEV0126", "/order/clinical/enter"],
  ])("%s opens %s", (from, to) => {
    open(from);
    expect(screen.getByTestId("landed")).toHaveTextContent(to);
    expect(screen.getByTestId("landed").textContent).toBe(to);
  });
});
