import React, { useEffect, useMemo, useRef, useState } from "react";
import { useIntl } from "react-intl";
import {
  Button,
  Checkbox,
  DismissibleTag,
  InlineLoading,
  Modal,
  Pagination,
  Search,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  Tag,
  TextInput,
} from "@carbon/react";
import { Search as SearchIcon } from "@carbon/icons-react";
import "./referenceSearch.scss";

export const FIELD_PAGE = 20;
export const DIALOG_PAGE = 50;
export const MIN_CHARS = 2;
export const WAIT_MS = 200;

const SYSTEM_NAMES = {
  "http://snomed.info/sct": "SNOMED CT",
  "http://loinc.org": "LOINC",
  "http://hl7.org/fhir/sid/icd-10": "ICD-10",
  "http://hl7.org/fhir/sid/icd-10-cm": "ICD-10-CM",
  "http://id.who.int/icd/release/11/mms": "ICD-11 MMS",
  "https://openconceptlab.org/orgs/CIEL/sources/CIEL": "CIEL",
};

/** The seen-here filter each field's dialog last used, for the session. */
const rememberedSeenOnly = new Map();

/** A code system's usual name, or the system as stored. */
export const systemName = (system) => SYSTEM_NAMES[system] || system || "";

/** What makes two picked items the same: the list entry, else the code, else the text. */
export const keyOf = (item) => {
  if (item.dictionaryId) {
    return `D${item.dictionaryId}`;
  }
  if (item.code) {
    return `C${item.system || ""}|${item.code}`;
  }
  return `T${(item.display || "").trim().toLowerCase()}`;
};

/** A search match as the field holds it once picked. */
export const toSelection = (match) => ({
  dictionaryId: match.dictionaryId,
  code: match.code || "",
  system: match.system || "",
  display: match.name,
});

const tagText = (item) =>
  item.code
    ? `${item.display} (${systemName(item.system)} ${item.code})`
    : item.display;

/**
 * Asks the server for one page of matches, 200 ms after the text last changed
 * and only from two characters on. An answer to anything but the latest
 * request is dropped. While a request waits, the last answer's rows stay, so
 * the dialog's table does not empty on every keystroke.
 */
const useServerSearch = (
  search,
  text,
  { page, pageSize, seenOnly, enabled },
) => {
  const trimmed = (text || "").trim();
  const key =
    enabled && trimmed.length >= MIN_CHARS
      ? JSON.stringify([trimmed, page, pageSize, seenOnly])
      : "";
  const [answer, setAnswer] = useState({
    key: "",
    status: "idle",
    matches: [],
    total: 0,
  });
  const searchRef = useRef(search);
  const latest = useRef("");

  useEffect(() => {
    searchRef.current = search;
  }, [search]);

  useEffect(() => {
    latest.current = key;
    if (!key) {
      return undefined;
    }
    const timer = setTimeout(() => {
      Promise.resolve()
        .then(() =>
          searchRef.current({ text: trimmed, page, pageSize, seenOnly }),
        )
        .then((result) => {
          if (latest.current === key) {
            setAnswer({
              key,
              status: "done",
              matches: Array.isArray(result?.matches) ? result.matches : [],
              total: Number(result?.total) || 0,
            });
          }
        })
        .catch(() => {
          if (latest.current === key) {
            setAnswer({ key, status: "error", matches: [], total: 0 });
          }
        });
    }, WAIT_MS);
    return () => clearTimeout(timer);
  }, [key, trimmed, page, pageSize, seenOnly]);

  if (!key) {
    return { status: "idle", matches: [], total: 0 };
  }
  return answer.key === key
    ? answer
    : { status: "loading", matches: answer.matches, total: answer.total };
};

const MatchDetail = ({ match }) => {
  const intl = useIntl();
  if (match.matchedOn === "CODE") {
    return intl.formatMessage(
      { id: "referenceSearch.matchedCode" },
      { system: systemName(match.system), code: match.matchedText },
    );
  }
  if (match.matchedOn === "SYNONYM") {
    return intl.formatMessage(
      { id: "referenceSearch.alsoCalled" },
      { name: match.matchedText },
    );
  }
  return null;
};

