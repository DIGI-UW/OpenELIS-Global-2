# Calculated results use the builder's operation set

Calculated-result rules now use a bounded numeric and Boolean evaluator. The
server no longer executes JavaScript, and the editor no longer executes rule
text in the browser. There is no script fallback or database migration.

## Supported rules

The supported operations are decimal constants, numeric test results, patient
age in years, parentheses, `+`, `-`, `*`, `/`, `==`, `!=`, `>=`, `<=`, `&&`,
`||`, and the existing normal-range operations. Logical operators require
conditions; arithmetic requires numbers. Range operations must immediately
follow a test result. Rules are limited to 256 operations and an expression-tree
depth of 32. The editor no longer offers patient weight, which this calculation
path did not implement.

The existing result rounding, component/specimen selection, missing-operand and
missing-birth-date behavior remain in place.

## Normal-range checks in existing rules

Two things change for rules that use "Is With In Normal Range" or "Is Out Side
Normal Range". Stored rules follow the new behavior after the upgrade, without
being edited.

- **A range check counts as one condition.** Before, a rule such as "age is 60
  or more AND the result is outside the normal range" was true for every high
  result, at any age. Now both parts have to be true.
- **A value exactly on a limit is normal.** Before, with a range of 2 to 8, a
  result of 2 or 8 was both inside and outside the range. Now it is inside only,
  which is how reflex rules already treat it.

Review these active rules before upgrading:

- rules that join an "outside normal range" check with another condition
- rules that use "outside normal range" where a result can land exactly on a
  limit
- rules that put arithmetic directly next to a range check, such as `2 * result`
  followed by a range check. They were read in a way the builder did not show.
  They are now invalid, so they are skipped and logged until they are corrected.

Results that are already stored do not change until the rule runs again.

## Patient age

A calculation that uses the patient's age takes it on the date the specimen its
result is reported on was collected, or on the date the order was received when
no collection date is recorded. Before, it used the age on the day the
calculation ran. Results that are already stored do not change until the rule
runs again.

## Before adopting this change

Review any rules authored outside the standard builder. JavaScript calls,
assignments, arbitrary property access, and other operations outside the list
above are not supported. Replace these rules with supported operations before
using them. Do not add a script fallback to preserve an unsupported rule.

The backend rejects invalid rule saves and activation with HTTP 400. Invalid
stored rules and evaluations that produce a non-finite number are skipped and
logged with the calculation identifier. They do not overwrite an existing
result. Operators can still deactivate an invalid rule. Existing encrypted data,
installation keys, and stored result values are not migrated by this change.
