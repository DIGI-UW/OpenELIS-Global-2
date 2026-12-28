/**
 * Bookkeeping for forms whose rows a user inserts and removes, such as a
 * reflex rule's conditions and actions or a calculation's operations
 * (OGC-1821). A row drawn under a key made from its place hands what its own
 * fields hold, such as text typed into its test search, to the row that moves
 * into that place; entries kept per place go to the wrong row the same way.
 */
const rowKeys = new WeakMap();
let lastRowKey = 0;

/** A React key that stays with a row object wherever the row moves. */
export const rowKey = (row) => {
  if (!rowKeys.has(row)) {
    lastRowKey += 1;
    rowKeys.set(row, `row-${lastRowKey}`);
  }
  return rowKeys.get(row);
};

/** Gives `copy` the key of `row`, for a copy that stands for the same row. */
export const keepRowKey = (row, copy) => {
  rowKeys.set(copy, rowKey(row));
  return copy;
};

/**
 * Entries kept per row place ({place: value}) with the row at `removed` taken
 * out and every row after it moved up one place, so each row keeps its own.
 */
export const withoutRow = (rows, removed) => {
  if (!rows) {
    return rows;
  }
  const shifted = {};
  Object.keys(rows).forEach((key) => {
    const place = Number(key);
    if (place < removed) {
      shifted[place] = rows[key];
    } else if (place > removed) {
      shifted[place - 1] = rows[key];
    }
  });
  return shifted;
};

/**
 * Entries kept per row place with a new row at `added`, which has none yet,
 * and every row from there moved down one place.
 */
export const withRowAt = (rows, added) => {
  if (!rows) {
    return rows;
  }
  const shifted = {};
  Object.keys(rows).forEach((key) => {
    const place = Number(key);
    shifted[place < added ? place : place + 1] = rows[key];
  });
  return shifted;
};