const Status = ({ result, text }) => {
  const intl = useIntl();
  if (result.status === "loading") {
    return (
      <InlineLoading
        className="reference-search__message"
        description={intl.formatMessage({ id: "referenceSearch.loading" })}
      />
    );
  }
  if (result.status === "error") {
    return (
      <p className="reference-search__message" role="alert">
        {intl.formatMessage({ id: "referenceSearch.unavailable" })}
      </p>
    );
  }
  if (result.status === "done" && result.matches.length === 0) {
    return (
      <p className="reference-search__message">
        {intl.formatMessage(
          { id: "referenceSearch.noMatches" },
          { text: text.trim() },
        )}
      </p>
    );
  }
  return null;
};

const ReferenceSearchDialog = ({
  id,
  heading,
  initialText,
  chosen,
  search,
  onAdd,
  onClose,
}) => {
  const intl = useIntl();
  const [text, setText] = useState(initialText);
  const [page, setPage] = useState(1);
  const [seenOnly, setSeenOnly] = useState(Boolean(rememberedSeenOnly.get(id)));
  const [checked, setChecked] = useState(() => new Map());
  const result = useServerSearch(search, text, {
    page: page - 1,
    pageSize: DIALOG_PAGE,
    seenOnly,
    enabled: true,
  });

  const toggle = (match, on) =>
    setChecked((prior) => {
      const next = new Map(prior);
      const selection = toSelection(match);
      if (on) {
        next.set(keyOf(selection), selection);
      } else {
        next.delete(keyOf(selection));
      }
      return next;
    });

  return (
    <Modal
      open
      size="lg"
      id={`${id}-dialog`}
      modalHeading={heading}
      primaryButtonText={intl.formatMessage(
        { id: "referenceSearch.addSelected" },
        { count: checked.size },
      )}
      secondaryButtonText={intl.formatMessage({ id: "label.button.cancel" })}
      primaryButtonDisabled={checked.size === 0}
      onRequestSubmit={() => onAdd([...checked.values()])}
      onRequestClose={onClose}
      onSecondarySubmit={onClose}
    >
      <Search
        id={`${id}-dialog-search`}
        size="lg"
        labelText={intl.formatMessage({ id: "referenceSearch.search" })}
        placeholder={intl.formatMessage({ id: "referenceSearch.search" })}
        value={text}
        onChange={(event) => {
          setText(event.target.value);
          setPage(1);
        }}
        data-modal-primary-focus
      />
      <Checkbox
        id={`${id}-dialog-seen`}
        labelText={intl.formatMessage({
          id: "referenceSearch.filter.seenHere",
        })}
        checked={seenOnly}
        onChange={(_, { checked: on }) => {
          rememberedSeenOnly.set(id, on);
          setSeenOnly(on);
          setPage(1);
        }}
      />
      <Status result={result} text={text} />
      {result.matches.length > 0 && (
        <>
          <p className="reference-search__count" aria-live="polite">
            {intl.formatMessage(
              { id: "referenceSearch.count" },
              { shown: result.matches.length, total: result.total },
            )}
          </p>
          <Table size="sm" useZebraStyles={false}>
            <TableHead>
              <TableRow>
                <TableHeader />
                <TableHeader>
                  {intl.formatMessage({ id: "referenceSearch.col.name" })}
                </TableHeader>
                <TableHeader>
                  {intl.formatMessage({ id: "referenceSearch.col.code" })}
                </TableHeader>
                <TableHeader>
                  {intl.formatMessage({ id: "referenceSearch.col.matched" })}
                </TableHeader>
                <TableHeader>
                  {intl.formatMessage({ id: "referenceSearch.col.seen" })}
                </TableHeader>
              </TableRow>
            </TableHead>
            <TableBody>
              {result.matches.map((match) => {
                const key = keyOf(toSelection(match));
                const held = chosen.has(key);
                return (
                  <TableRow key={key}>
                    <TableCell>
                      <Checkbox
                        id={`${id}-dialog-pick-${key}`}
                        labelText={match.name}
                        hideLabel
                        checked={held || checked.has(key)}
                        disabled={held}
                        onChange={(_, { checked: on }) => toggle(match, on)}
                      />
                    </TableCell>
                    <TableCell>{match.name}</TableCell>
                    <TableCell>
                      {match.code
                        ? `${systemName(match.system)} ${match.code}`
                        : ""}
                    </TableCell>
                    <TableCell>
                      <MatchDetail match={match} />
                    </TableCell>
                    <TableCell>
                      {match.seenCount > 0
                        ? intl.formatMessage(
                            { id: "referenceSearch.seenCount" },
                            { count: match.seenCount },
                          )
                        : intl.formatMessage({ id: "referenceSearch.notSeen" })}
                    </TableCell>
                  </TableRow>
                );
              })}
            </TableBody>
          </Table>
          {result.total > DIALOG_PAGE && (
            <Pagination
              page={page}
              pageSize={DIALOG_PAGE}
              pageSizes={[DIALOG_PAGE]}
              totalItems={result.total}
              onChange={({ page: next }) => setPage(next)}
            />
          )}
        </>
      )}
    </Modal>
  );
};

