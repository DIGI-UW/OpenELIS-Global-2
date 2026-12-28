import { keepRowKey, placeOf, rowKey, withoutRow, withRowAt } from "./rowKey";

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
});
