import React from "react";
import { render } from "@testing-library/react";
import Sparkline from "./Sparkline";

describe("Sparkline", () => {
  it("renders a polyline once there are at least two points", () => {
    const { container } = render(<Sparkline points={[1, 2, 3]} />);
    expect(container.querySelector("svg")).not.toBeNull();
    expect(container.querySelectorAll("polyline")).toHaveLength(1);
  });

  it("renders nothing when fewer than two points are present", () => {
    const { container } = render(<Sparkline points={[5]} />);
    expect(container.querySelector("svg")).toBeNull();
  });

  it("renders nothing instead of crashing when a KPI carries no spark series", () => {
    // A KPI tile with a value but no history sends points={undefined};
    // the strip must not blow up.
    const { container } = render(<Sparkline points={undefined} />);
    expect(container.querySelector("svg")).toBeNull();
  });
});