/**
 * Several items picked from a reference list held on the server (D-320):
 * typing two characters asks the server for the best 20 by name, synonym or
 * code; the list ends with "Search all {count} matches" when there are more,
 * which opens a dialog that pages through every match in 50s, with a "Seen
 * here in the last 12 months" filter, and adds the ticked rows. Picked items
 * show as tags. `search({text, page, pageSize, seenOnly})` resolves to
 * `{matches, total}`; each match is `{dictionaryId, name, code, system,
 * matchedOn, matchedText, seenCount}`, and each picked item `{dictionaryId,
 * code, system, display}`.
 */
const ReferenceSearch = ({
  id,
  labelText,
  helperText,
  dialogHeading,
  selected = [],
  onChange,
  search,
  disabled = false,
}) => {
  const intl = useIntl();
  const [text, setText] = useState("");
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(-1);
  const [dialogText, setDialogText] = useState(null);
  const field = useServerSearch(search, text, {
    page: 0,
    pageSize: FIELD_PAGE,
    seenOnly: false,
    enabled: !disabled,
  });
  const chosen = useMemo(() => new Set(selected.map(keyOf)), [selected]);
  const rows = field.status === "done" ? field.matches : [];
  const more = field.status === "done" && field.total > rows.length;
  const optionCount = rows.length + (more ? 1 : 0);
  const showMenu = open && text.trim().length >= MIN_CHARS;

  const add = (items) => {
    const keys = new Set(selected.map(keyOf));
    const next = [...selected];
    items.forEach((item) => {
      const key = keyOf(item);
      if (!keys.has(key)) {
        keys.add(key);
        next.push(item);
      }
    });
    onChange(next);
  };

  const pick = (match) => {
    add([toSelection(match)]);
    setText("");
    setOpen(false);
    setActive(-1);
  };

  const openDialog = () => {
    setDialogText(text);
    setOpen(false);
    setActive(-1);
  };

  const onKeyDown = (event) => {
    if (event.key === "ArrowDown") {
      event.preventDefault();
      setOpen(true);
      setActive((index) =>
        optionCount === 0 ? -1 : (index + 1) % optionCount,
      );
    } else if (event.key === "ArrowUp") {
      event.preventDefault();
      setActive((index) =>
        optionCount === 0 ? -1 : index <= 0 ? optionCount - 1 : index - 1,
      );
    } else if (event.key === "Enter") {
      event.preventDefault();
      if (showMenu && active >= 0 && active < rows.length) {
        pick(rows[active]);
      } else if (showMenu && active === rows.length && more) {
        openDialog();
      }
    } else if (event.key === "Escape") {
      setOpen(false);
      setActive(-1);
    }
  };

  const optionId = (index) => `${id}-option-${index}`;
  const removeLabel = (item) =>
    intl.formatMessage({ id: "searchableList.remove" }, { name: item.display });

  return (
    <div className="reference-search">
      <div className="reference-search__field">
        {!disabled && (
          <TextInput
            id={id}
            labelText={labelText}
            helperText={helperText}
            value={text}
            autoComplete="off"
            role="combobox"
            aria-autocomplete="list"
            aria-expanded={showMenu}
            aria-controls={`${id}-listbox`}
            aria-activedescendant={
              showMenu && active >= 0 ? optionId(active) : undefined
            }
            onChange={(event) => {
              setText(event.target.value);
              setOpen(true);
              setActive(-1);
            }}
            onKeyDown={onKeyDown}
            onBlur={() => setOpen(false)}
          />
        )}
        {disabled && (
          <p className="cds--label reference-search__label">{labelText}</p>
        )}
        {!disabled && (
          <Button
            kind="ghost"
            size="md"
            renderIcon={SearchIcon}
            className="reference-search__open"
            onClick={openDialog}
          >
            {intl.formatMessage({ id: "referenceSearch.search" })}
          </Button>
        )}
      </div>
      {showMenu && (
        <div className="reference-search__menu">
          <Status result={field} text={text} />
          {rows.length > 0 && (
            <ul role="listbox" id={`${id}-listbox`} aria-label={labelText}>
              {rows.map((match, index) => (
                <li
                  key={keyOf(toSelection(match))}
                  id={optionId(index)}
                  role="option"
                  aria-selected={index === active}
                  className={`reference-search__option${
                    index === active ? " reference-search__option--active" : ""
                  }${
                    chosen.has(keyOf(toSelection(match)))
                      ? " reference-search__option--chosen"
                      : ""
                  }`}
                  onMouseDown={(event) => {
                    event.preventDefault();
                    pick(match);
                  }}
                >
                  <span>{match.name}</span>
                  <span className="reference-search__detail">
                    <MatchDetail match={match} />
                  </span>
                </li>
              ))}
              {more && (
                <li
                  id={optionId(rows.length)}
                  role="option"
                  aria-selected={active === rows.length}
                  className={`reference-search__option reference-search__more${
                    active === rows.length
                      ? " reference-search__option--active"
                      : ""
                  }`}
                  onMouseDown={(event) => {
                    event.preventDefault();
                    openDialog();
                  }}
                >
                  {intl.formatMessage(
                    { id: "referenceSearch.searchAll" },
                    { count: field.total },
                  )}
                </li>
              )}
            </ul>
          )}
        </div>
      )}
      <div className="cds--visually-hidden" aria-live="polite">
        {showMenu && field.status === "done" && rows.length > 0
          ? intl.formatMessage(
              { id: "referenceSearch.count" },
              { shown: rows.length, total: field.total },
            )
          : ""}
      </div>
      {selected.length > 0 && (
        <div className="reference-search__selected">
          {selected.map((item) =>
            disabled ? (
              <Tag key={keyOf(item)} type="blue">
                {tagText(item)}
              </Tag>
            ) : (
              <DismissibleTag
                key={keyOf(item)}
                type="blue"
                text={tagText(item)}
                title={removeLabel(item)}
                dismissTooltipLabel={removeLabel(item)}
                onClose={() =>
                  onChange(
                    selected.filter((held) => keyOf(held) !== keyOf(item)),
                  )
                }
              />
            ),
          )}
        </div>
      )}
      {disabled && selected.length === 0 && (
        <p className="reference-search__none">
          {intl.formatMessage({ id: "referenceSearch.noneSelected" })}
        </p>
      )}
      {dialogText !== null && (
        <ReferenceSearchDialog
          id={id}
          heading={dialogHeading || labelText}
          initialText={dialogText}
          chosen={chosen}
          search={search}
          onAdd={(items) => {
            add(items);
            setDialogText(null);
            setText("");
          }}
          onClose={() => setDialogText(null)}
        />
      )}
    </div>
  );
};

export default ReferenceSearch;
