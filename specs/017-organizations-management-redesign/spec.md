# Feature Specification: Organizations Management Redesign

**Branch:** `spec/017-organizations-management-redesign`
**Status:** Draft (PR 0 — Spec & Contract)

## 1. Overview

Redesign **Administration → Organizations Management** to provide a unified Test Catalog–style interface for managing the 4-level organizational hierarchy:

```
Region
└── District
    └── Facility
        └── Ward/Department/Unit
```

- **Relationships:** Strict one-to-one parent link at each level (`District → Region`, `Facility → District`, `Ward/Unit → Facility`).
- **Referral Lab:** Boolean flag (`isReferralLab`) on any `Facility`, not a separate entity type.
- **Source Tracking:** Every record tracks `source` (`LOCAL` or `HUB`). Hub-synced records have restricted editing and cannot be deleted.
- **Bulk Operations:** Multi-sheet `.xlsx` export, template download, validation/diff preview, confirmation, and error report download.

---

## 2. Constitutional & Technical Constraints

1. **Frontend UI:** Must use `@carbon/react` v1.15+, `@carbon/icons-react`, Formik + Yup, and `react-intl` (`frontend/src/languages/en.json` only). Tailwind CSS and `lucide-react` from the design mockup must **not** be used.
2. **Backend Architecture:** Strict 5-layer pattern (`Valueholder → DAO → Service → Controller → Form/DTO`), Java 21, Spring MVC 6.2.2, Jakarta Persistence (`jakarta.persistence.*`), HQL only (no native SQL).
3. **Database Migrations:** All schema/data changes via Liquibase XML in `src/main/resources/liquibase/3.5.x.x/` with `<rollback>`.
4. **Testing:** JUnit 4 + Mockito + ORM validation test (<5s) on backend; Vitest + Playwright on frontend.

---

## 3. Entity Metadata

| Entity | Required Fields | Optional Fields | Read-Only |
|---|---|---|---|
| **Region** | `code`, `name`, `isActive` | `description` | `source` (`LOCAL` \| `HUB`) |
| **District** | `code`, `name`, `regionCode`, `isActive` | `description` | `source` (`LOCAL` \| `HUB`) |
| **Facility** | `code`, `name`, `districtCode`, `facilityType`, `isActive` | `labType`, `isReferralLab`, `operationalPartner`, `address`, `contactPhone`, `contactEmail` | `source` (`LOCAL` \| `HUB`) |
| **Ward/Unit** | `code`, `name`, `facilityCode`, `isActive` | `unitType` | `source` (`LOCAL` \| `HUB`) |

---

## 4. API Contract

### CRUD & Drill-Down
- `GET/POST /api/organizations/regions` | `GET/PUT/DELETE /api/organizations/regions/{id}` | `GET /api/organizations/regions/{id}/districts`
- `GET/POST /api/organizations/districts` | `GET/PUT/DELETE /api/organizations/districts/{id}` | `GET /api/organizations/districts/{id}/facilities`
- `GET/POST /api/organizations/facilities` | `GET/PUT/DELETE /api/organizations/facilities/{id}` | `GET /api/organizations/facilities/{id}/units`
- `GET/POST /api/organizations/units` | `GET/PUT/DELETE /api/organizations/units/{id}`
- `GET /api/organizations/hierarchy` (full tree) & `GET /api/organizations/hierarchy/{type}/{id}` (subtree)

### Import / Export
- `GET /api/organizations/export` (supports query filters; returns `.xlsx` with sheets `Regions`, `Districts`, `Facilities`, `Wards_Units`)
- `GET /api/organizations/export/template` (empty `.xlsx` template with headers & instructions row)
- `POST /api/organizations/import/validate` (returns counts `new`/`updated`/`unchanged`/`errors` + row-level diffs & errors)
- `POST /api/organizations/import` (applies selected valid rows; returns result summary + error report download reference)

---

## 5. Hub Restrictions & Data Integrity

1. **Hub (`source = HUB`):**
   - `DELETE` returns `403 Forbidden` (or validation error); UI disables delete/deactivate.
   - Hub-managed identity/hierarchy fields (`code`, `name`, parent code) are locked on edit; only local operational fields (e.g., `isActive` or local flags if permitted) may be edited.
2. **Parent Deletion Guard:** Deleting a `Region`, `District`, or `Facility` with existing children is rejected unless children are reassigned/removed first.
3. **Migration:** Existing `organization` records are preserved, assigned `source = 'LOCAL'`, and assigned codes if missing.

---

## 6. Permissions

- `ORGANIZATIONS_VIEW`
- `ORGANIZATIONS_ADD`
- `ORGANIZATIONS_EDIT`
- `ORGANIZATIONS_DELETE`
- `ORGANIZATIONS_IMPORT`
- `ORGANIZATIONS_EXPORT`

