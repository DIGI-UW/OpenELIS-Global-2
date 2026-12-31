import {
  keepRowKey,
  placeOf,
  rowKey,
  withoutRow,
  withRowAt,
  withStoredIds,
} from "./rowKey";

describe("row bookkeeping (OGC-1821)", () => {
  test("a row keeps its key, and another row gets its own", () => {
    const first = {};
    const second = {};

    expect(rowKey(first)).toBe(rowKey(first));
    expect(rowKey(second)).not.toBe(rowKey(first));
  });

  test("a copy that stands for a row takes the row's key", () => {
    const row = { testId: "7" };

    const copy = keepRowKey(row, { ...row, id: 3 });

    expect(rowKey(copy)).toBe(rowKey(row));
  });

  test("removing a row moves every later row's entry up one place", () => {
    expect(withoutRow({ 0: "a", 1: "b", 2: "c" }, 0)).toEqual({
      0: "b",
      1: "c",
    });
    expect(withoutRow({ 0: "a", 1: "b", 2: "c" }, 1)).toEqual({
      0: "a",
      1: "c",
    });
    expect(withoutRow({ 0: "a", 2: "c" }, 1)).toEqual({ 0: "a", 1: "c" });
    expect(withoutRow(undefined, 0)).toBeUndefined();
  });

  test("a row is found at the place it holds now, and not once removed", () => {
    const first = {};
    const second = {};
    const copyOfSecond = keepRowKey(second, { ...second });
    const key = rowKey(second);

    expect(placeOf([first, second], key)).toBe(1);
    expect(placeOf([second], key)).toBe(0);
    expect(placeOf([first, copyOfSecond], key)).toBe(1);
    expect(placeOf([first], key)).toBe(-1);
    expect(placeOf(undefined, key)).toBe(-1);
  });

  test("inserting a row moves every entry from its place down one", () => {
    expect(withRowAt({ 0: "a", 1: "b" }, 1)).toEqual({ 0: "a", 2: "b" });
    expect(withRowAt({ 0: "a", 1: "b" }, 0)).toEqual({ 1: "a", 2: "b" });
    expect(withRowAt({ 0: "a", 1: "b" }, 2)).toEqual({ 0: "a", 1: "b" });
    expect(withRowAt(undefined, 0)).toBeUndefined();
  });

  test("a stored row keeps its own id when an edit makes it read like a later one", () => {
    const rows = [
      { id: 11, value: "-" },
      { id: 13, value: "-" },
    ];
    const stored = [
      { id: 11, value: "+", extra: "a" },
      { id: 13, value: "-", extra: "b" },
    ];

    const paired = withStoredIds(rows, stored, ["value"], ["id", "extra"]);

    expect(paired).toEqual([
      { id: 11, value: "-", extra: "a" },
      { id: 13, value: "-", extra: "b" },
    ]);
    expect(rowKey(paired[0])).toBe(rowKey(rows[0]));
  });

  test("a row the page added takes the ids of the unclaimed stored row that says the same", () => {
    const rows = [
      { id: null, value: "2" },
      { id: 10, value: "2" },
      { id: null, value: "3" },
    ];
    const stored = [
      { id: 10, value: "2" },
      { id: 21, value: "3" },
      { id: 20, value: "2" },
    ];

    const paired = withStoredIds(rows, stored, ["value"], ["id"]);

    expect(paired.map((row) => row.id)).toEqual([20, 10, 21]);
  });

  test("a row with no stored copy keeps the ids it had", () => {
    const rows = [
      { id: null, value: "9" },
      { id: 5, value: "1" },
    ];

    const paired = withStoredIds(
      rows,
      [{ id: 6, value: "8" }],
      ["value"],
      ["id"],
    );

    expect(paired).toEqual(rows);
    expect(withStoredIds(undefined, [], ["value"], ["id"])).toEqual([]);
  });
});
