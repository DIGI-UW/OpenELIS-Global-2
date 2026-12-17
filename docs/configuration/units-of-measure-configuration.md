# Units of Measure Configuration

Units of measure are loaded from CSV files in
`configuration/backend/units-of-measure/`. They load before tests and result
components, so the `unitOfMeasure` column of a `tests` or `result-components`
file can name a unit that a file in this domain defines. The Import Catalog
(CSV) admin page (`/MasterListsPage/CatalogImport`) can preview and apply these
files too: a file whose name starts with `units-of-measure` is put in this
domain.

## File Format

```csv
name,description,code,ucumCode,type,active
mmol/L,Millimoles per litre,MMOLL,mmol/L,RESULT,Y
cfu/mL,Colony-forming units per millilitre,,{CFU}/mL,,
swab,Swabs,,,SAMPLE_COLLECTION,
```

### Required Column

- **name**: the unit as tests, result components and the screens show it, at
  most 26 characters. Spelling and case count: `mU/mL` and `MU/mL` are different
  units, so a file must spell a unit exactly as the catalog does to change it.

### Optional Columns

- **description**: at most 60 characters. A new unit without one takes its name.
- **code**: a local code, at most 20 characters, unique across units.
- **ucumCode**: the UCUM code, at most 40 characters.
- **type**: `RESULT` (the default) or `SAMPLE_COLLECTION`, or both separated by
  `|`. Every unit is offered for results. `SAMPLE_COLLECTION` also offers the
  unit for the collected quantity on the order's Collect step.
- **active**: `Y` (the default) or `N`.

## How Rows Are Matched

- A row whose `code` belongs to a unit updates that unit and gives it the row's
  name, so a file can rename a unit by its code.
- Otherwise a unit with exactly the row's name is updated.
- Otherwise a new unit is created.
- A row whose code belongs to one unit and whose name belongs to another is
  skipped.
- A row whose code an earlier line of the same file gave to another name is
  skipped with the reason `code 'X' is already used by line N for 'name'`.
  Renaming by code works from one file to the next, never inside one file.

Files in the folder load in name order, so a file that corrects or renames what
another file loaded must sort after it (`units-of-measure-2-renames.csv` after
`units-of-measure.csv`). On the Catalog import page, apply the correcting file
in a later import.

A blank cell leaves an existing unit's value as it is. Types are only added: a
unit already offered at sample collection stays offered when a later file lists
it as a result unit only, because orders may already record it.

## What Is Not Done Yet

`active=N` is stored, and the row's line warns that the unit lists do not hide
inactive units yet: the unit is still offered wherever units are chosen.

## Loading and Errors

Each row is loaded in its own transaction. A row with no name, an unknown type,
an `active` value other than Y or N, a value longer than its column (for example
`name is longer than 26 characters`), or a value the database refuses is skipped
with its line number and reason, and the other rows load. Each file ends with a
line such as:

```
SUMMARY file=units-of-measure.csv domain=units-of-measure created=2 updated=1 skipped=0
```

## Units Named by Tests

A `tests` row finds its unit by the exact name first, then by the name or the
description in any case, then by a name remembered on the Catalog import page. A
row whose `unitOfMeasure` matches no unit still loads, without that unit (an
existing test keeps the unit it has). Its line gets a warning naming the unit,
shown in the Catalog import preview and in the log, and the name waits under
"Needs your decision" on the Catalog import page, where it can be pointed at an
existing unit and remembered for the next load. Add the unit to a
`units-of-measure` file to have it created instead.

A `result-components` row whose unit is unknown is skipped, as before.

The `volume/configuration/backend/units-of-measure/example-units-of-measure.csv`
file defines the units the example `tests` files name that the default catalog
lacks.
