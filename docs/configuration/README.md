# Configuration Documentation

This directory contains detailed documentation for OpenELIS configuration files.

Concepts, catalogs, and defaults belong in these configuration files and their
application loaders. Liquibase handles schema changes and conversions of
existing historical records; do not add concept seeds to migrations. Imports
must be repeatable and preserve referenced identifiers and local customizations.
Verify fresh installation, reload, and upgrade behavior when moving a catalog.

## Available Configurations

### [Roles Configuration](roles-configuration.md)

Configure user roles with hierarchical relationships, permissions, and display
settings.

- **Location:** `configuration/backend/roles/`
- **Format:** CSV
- **Features:** Hierarchical roles, internationalization, role grouping

### [Dictionaries Configuration](dictionaries-configuration.md)

Configure dictionary entries for dropdowns and data validation.

- **Location:** `configuration/backend/dictionaries/`
- **Format:** CSV
- **Features:** Categories, LOINC codes, abbreviations, sorting

### [Questionnaires Configuration](questionnaires-configuration.md)

Configure FHIR Questionnaire resources for data collection forms.

- **Location:** `configuration/backend/questionnaires/`
- **Format:** JSON (FHIR R4)
- **Features:** FHIR-compliant questionnaires, automatic UUID assignment,
  checksum tracking

### [Address Hierarchy Configuration](address-hierarchy-configuration.md)

Configure hierarchical geographic/administrative divisions (e.g., Province →
District → Sub-District → Village).

- **Location:** `configuration/backend/address-hierarchy/`
- **Format:** CSV
- **Features:** Configurable hierarchy levels, parent-child relationships,
  backward compatible with Health Region/District

### [Units of Measure Configuration](units-of-measure-configuration.md)

Configure the units tests and result components name, before those load.

- **Location:** `configuration/backend/units-of-measure/`
- **Format:** CSV
- **Features:** name, description, code, UCUM code, result or sample collection
  use; a tests row naming an unknown unit warns on its line

### [Microbiology Reference Configuration](microbiology-reference-packages.md)

- **Locations:** `configuration/backend/microbiology-whonet-organisms/`,
  `microbiology-whonet-antibiotics/`, `microbiology-whonet-breakpoints/`,
  `microbiology-organisms/`, `microbiology-antimicrobials/`, and
  `microbiology-breakpoints/`
- **Format:** ordinary configuration CSVs, optionally installed from an
  independently published, deployment-pinned metadata package
- **Features:** shared catalog preview/apply/reload, source identities, local
  customization preservation, immutable inactive editions and exact boundaries

### Microbiology order routing

The existing `tests` CSV loader accepts `opensMicrobiologyCase` (Y/N),
`microbiologyCaseRole` (CULTURE, DIRECT or CASE), and `collectedInSets` (Y/N).
These are the same choices as the Test Catalog editor. A culture collected in
sets must also open a case and have the CULTURE role. Invalid combinations are
rejected; omitted or blank columns preserve existing administrator choices.

A deployment needs its specimen and test catalogs as well as the independently
pinned organism/antimicrobial/breakpoint package. The reference package does not
choose which tests a laboratory orders or which tests open cases. For example, a
deployment can include this row in `configuration/backend/tests/`, after its
Microbiology lab unit and Blood Culture specimen have been configured:

```csv
testName,testSection,sampleType,localCode,opensMicrobiologyCase,microbiologyCaseRole,collectedInSets
Blood culture,Microbiology,Blood Culture,BCULT,Y,CULTURE,Y
```

### Microbiology culture media

`configuration/backend/microbiology-media/*.csv` sets up culture media and the
culture defaults that each culture test uses. Each row links one medium to one
test. The loader runs at load order 370, after tests, sample types, and the
`Culture atmosphere` dictionary entries.

```csv
mediumName,category,units,trackLots,testCode,sampleTypeAbbrev,usageType,cultureDuration,cultureDurationUnit,cultureCheckIntervalHours,cultureLoopVolume,cultureAtmosphere,cultureTemperature
Blood agar,Culture media,plate,Y,BCULT,,PRIMARY,5,DAYS,24,,Aerobic,35
Blood agar,Culture media,plate,Y,UCULT,Urine,PRIMARY,24,HOURS,,1,Aerobic,35
Chocolate agar,Culture media,plate,N,CSFCULT,CSF,SECONDARY,48,HOURS,12,10,CO2,35
```

