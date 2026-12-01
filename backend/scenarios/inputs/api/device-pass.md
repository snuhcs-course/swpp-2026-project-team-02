# Calendar edits and reassessment device fixtures

Run against backend `9d275b5` or a compatible revision with signed reassessment.
If the Android checkout has an older backend, use a temporary copy of the pinned
backend. Run these commands from the repository root with `swpp` activated.

```bash
fixture_checkout=$(mktemp -d)
git archive 9d275b5 backend | tar -x -C "$fixture_checkout"
cp backend/scenarios/run_device_pass_fixture.py "$fixture_checkout/backend/scenarios/"
cd "$fixture_checkout/backend"
python -m scenarios.run_device_pass_fixture calendar --now 2026/11/30/15/00 \
  --request-log "$fixture_checkout/calendar.jsonl"
```

The fixture listens on loopback, port 8000 by default. The emulator reaches it
at `http://10.0.2.2:8000/api/v1`. Use a disposable emulator and set its
Korea-local date and time to match `--now` near 15:00. Choose the same date for
the plan start and an exam date at least twelve days later. In the examples
below, “today” means the fixture date. Create plans in the app to register both
the local snapshot and the backend plan under the app's own device token.

The fixture replaces generated study rows and model replies. The production
HTTP handlers validate and save batches, check preview signatures and serve
reloads. Each start creates fresh temporary storage. Keep optional request logs
in the temporary checkout. Restart the fixture and use fresh app data to repeat
a case from its starting state.

## Calendar edits

For both plans, enter study windows on today's weekday at 14:00–15:00 and
19:00–20:00. Keep the six other days empty for the outside-window case.
Create A and then B. A starts with today's 19:00–20:00 session and tomorrow's
18:00–18:30 and 19:30–20:00 sessions. B has a 19:00–20:00 study session
today and a 19:00–19:30 session tomorrow. A also retains an external
15:00–16:00 row inserted by the fixture. Leave that occurrence out of the
device calendar.

- **Outside-window fallback.** Start with A and B visible. Open the conflict
  between the two 19:00 sessions and auto-fix A's unreported row. At 15:00 the
  earlier study window has passed and B occupies the later one. Verify A skips
  15:00–16:00, then previews 16:00 at the fixture clock (or the first eligible
  quarter-hour after it if the emulator clock has advanced past 16:00). Apply
  once. In the log, look for one accepted batch with outside-window consent
  and no external-overlap consent, then reload and compare the saved time.
- **Early reports.** With fresh plans, report A's 19:00 row done early, then
  move it to 14:00 on the same date. In a separate fresh run, use a timed busy
  event in a disposable calendar spanning today through midnight, with
  tomorrow clear of phone events. Auto-fix an early-reported A row and verify
  the own-date no-fit outcome and the absence of a batch. A slot outside study
  hours is available tomorrow.
- **Two-plan confirmation.** Stage independent free destinations for A and B
  so that A dispatches first. Before confirming, run the `touch` command
  printed at launch. B's next batch hits the real stale-revision check and
  returns 409. Verify A's saved revision and B's unchanged revision on reload.
- **Removal reservation.** Use A's 18:00 row tomorrow for undo and its 19:30
  row for a same-plan move. An attempted placement in the pending row's 18:00
  slot must be blocked. Verify the full undo window despite the other move.
  Repeat the removal and allow expiry. Check the deletion request uses the
  latest revision and reload confirms the row is gone.

## Signed reassessment

Start the same command with `reassessment` instead of `calendar` and a fresh
log. Create one plan with study windows of 13:00–21:00 every day.
The fixture provides these study rows today:

| Row | Time | Report for the check |
| --- | --- | --- |
| study-1 | 13:00–13:30 | Missed |
| study-2 | 18:00–18:30 | Partly, 1% |
| study-3 | 19:00–19:30 | Done |

The plan also retains an external 17:00–18:00 row today and has nine
55-minute revisable rows on subsequent dates. In the early-report move
checks, study-2 can be moved to 14:00 today, and study-3 stays fixed.

Answer every reassessment question correctly. With all three reports in
place, the signed preview reduces the revisable total from 495 to 244 minutes.
It shortens several original intervals and empties one while preserving the
three reported rows and the external row. Check the outgoing report values
are 0, 1 and 30, confirm, reload, and request a remaining-work preview using
the revision returned by the signed commit. There is also room to edit the
exam date without affecting the fixture rows and to commit a remaining-work
preview. For a separate expiry run, add `--preview-ttl 10`, wait at least ten
seconds after receiving the preview, then confirm and check that the app
retains the answers and asks for a fresh preview.
