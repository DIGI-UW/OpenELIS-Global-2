import { describe, expect, it } from "vitest";
import { defaultPatientLayout } from "./defaultLayout";
import type { LayoutItem } from "./types";

const LEGACY_FIELDS = [
  "addrCity",
  "addrStreet",
  "addrCamp",
  "healthRegion",
  "healthDistrict",
];

const additionalInfo = (cp: Record<string, string | undefined>) =>
  defaultPatientLayout(cp).sections.find((s) => s.id === "additionalInfo")
    ?.items ?? [];

const visibleFieldIds = (items: LayoutItem[]) =>
  items
    .filter((item) => item.kind === "field" && item.visible)
    .map((item) => (item.kind === "field" ? item.id : null));

const visibleRowBreaksBeforeAddressSearch = (items: LayoutItem[]) => {
  const end = items.findIndex(
    (item) => item.kind === "field" && item.id === "addressSearch",
  );
  return items
    .slice(0, end)
    .filter((item) => item.kind === "rowBreak" && item.visible).length;
};

describe("defaultPatientLayout address block", () => {
  it("shows one row-break and no legacy field above the address search under the new hierarchy", () => {
    const items = additionalInfo({ USE_NEW_ADDRESS_HIERARCHY: "true" });

    expect(visibleRowBreaksBeforeAddressSearch(items)).toBe(1);
    LEGACY_FIELDS.forEach((id) =>
      expect(visibleFieldIds(items)).not.toContain(id),
    );
    expect(visibleFieldIds(items)).toEqual(
      expect.arrayContaining(["addressSearch", "addressHierarchy"]),
    );
  });

  it("shows the legacy fields and their row-breaks only when the new hierarchy is explicitly off", () => {
    const items = additionalInfo({ USE_NEW_ADDRESS_HIERARCHY: "false" });

    expect(visibleRowBreaksBeforeAddressSearch(items)).toBe(3);
    expect(visibleFieldIds(items)).toEqual(
      expect.arrayContaining(LEGACY_FIELDS),
    );
    expect(visibleFieldIds(items)).not.toContain("addressSearch");
  });

  it("keeps the legacy fields hidden while the setting has not loaded", () => {
    const items = additionalInfo({});

    expect(visibleRowBreaksBeforeAddressSearch(items)).toBe(1);
    LEGACY_FIELDS.forEach((id) =>
      expect(visibleFieldIds(items)).not.toContain(id),
    );
  });

  it("gives every field a unique id within its section", () => {
    defaultPatientLayout({
      USE_NEW_ADDRESS_HIERARCHY: "false",
      PATIENT_GPS_CAPTURE_ENABLED: "true",
      PATIENT_ALIAS_ENABLED: "true",
    }).sections.forEach((section) => {
      const ids = section.items
        .filter((item) => item.kind === "field")
        .map((item) => (item.kind === "field" ? item.id : null));
      expect(new Set(ids).size).toBe(ids.length);
    });
  });
});