- `mediumName`: the inventory item. The loader matches an existing item by name,
  ignoring case, or creates one. It marks the item as a microbiology medium. A
  row that names an inactive item fails; reactivate the item in Inventory first.
- `category` and `units`: the item's category and units. `units` is required.
- `trackLots`: `Y` or `N`. The loader never creates lots. Receive lots in
  Inventory.
- `testCode`: the test's `localCode` from the tests CSV.
- `sampleTypeAbbrev`: optional. The `localAbbreviation` of a sample type that
  the test takes.
- `usageType`: `PRIMARY` or `SECONDARY`.
- `cultureDuration` with `cultureDurationUnit` (`HOURS`, `DAYS`, or `WEEKS`),
  `cultureCheckIntervalHours`, `cultureLoopVolume`, and `cultureTemperature`:
  optional. The limits of the culture media defaults in the Test Catalog apply.
- `cultureAtmosphere`: optional. The name of an active entry in the
  `Culture atmosphere` dictionary category.

A blank optional cell keeps the stored value, so a reload does not clear a value
that an administrator set. The loader writes a medium or a link only when a
value differs. A file loads whole or not at all. An inactive medium, an unknown
test, a sample type that the test does not take, an unknown or inactive
atmosphere, or an invalid culture default fails the file, and the error names
the line.

### Phrase library packages

`configuration/text-macro-packages/*.csv` loads a reviewed phrase package into
the phrase library. Columns: `package`, `version`, `code`, `expansion_text`,
`category`, `contexts` (context names separated by `|`) and an optional
`active`. A phrase the laboratory does not have is added as packaged, with the
package's name and version. A packaged phrase is refreshed to the package's text
and contexts; its active state stays as the laboratory set it. A local phrase
with the same code and category is kept, and the row is reported as skipped with
the reason. Nothing is deleted. Editing a packaged phrase makes it local, so a
later package does not change it. Core ships no package.

## How Configuration Loading Works

Configuration files are loaded automatically during application startup:

1. **Files are discovered** from:

   - Classpath: `src/main/resources/configuration/{domain}/*.csv`
   - Filesystem: `/var/lib/openelis-global/configuration/backend/{domain}/*.csv`
     (mapped from `./configuration/backend/{domain}/` in Docker)

2. **Checksums are tracked** to prevent reprocessing unchanged files

3. **Create or update** domain entries based on unique identifiers

4. **Examples are ignored** - Files in `examples/` subdirectories are not loaded

## Disabling Auto-loading

To disable automatic configuration loading, add to your properties file:

```properties
org.openelisglobal.configuration.autocreate=false
```

## Adding New Configuration Domains

To add a new configuration domain:

1. Create handler implementing `DomainConfigurationHandler`
2. Annotate with `@Component`
3. Implement `getDomainName()`, `getFileExtension()`, and
   `processConfiguration()`
4. Optionally override `getFileMatcher()` to return an Ant-style glob pattern
   (e.g., `*-levels.csv`) if the handler should only match a subset of files.
   The default is `*.{extension}`. When multiple handlers share a domain,
   handlers with lower `getLoadOrder()` claim matching files first; later
   handlers with broader patterns automatically skip already-claimed files.
5. Add documentation following the pattern in this directory

## See Also

- [CONTRIBUTING.md](../../CONTRIBUTING.md) - Contributing guidelines
- [README.md](../../README.md) - Project overview

### Microbiology environmental and surveillance configuration

Environmental observation types are packaged in
`src/main/resources/configuration/observation-history-types/`. The existing
observation-history-types loader imports them; installations can supply an
instance-specific CSV through the configuration directory.

Reporting track concepts use the existing dictionary loader and
`configuration/microbiology-reporting-tracks/default.csv`. This catalog has its
own configuration domain so an unrelated dictionary catalog cannot hide it.
`configuration/program-reporting-tracks/*.csv` assigns those configured tracks
to Programs, after dictionary and questionnaire loading. Its columns are
`programCode,reportingTrack` and the optional `showOnMicroCase`, `programName`
and `domain`; a track must be an active entry in the `Reporting track` category.
A blank track leaves the Program's track, and `showOnMicroCase` takes `true`,
`false` or blank (left as it is). A code that matches no Program creates one
when the row gives a `programName`, in its `domain` (`CLINICAL`, `ENVIRONMENTAL`
or `VECTOR`, default `CLINICAL`); without a name the code is left alone, and a
`programName` without a `programCode` stops the import. An existing Program
keeps its name and domain. Imports follow the normal configuration checksum and
reload behavior. Program administrators can also select the track in Program
management.

