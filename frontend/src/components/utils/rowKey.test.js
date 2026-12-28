import { keepRowKey, rowKey, withoutRow, withRowAt } from "./rowKey";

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

  test("inserting a row moves every entry from its place down one", () => {
    expect(withRowAt({ 0: "a", 1: "b" }, 1)).toEqual({ 0: "a", 2: "b" });
    expect(withRowAt({ 0: "a", 1: "b" }, 0)).toEqual({ 1: "a", 2: "b" });
    expect(withRowAt({ 0: "a", 1: "b" }, 2)).toEqual({ 0: "a", 1: "b" });
    expect(withRowAt(undefined, 0)).toBeUndefined();
  });
});
