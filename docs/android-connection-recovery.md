# Android connection recovery and calendar completion feedback

Follow-up to merged PR #27 and the recovery recommendations in issue #24.

## Request and recovery rules

- Track the conservative send boundary with OkHttp `requestHeadersStart`, preserving the
  client's existing event listener. Retry an I/O connection/TLS failure at most once only
  before this boundary. HTTP rejections and uncertain transmitted mutations are not retried.
- Before each live batch mutation, persist a guard for only that plan, including previously
  accepted results. A rejected or unsent plan remains usable; an uncertain mutation requires
  a verified reload. Failed local guard writes stop further requests.
- Recovery replaces the primary Apply action with **최신 계획 불러오기**. Reloading never
  resends the mutation. Compare the verified rows with staged changes, remove moves already
  applied, and retain the remaining proposal without a separate recalculation step.
- When all changes are already on the server, keep **적용하기** enabled to finish the flow.
  That final confirmation is local and sends no additional mutation.
- Reuse the existing error details dialog. Reload-required plans have the red recovery card,
  warning badge next to the delay clock and menu attention dot; successful reload clears them.

## Completion feedback

Completed operations return to the calendar with the same position, typography, check icon,
1.8-second hold and fade used for loading completion. Feedback is deferred while another route,
popup, drawer, preview or undo state obscures the calendar, then consumed once. Save failures,
cancellation, browsing and temporary preview edits do not publish success events. Successful
save retries do; deletion retains the existing undo interval before confirming completion.

## Reproduction and verification

The Demo debug-only `NetworkRecoveryDemoActivity` provides isolated in-memory plans and a
localhost server. Its three buttons reproduce pre-send retry success, exhausted pre-send
failure, and a lost response after server application. See the frontend README for the ADB
launch command. Live and release do not include this activity.

Validation on the final app changes:

- Demo debug unit tests: **1,178 passed**, no failures or skips.
- Live debug unit tests: **1,170 passed**, no failures or skips.
- Demo and Live debug APK builds succeeded; lint: **0 errors**, existing warnings retained.
- Android storage integration: **3 passed** using unmodified AndroidX AtomicFile.
- Latest Android UI regression run: **3 passed**, covering deferred one-time calendar return
  feedback, verified zero-change Apply/completion, and the existing loading/check lifecycle.
- Real local TLS tests cover pre-header handshake retry, its retry limit, and no replay after
  transmission for synchronous and cancellable request paths. HTTP 429 is not retried.

Windows JVM tests use a test-only atomic replacement adapter. AndroidX assumes POSIX
`File.renameTo` replacement semantics, which Windows does not provide. The adapter uses real
files, fsync and `Files.move(ATOMIC_MOVE, REPLACE_EXISTING)`, propagating failures without a
delete-first or non-atomic fallback. Production Android storage remains unchanged and is
separately checked on the emulator.

## AI comment scope

The existing icon displays the API's `agent_summary`; explaining *why* each topic received
its allocation remains a separate unimplemented requirement. This change does not introduce
allocation-rationale generation or new API fields. See [the rationale requirement](agent-comment-rationale.md).