`configuration/microbiology-culture-purposes/*.csv` adds, renames and
deactivates culture purposes, with the columns
`code,displayName,displayKey,surveillanceUse,environmental,isActive,sortOrder`
(`displayKey` optional); `surveillanceUse` is one of `INCLUDE`,
`INCLUDE_TAGGED`, `SCREENING`, `SURVEY` or `EXCLUDE`.

These catalogs are configuration, not Liquibase seed data. The M8 migration only
changes storage and converts existing legacy case data.

Culture atmospheres, reading codes, quantities, and extension reasons are loaded
from `configuration/microbiology-cultures/default.csv` through the dictionary
importer. The former M4 concept seed changesets have been removed. Existing
entries retain their identifiers when the configuration is imported, and
site-specific entries are retained. Installations can override this catalog in
the `microbiology-cultures` configuration directory.

Container label presets now load from
`configuration/label-presets/microbiology.csv`, and the self-validation default
loads from `configuration/microbiology-settings/default.csv` through the
site-information importer. Both catalogs use `createOnly=true` to retain
existing administrator choices, including enabled self-validation protection. A
site configuration can set `createOnly=false` to update existing values. Their
former M3 and M7 seed changesets have been removed; upgrading does not delete
existing settings or labels.

The earlier patient-origin catalog also loads through configuration, from
`configuration/microbiology-patient-origins/default.csv`. Matching codes retain
their identifiers and existing WHONET mappings. The original migration checksum
remains explicitly accepted so existing installations upgrade without clearing
Liquibase checksums or recreating those concepts.

### Default susceptibility breakpoint edition

In **Admin → Microbiology reference data → Breakpoint standards**, open the
approved edition, activate it if needed, and select **Use as default**. This
preselects that edition for new susceptibility tests. Explicit selection of
another active standard remains possible; existing runs and repeat runs keep the
standard saved on the original run. Activation alone does not select a preferred
publisher.

The default uses existing site-information settings, loaded through
`microbiology-settings/*.csv`:

```csv
name,value,domainName,valueType,description,instructionKey,group,encrypted,createOnly
microbiologyDefaultBreakpointAuthority,EUCAST,resultConfiguration,text,Default breakpoint authority,,0,false,false
microbiologyDefaultBreakpointVersion,2026-2026.1,resultConfiguration,text,Default breakpoint edition,,0,false,false
```

Use the **exact imported version**, including the package revision. The example
selects the AMR reference package's 2026 EUCAST edition; it is a testing choice,
not a clinical policy recommendation. Configuration stores portable publisher
and edition names, not installation-specific identifiers. It does not activate
an edition. An administrator must approve activation before it can be used.

Built-in values are empty and `createOnly=true`, preserving administrator
choices. A deployment override with `createOnly=false` sets both values when
that file is imported; unchanged files are skipped on restart. If the pinned
edition is missing or inactive, OpenELIS warns and does not substitute another
publisher or year. Without a configured default, a single active edition is
selected automatically; multiple active editions require an explicit selection.
The older Java properties named `defaultBreakpointAuthority` and
`defaultBreakpointVersion` only support legacy runs without a saved standard;
they do not configure this default for new tests.

### AMR breakpoint indications

Breakpoint CSVs may include `clinical_context`. Blank retains unconditional
lookup; `NON_MENINGITIS` is the supported explicit indication. AST setup records
the indication selected from the clinical request and preserves it on the run,
repeat attempts, and issued report. A blood specimen does not imply this value.
Unknown indications are rejected. Context-specific rows never apply to an
unspecified run. Older package editions remain immutable and reload unchanged; a
new contextual dataset requires a new package version. New editions load
inactive and require activation and default selection in laboratory
administration.

### Outbound clinical-data delivery

See [outbound email and FHIR delivery](../upgrades/outbound-delivery.md) for
sender and recipient configuration, required transport security, and the review
of retained configuration and registrations when upgrading an existing site.
