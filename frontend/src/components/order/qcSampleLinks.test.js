import { sentParentIndex, withoutSample } from "./qcSampleLinks";

const sample = (name, parentSampleIndex) => ({
  name,
  sampleTypeId: "7",
  ...(parentSampleIndex != null && {
    qcMetadata: { qcType: "DUPLICATE", parentSampleIndex },
  }),
});

describe("a QC sample's link to its parent", () => {
  it("still points at its parent after an earlier sample is removed", () => {
    // A, B, C and D, a field duplicate of B
    const samples = [sample("A"), sample("B"), sample("C"), sample("D", 1)];

    const left = withoutSample(samples, 0);

    expect(left.map((s) => s.name)).toEqual(["B", "C", "D"]);
    expect(left[2].qcMetadata.parentSampleIndex).toBe(0);
    expect(left[left[2].qcMetadata.parentSampleIndex].name).toBe("B");
  });

  it("is left alone when a later sample is removed", () => {
    const samples = [sample("A"), sample("B"), sample("D", 1), sample("C")];

    const left = withoutSample(samples, 3);

    expect(left[2]).toBe(samples[2]);
  });

  it("goes with its parent when the parent is removed", () => {
    const samples = [sample("A"), sample("B"), sample("D", 1), sample("C")];

    expect(withoutSample(samples, 1).map((s) => s.name)).toEqual(["A", "C"]);
  });

  it("is sent as the parent's position among the samples the save sends", () => {
    const untyped = { name: "draft", sampleTypeId: "" };
    const samples = [untyped, sample("B"), sample("D", 1)];

    expect(sentParentIndex(samples, 1)).toBe(0);
    expect(sentParentIndex(samples, 0)).toBeNull();
    expect(sentParentIndex(samples, undefined)).toBeNull();
  });
});
