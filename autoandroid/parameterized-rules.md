# Parameterized rules (local app groups)

Use the optional group-level fields `parameters` and `continuations` with ordinary rules. The upstream selector parser is unchanged. The only selector preprocessing is token expansion before compile/validation and execution identity comparison.

- `parameters.NAME = { type: "stringList", label: "Optional label", values: ["A", "B"] }`. In a predicate, `{{in:text:NAME}}` expands to a parenthesized OR of exact string comparisons. Supported attributes: text, desc, id, vid. An empty list never matches.
- `parameters.NAME = { type: "string", value: "OK" }`. `[text={{value:NAME}}]` expands to a safely quoted string literal.
- `continuations: [{from: 1, to: 2, timeoutMs: 5000}]` allows the target only after a successful source node click. Both use explicit clickNode actions and selectors. Receipt is single-use, local-only, same app/subscription/group/foreground epoch, bounded to 100–10000 ms. Existing preKeys remain unchanged.
- The group editor offers Settings and Edit rule; settings change only parameter data, never rewrite actions.
- Older LINE-specific formats are converted at parse time by an isolated compatibility adapter; no LINE checks exist in runtime or editor. User data does not belong in repository examples.
- New fields are AutoAndroid extensions; unmodified upstream GKD cannot execute their placeholders.

Merge maintenance: keep the parameter implementation, receipt gate, UI and migration adapter separate. Integration points: two optional model properties, parser decode, selector compilation and execution expansion, editor toggle, Android node action receipt. No selector-engine changes.
