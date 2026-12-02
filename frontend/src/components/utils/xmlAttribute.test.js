import { xmlAttribute } from "./xmlAttribute";

const attributeOf = (value) => {
  const xml = `<samples><sample collector='${xmlAttribute(value)}'/></samples>`;
  const parsed = new DOMParser().parseFromString(xml, "application/xml");
  expect(parsed.getElementsByTagName("parsererror")).toHaveLength(0);
  return parsed.getElementsByTagName("sample")[0].getAttribute("collector");
};

describe("xmlAttribute", () => {
  it("keeps laboratory text intact through an XML parse", () => {
    for (const text of [
      "N'Guessan",
      "prior <5",
      "Na & K",
      "onsite=yes",
      "Ékoué, réanalyse à 14h",
      ">1:64",
      "&lt; already escaped",
    ]) {
      expect(attributeOf(text)).toBe(text);
    }
  });

  it("escapes the characters a single-quoted attribute reserves", () => {
    expect(xmlAttribute("a'b<c&d")).toBe("a&apos;b&lt;c&amp;d");
  });

  it("writes a missing value as an empty attribute", () => {
    expect(xmlAttribute(undefined)).toBe("");
    expect(xmlAttribute(null)).toBe("");
    expect(xmlAttribute(0)).toBe("0");
  });
});
