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

const sameText = (a, b) => String(a ?? "") === String(b ?? "");

/**
 * Gives each row on the page the `ids` of its stored copy after a save or a
 * switch. A row that already has an id is the stored row with that id and
 * takes that row's ids. Only a row the page added, which has no id yet, is
 * paired by what its `fields` say with a stored row no other row claims; the
 * server returns rows in its own order. Pairing every row by what it says gave
 * an edited row that now read like a later one that row's id, so two rows
 * carried one id and the next save failed with a server error (OGC-1821). A
 * row with no stored copy keeps the ids it had.
 */
export const withStoredIds = (rows, storedRows, fields, ids) => {
  const stored = storedRows || [];
  const storedById = new Map(
    stored.filter((row) => row.id != null).map((row) => [String(row.id), row]),
  );
  const storedOf = (row) =>
    row.id != null ? storedById.get(String(row.id)) : undefined;
  const claimed = new Set((rows || []).map(storedOf).filter(Boolean));
  const unpaired = stored.filter((row) => !claimed.has(row));
  return (rows || []).map((row) => {
    let match = storedOf(row);
    if (!match) {
      const at = unpaired.findIndex(
        (candidate) =>
          fields.every((field) => sameText(row[field], candidate[field])) &&
          (!row.componentId ||
            !candidate.componentId ||
            sameText(row.componentId, candidate.componentId)),
      );
      if (at < 0) {
        return row;
      }
      [match] = unpaired.splice(at, 1);
    }
    const paired = keepRowKey(row, { ...row });
    ids.forEach((id) => {
      paired[id] = match[id];
    });
    return paired;
  });
};

/**
 * The place the row with `key` holds now in `rows`, or -1 once it is gone. An
 * answer requested for a row is written at the row's place when it arrives,
 * since rows above it may have been inserted or removed meanwhile.
 */
export const placeOf = (rows, key) =>
  (rows || []).findIndex((row) => rowKey(row) === key);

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
