# Editor test documents

`new-file-profile.json` is the document the "new FILE profile" test types into
an empty draft, field by field, and then expects to be saved unchanged.

The editor's other tests read the Bridge's own example profiles from
`tools/openelis-analyzer-bridge/contracts/analyzer/v1/fixtures`. OpenELIS keeps
no copy of a Bridge profile; the submodule pin decides which ones are tested.
