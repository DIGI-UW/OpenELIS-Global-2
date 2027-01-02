import {
  isCurrentMinute,
  isoDatePreset,
  isoTextToDisplayDate,
  loadPrintRows,
  printListQuery,
  toLocalDateTime,
} from "./batchWorkplanUtils";

describe("bench QC time", () => {
  const now = new Date(2026, 10, 25, 7, 26, 42);

  it("starts a typed time at its minute", () => {
    expect(toLocalDateTime("11/25/2026", "07:20", "en-US")).toBe(
      "2026-11-25T07:20:00",
    );
    expect(toLocalDateTime("25/11/2026", "07:26", "fr-FR")).toBe(
      "2026-11-25T07:26:00",
    );
  });

  it("is null while the date or the time is incomplete", () => {
    expect(toLocalDateTime("", "07:26", "en-US")).toBeNull();
    expect(toLocalDateTime("11/25/2026", "7:2", "en-US")).toBeNull();
  });

  it("tells the lab's current minute from any other", () => {
    expect(isCurrentMinute("11/25/2026", "07:26", "en-US", now)).toBe(true);
    expect(isCurrentMinute("11/25/2026", "07:25", "en-US", now)).toBe(false);
    expect(isCurrentMinute("11/24/2026", "07:26", "en-US", now)).toBe(false);
  });
});

describe("order date presets from the page address (OGC-1807)", () => {
  it("keeps a real yyyy-MM-dd date", () => {
    expect(isoDatePreset("2026-12-01")).toBe("2026-12-01");
  });

  it("drops what is not a real yyyy-MM-dd date", () => {
    expect(isoDatePreset("2026-13-45")).toBe("");
    expect(isoDatePreset("2026-02-30")).toBe("");
    expect(isoDatePreset("29/12/2026")).toBe("");
    expect(isoDatePreset("")).toBe("");
    expect(isoDatePreset(undefined)).toBe("");
  });

  it("shows a preset date in the site's format", () => {
    expect(isoTextToDisplayDate("2026-12-01", "en-US")).toBe("12/01/2026");
    expect(isoTextToDisplayDate("2026-12-01", "fr-FR")).toBe("01/12/2026");
    expect(isoTextToDisplayDate("", "fr-FR")).toBe("");
  });
});

describe("printed list rows (OGC-1807)", () => {
  const row = (analysisId, accessionNumber) => ({
    analysisId,
    accessionNumber,
  });

  it("keeps the list's filters, search and sort, not its page", () => {
    expect(
      printListQuery(
        "?page=3&pageSize=50&testSectionId=5&testSectionId=6&priority=STAT&search=hb&sort=priority&direction=DESC&other=x",
      ).toString(),
    ).toBe(
      "search=hb&testSectionId=5&testSectionId=6&priority=STAT&sort=priority&direction=DESC",
    );
  });

  it("reads every page of the filtered list in the list's order", async () => {
    const asked = [];
    const fetchPage = async (params) => {
      asked.push(params.toString());
      const page = Number(params.get("page"));
      const items = Array.from({ length: page < 3 ? 100 : 5 }, (_, i) =>
        row(String(page * 1000 + i), `B${page}`),
      );
      return { items, total: 205 };
    };

    const rows = await loadPrintRows("testSectionId=5", [], fetchPage);

    expect(asked).toEqual([
      "testSectionId=5&page=1&pageSize=100",
      "testSectionId=5&page=2&pageSize=100",
      "testSectionId=5&page=3&pageSize=100",
    ]);
    expect(rows).toHaveLength(205);
    expect(rows[0].analysisId).toBe("1000");
    expect(rows[204].analysisId).toBe("3004");
  });

  it("stops reading pages once the list is no longer wanted", async () => {
    let wanted = true;
    const asked = [];
    const fetchPage = async (params) => {
      asked.push(params.getAll("analysisId").length || params.get("page"));
      wanted = false;
      return { items: [row(String(asked.length), "A")], total: 300 };
    };

    expect(await loadPrintRows("", [], fetchPage, () => wanted)).toBeNull();
    expect(asked).toEqual(["1"]);

    wanted = true;
    asked.length = 0;
    const chosen = Array.from({ length: 150 }, (_, i) => String(i + 1));
    expect(await loadPrintRows("", chosen, fetchPage, () => wanted)).toBeNull();
    expect(asked).toEqual([100]);
  });

  it("lists a test once when the pool moves between pages", async () => {
    const fetchPage = async (params) =>
      params.get("page") === "1"
        ? { items: [row("1", "A"), row("2", "A")], total: 102 }
        : { items: [row("2", "A"), row("3", "B")], total: 102 };

    const rows = await loadPrintRows("", [], fetchPage);

    expect(rows.map((r) => r.analysisId)).toEqual(["1", "2", "3"]);
  });

  it("reads chosen tests in groups of 100, in lab number order", async () => {
    const chosen = Array.from({ length: 150 }, (_, i) => String(i + 1));
    const asked = [];
    const fetchPage = async (params) => {
      const ids = params.getAll("analysisId");
      asked.push({ ids: ids.length, page: params.get("page") });
      return {
        items: ids
          .filter((id) => id !== "7")
          .map((id) =>
            row(id, `L${String(200 - Number(id)).padStart(3, "0")}`),
          ),
        total: ids.length,
      };
    };

    const rows = await loadPrintRows("testSectionId=5", chosen, fetchPage);

    expect(asked).toEqual([
      { ids: 100, page: "1" },
      { ids: 50, page: "1" },
    ]);
    expect(rows).toHaveLength(149);
    expect(rows[0].analysisId).toBe("150");
    expect(rows[148].analysisId).toBe("1");
    expect(rows.some((r) => r.analysisId === "7")).toBe(false);
  });

  it("orders two tests of one lab number by their id", async () => {
    const fetchPage = async () => ({
      items: [row("10", "A1"), row("9", "A1"), row("2", "A0")],
      total: 3,
    });

    const rows = await loadPrintRows("", ["10", "9", "2"], fetchPage);

    expect(rows.map((r) => r.analysisId)).toEqual(["2", "9", "10"]);
  });

  it("gives nothing when any page fails, so no partial list prints", async () => {
    const fetchPage = async (params) =>
      params.get("page") === "2"
        ? undefined
        : { items: [row("1", "A")], total: 150 };

    expect(await loadPrintRows("", [], fetchPage)).toBeNull();
    expect(await loadPrintRows("", ["1"], async () => undefined)).toBeNull();
  });
});
