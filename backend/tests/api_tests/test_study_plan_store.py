"""Stored exam-deadline and availability metadata kept beside each generated plan CSV."""
import hashlib
import json
import os
import tempfile
import unittest
from datetime import datetime
from pathlib import Path
from unittest.mock import patch

import study_plan_store
from schedule_adjuster.csv_io import parse_schedule_rows, render_schedule_csv
from study_plan_store import PLAN_PREFIX, PlanConflictError, PlanNotFoundError, PlanStorageError, StudyPlanStore

ROWS = [
    {"schedule_id": "study-1", "start_date": "2026/10/19/18/00",
     "end_date": "2026/10/19/19/00", "topic": "Functions"},
]
EXAM = datetime(2026, 10, 20, 22, 0)


class StoredExamDateTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.store = StudyPlanStore(self.root)
        self.csv = render_schedule_csv(parse_schedule_rows(ROWS))

    def paths(self, identifier):
        path = self.root / identifier.rsplit("/", 1)[1]
        return path, path.with_name(path.stem + ".meta.json")

    def files(self):
        return sorted(path.name for path in self.root.iterdir())

    def test_new_plan_keeps_exact_deadline_across_store_instances(self):
        identifier = self.store.create(self.csv, EXAM)
        csv_path, metadata = self.paths(identifier)
        self.assertEqual(csv_path.read_text(encoding="utf-8"), self.csv)
        self.assertEqual(metadata.read_text(encoding="utf-8"), '{"exam_date":"2026/10/20/22/00"}')
        snapshot = StudyPlanStore(self.root).snapshot(identifier)
        self.assertEqual(snapshot.exam_date, EXAM)
        self.assertIsNotNone(snapshot.metadata_digest)

    def test_listing_and_download_ignore_metadata_files(self):
        identifier = self.store.create(self.csv, EXAM)
        legacy = self.store.create(self.csv)
        (self.root / "study_plan_orphan.meta.json").write_text("{}", encoding="utf-8")
        self.assertCountEqual([plan["schedule_csv_file"] for plan in self.store.list_plans()],
                              [identifier, legacy])
        self.assertEqual(self.store.download(identifier.rsplit("/", 1)[1])[0], self.csv)

    def test_legacy_plan_has_no_deadline(self):
        identifier = self.store.create(self.csv)
        self.assertEqual(self.files(), [identifier.rsplit("/", 1)[1]])
        snapshot = self.store.snapshot(identifier)
        self.assertIsNone(snapshot.exam_date)
        self.assertIsNone(snapshot.metadata_digest)

    def test_delete_owned_plan_and_reject_an_update_from_a_predelete_snapshot(self):
        owner = StudyPlanStore.for_owner(self.root, "a" * 64)
        identifier = owner.create(self.csv, EXAM)
        snapshot = owner.snapshot(identifier)

        owner.delete(identifier)

        self.assertEqual(list(owner.directory.iterdir()), [])
        with self.assertRaises(PlanNotFoundError):
            owner.delete(identifier)
        with self.assertRaises(PlanNotFoundError):
            owner.update(snapshot, self.csv)
        self.assertEqual(list(owner.directory.iterdir()), [])

    def test_delete_cannot_remove_another_owners_plan(self):
        owner = StudyPlanStore.for_owner(self.root, "a" * 64)
        other = StudyPlanStore.for_owner(self.root, "b" * 64)
        identifier = owner.create(self.csv, EXAM)
        before = {path.name: path.read_bytes() for path in owner.directory.iterdir()}

        with self.assertRaises(PlanNotFoundError):
            other.delete(identifier)

        self.assertEqual({path.name: path.read_bytes() for path in owner.directory.iterdir()}, before)

    def test_delete_rejects_a_malformed_filename_like_download(self):
        filename = "../study_plan_deadbeef.csv"
        with self.assertRaises(FileNotFoundError) as download:
            self.store.download(filename)
        with self.assertRaisesRegex(FileNotFoundError, str(download.exception)):
            self.store.delete(PLAN_PREFIX + filename)

    def test_retry_cleans_metadata_after_an_interrupted_delete(self):
        identifier = self.store.create(self.csv, EXAM)
        csv_path, metadata = self.paths(identifier)
        unlink = Path.unlink

        def fail_sidecar(path, *args, **kwargs):
            if path == metadata:
                raise PermissionError("metadata temporarily unavailable")
            return unlink(path, *args, **kwargs)

        with patch.object(Path, "unlink", fail_sidecar), self.assertRaises(PlanStorageError):
            self.store.delete(identifier)
        self.assertFalse(csv_path.exists())
        self.assertTrue(metadata.exists())

        with self.assertRaises(PlanNotFoundError):
            self.store.delete(identifier)
        self.assertFalse(metadata.exists())

    def test_present_but_damaged_metadata_is_a_storage_failure(self):
        identifier = self.store.create(self.csv, EXAM)
        csv_path, metadata = self.paths(identifier)
        damaged = {
            "not json": b"{",
            "not utf-8": b"\xff\xfe",
            "not an object": b'["2026/10/20/22/00"]',
            "extra key": b'{"exam_date":"2026/10/20/22/00","x":1}',
            "wrong type": b'{"exam_date":202610202200}',
            "null": b'{"exam_date":null}',
            "invalid timestamp": b'{"exam_date":"2026/13/20/22/00"}',
            "non-canonical": b'{"exam_date":"2026/10/20/22/0"}',
        }
        for label, content in damaged.items():
            with self.subTest(label):
                metadata.write_bytes(content)
                with self.assertRaises(PlanStorageError):
                    self.store.snapshot(identifier)
                self.assertEqual(metadata.read_bytes(), content)
                self.assertEqual(csv_path.read_text(encoding="utf-8"), self.csv)

    def test_unreadable_metadata_is_not_treated_as_missing(self):
        identifier = self.store.create(self.csv, EXAM)
        _, metadata = self.paths(identifier)
        original_read = Path.read_bytes

        def deny_metadata(path):
            if path == metadata:
                raise PermissionError("denied")
            return original_read(path)

        with patch.object(Path, "read_bytes", deny_metadata), self.assertRaises(PlanStorageError):
            self.store.snapshot(identifier)

    def test_metadata_write_failure_publishes_no_plan(self):
        real_replace = os.replace

        def fail_metadata(source, target):
            if str(target).endswith(".meta.json"):
                raise PermissionError("locked")
            return real_replace(source, target)

        with patch("study_plan_store.os.replace", fail_metadata), self.assertRaises(PlanStorageError):
            self.store.create(self.csv, EXAM)
        self.assertEqual(self.files(), [])

    def test_csv_publication_failure_removes_its_metadata(self):
        real_replace = os.replace

        def fail_csv(source, target):
            if str(target).endswith(".csv"):
                raise PermissionError("locked")
            return real_replace(source, target)

        with patch("study_plan_store.os.replace", fail_csv), self.assertRaises(PlanStorageError):
            self.store.create(self.csv, EXAM)
        self.assertEqual(self.files(), [])
        self.assertEqual(self.store.list_plans(), [])

    def test_update_preserves_metadata_bytes(self):
        identifier = self.store.create(self.csv, EXAM)
        csv_path, metadata = self.paths(identifier)
        before = metadata.read_bytes()
        snapshot = self.store.snapshot(identifier)
        self.store.update(snapshot, "schedule_id,start_date,end_date,topic\n")
        self.assertEqual(metadata.read_bytes(), before)
        self.assertEqual(csv_path.read_text(encoding="utf-8"), "schedule_id,start_date,end_date,topic\n")

    def test_metadata_change_or_removal_after_snapshot_is_a_conflict(self):
        changes = {
            "changed": lambda metadata: metadata.write_text('{"exam_date":"2026/12/31/23/00"}', encoding="utf-8"),
            "removed": lambda metadata: metadata.unlink(),
        }
        for label, change in changes.items():
            with self.subTest(label):
                identifier = self.store.create(self.csv, EXAM)
                csv_path, metadata = self.paths(identifier)
                snapshot = self.store.snapshot(identifier)
                change(metadata)
                after_change = metadata.read_bytes() if metadata.exists() else None
                with self.assertRaises(PlanConflictError):
                    self.store.update(snapshot, "schedule_id,start_date,end_date,topic\n")
                self.assertEqual(csv_path.read_text(encoding="utf-8"), self.csv)
                self.assertEqual(metadata.read_bytes() if metadata.exists() else None, after_change)

    def test_metadata_added_to_legacy_plan_after_snapshot_is_a_conflict(self):
        identifier = self.store.create(self.csv)
        csv_path, metadata = self.paths(identifier)
        snapshot = self.store.snapshot(identifier)
        metadata.write_text('{"exam_date":"2026/10/20/22/00"}', encoding="utf-8")
        with self.assertRaises(PlanConflictError):
            self.store.update(snapshot, "schedule_id,start_date,end_date,topic\n")
        self.assertEqual(csv_path.read_text(encoding="utf-8"), self.csv)

    def test_pruning_removes_metadata_only_with_its_csv(self):
        with patch.object(study_plan_store, "MAX_STUDY_PLAN_CSV_FILES", 2):
            first = self.store.create(self.csv, EXAM)
            second = self.store.create(self.csv, EXAM)
            unrelated = self.root / "unrelated.meta.json"
            unrelated.write_text("{}", encoding="utf-8")
            first_csv, first_meta = self.paths(first)
            os.utime(first_csv, ns=(1, 1))
            third = self.store.create(self.csv, EXAM)
        self.assertFalse(first_csv.exists())
        self.assertFalse(first_meta.exists())
        for identifier in (second, third):
            for path in self.paths(identifier):
                self.assertTrue(path.exists(), path)
        self.assertTrue(unrelated.exists())

    def test_failed_csv_pruning_keeps_that_plans_metadata(self):
        with patch.object(study_plan_store, "MAX_STUDY_PLAN_CSV_FILES", 1):
            first = self.store.create(self.csv, EXAM)
            first_csv, first_meta = self.paths(first)
            os.utime(first_csv, ns=(1, 1))
            real_unlink = Path.unlink

            def refuse_csv(path, missing_ok=False):
                if path == first_csv:
                    raise PermissionError("in use")
                return real_unlink(path, missing_ok=missing_ok)

            with patch.object(Path, "unlink", refuse_csv):
                self.store.create(self.csv, EXAM)
        self.assertTrue(first_csv.exists())
        self.assertEqual(self.store.snapshot(first).exam_date, EXAM)


PREPARATION = datetime(2026, 10, 12, 0, 0)
CONTEXT = {"weekly_availability": {"monday": [{"start": "23:00", "duration_minutes": 90}],
                                   "tuesday": [{"start": "08:00", "end": "09:00"}, {"start": "19:00", "end": "20:00"}]},
           "availability_overrides": {"2026/10/12": {}, "2026/10/19": {"sunday": [{"start": "20:00",
                                                                                     "duration_minutes": 30}]}}}


class RetainedContextMetadataTests(unittest.TestCase):
    """Version-2 sidecars keep each plan's accepted availability context."""

    def setUp(self):
        from study_availability import parse_availability_context
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.store = StudyPlanStore(self.root)
        self.csv = render_schedule_csv(parse_schedule_rows(ROWS))
        self.context = parse_availability_context(CONTEXT)

    def create(self, context=None):
        return self.store.create(self.csv, EXAM, preparation_start=PREPARATION, availability=context or self.context)

    def metadata(self, identifier):
        return self.root / (Path(identifier.rsplit("/", 1)[1]).stem + ".meta.json")

    def test_context_round_trips_across_store_instances_in_canonical_form(self):
        identifier = self.create()
        record = json.loads(self.metadata(identifier).read_text(encoding="utf-8"))
        self.assertEqual((record["version"], record["exam_date"], record["preparation_start"]),
                         (2, "2026/10/20/22/00", "2026/10/12/00/00"))
        self.assertEqual(record["availability_snapshot"]["weekly_availability"]["tuesday"],
                         [{"start": "08:00", "duration_minutes": 60}, {"start": "19:00", "duration_minutes": 60}])
        self.assertEqual(record["availability_snapshot"]["availability_overrides"]["2026/10/12"],
                         {day: [] for day in ("monday", "tuesday", "wednesday", "thursday",
                                              "friday", "saturday", "sunday")})
        snapshot = StudyPlanStore(self.root).snapshot(identifier)
        self.assertEqual((snapshot.exam_date, snapshot.preparation_start, snapshot.availability),
                         (EXAM, PREPARATION, self.context))
        listed = StudyPlanStore(self.root).list_plans(identifier)[0]["availability_snapshot"]
        self.assertEqual(listed["weekly_availability"]["monday"],
                         [{"start": "23:00", "duration_minutes": 90, "end": "00:30"}])

    def test_each_plan_keeps_its_own_context(self):
        from study_availability import parse_availability_context
        first = self.create()
        second = self.create(parse_availability_context({"friday": [{"start": "07:00", "duration_minutes": 30}]}))
        self.assertEqual(self.store.snapshot(first).availability, self.context)
        self.assertNotEqual(self.store.snapshot(second).availability, self.context)

    def test_damaged_context_blocks_mutation_but_not_listing_or_download(self):
        identifier = self.create()
        metadata = self.metadata(identifier)
        valid = json.loads(metadata.read_text(encoding="utf-8"))
        damaged = {
            "unknown version": {**valid, "version": 3},
            "boolean version": {**valid, "version": True},
            "missing preparation": {k: v for k, v in valid.items() if k != "preparation_start"},
            "preparation after exam": {**valid, "preparation_start": "2026/10/21/00/00"},
            "null context": {**valid, "availability_snapshot": None},
            "missing overrides": {**valid, "availability_snapshot": {
                "weekly_availability": valid["availability_snapshot"]["weekly_availability"]}},
            "overlapping windows": {**valid, "availability_snapshot": {
                "weekly_availability": {"monday": [{"start": "23:00", "duration_minutes": 90}],
                                        "tuesday": [{"start": "00:15", "duration_minutes": 30}]},
                "availability_overrides": {}}},
            "non-Monday override": {**valid, "availability_snapshot": {
                "weekly_availability": {}, "availability_overrides": {"2026/10/13": {}}}},
        }
        for label, record in damaged.items():
            with self.subTest(label):
                content = json.dumps(record).encode()
                metadata.write_bytes(content)
                with self.assertRaises(PlanStorageError):
                    self.store.snapshot(identifier)
                item = self.store.list_plans(identifier)[0]
                self.assertNotIn("availability_snapshot", item)
                self.assertEqual(self.store.download(identifier.rsplit("/", 1)[1])[0], self.csv)
                self.assertEqual(metadata.read_bytes(), content)

    def test_exam_only_and_csv_only_plans_are_read_without_backfill(self):
        exam_only = self.store.create(self.csv, EXAM)
        csv_only = self.store.create(self.csv)
        before = self.metadata(exam_only).read_bytes()
        snapshot = self.store.snapshot(exam_only)
        self.assertEqual((snapshot.preparation_start, snapshot.availability), (None, None))
        self.store.update(snapshot, self.csv)
        for item in self.store.list_plans():
            self.assertNotIn("availability_snapshot", item)
        self.assertEqual(self.metadata(exam_only).read_bytes(), before)
        self.assertFalse(self.metadata(csv_only).exists())

    def test_failed_context_save_publishes_no_plan(self):
        real_replace = os.replace

        def fail_metadata(source, target):
            if str(target).endswith(".meta.json"):
                raise PermissionError("locked")
            return real_replace(source, target)

        with patch("study_plan_store.os.replace", fail_metadata), self.assertRaises(PlanStorageError):
            self.create()
        self.assertEqual(list(self.root.iterdir()), [])

    def test_context_change_after_snapshot_is_a_conflict(self):
        identifier = self.create()
        snapshot = self.store.snapshot(identifier)
        metadata = self.metadata(identifier)
        record = json.loads(metadata.read_text(encoding="utf-8"))
        record["availability_snapshot"]["availability_overrides"] = {}
        metadata.write_text(json.dumps(record), encoding="utf-8")
        changed = metadata.read_bytes()
        with self.assertRaises(PlanConflictError):
            self.store.update(snapshot, "schedule_id,start_date,end_date,topic\n")
        self.assertEqual(self.store.download(identifier.rsplit("/", 1)[1])[0], self.csv)
        self.assertEqual(metadata.read_bytes(), changed)



class OwnerStoreTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.csv = render_schedule_csv(parse_schedule_rows(ROWS))

    def test_owner_plans_live_in_a_hashed_directory_with_unchanged_identifiers(self):
        token = "5e" * 32
        store = StudyPlanStore.for_owner(self.root, token)
        identifier = store.create(self.csv, EXAM)
        digest = study_plan_store.owner_digest(token)
        self.assertEqual(digest, hashlib.sha256(token.encode("ascii")).hexdigest())
        self.assertEqual([path.name for path in self.root.iterdir()], [digest])
        self.assertTrue(identifier.startswith("license_planner/output/study_plan_"))
        self.assertTrue((self.root / digest / identifier.rsplit("/", 1)[1]).is_file())
        # The unscoped root store never reads into owner directories.
        self.assertEqual(StudyPlanStore(self.root).list_plans(), [])

    def test_tokens_outside_the_exact_format_have_no_owner(self):
        for token in ("", "5E" * 32, "5e" * 31, "5e" * 33, "../" + "5e" * 31, None):
            with self.subTest(token=token), self.assertRaises(ValueError):
                StudyPlanStore.for_owner(self.root, token)

    def test_owner_directory_that_is_not_a_directory_is_a_storage_error(self):
        token = "6f" * 32
        (self.root / study_plan_store.owner_digest(token)).write_text("not a directory", encoding="utf-8")
        store = StudyPlanStore.for_owner(self.root, token)
        for operation in (store.list_plans, lambda: store.create(self.csv, EXAM)):
            with self.assertRaises(PlanStorageError):
                operation()


if __name__ == "__main__":
    unittest.main()


class SimulatedCrash(Exception):
    """Stops a publication at one step, leaving files as a process crash would."""


class ContextPublicationTests(unittest.TestCase):
    """Rows and sidecar published together through a durable intent."""

    def setUp(self):
        from study_availability import parse_availability_context
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.store = StudyPlanStore(self.root)
        self.context = parse_availability_context({"monday": [{"start": "18:00", "duration_minutes": 120}]})
        self.csv = render_schedule_csv(parse_schedule_rows(ROWS))
        self.identifier = self.store.create(self.csv, EXAM, preparation_start=datetime(2026, 10, 1),
                                            availability=self.context, certification_id="computer_specialist_level_2")
        self.path = self.root / self.identifier.rsplit("/", 1)[1]
        self.metadata = self.path.with_name(self.path.stem + ".meta.json")
        self.new_csv = self.csv.replace("19/00", "19/30")
        self.new_metadata = study_plan_store.metadata_record(
            datetime(2026, 10, 25, 0, 0), datetime(2026, 10, 1), self.context, "computer_specialist_level_2")

    def state(self):
        return self.path.read_bytes(), self.metadata.read_bytes()

    def new_state(self):
        return self.new_csv.encode(), self.new_metadata.encode()

    def crash_on_replace(self, number):
        """Let ``number - 1`` renames succeed, then stop; renames are intent, sidecar, CSV."""
        real, calls = os.replace, []

        def replace(source, target):
            calls.append(target)
            if len(calls) == number:
                raise SimulatedCrash()
            return real(source, target)
        return patch.object(study_plan_store.os, "replace", replace)

    def publish(self):
        return self.store.update_with_context(self.store.snapshot(self.identifier), self.new_csv, self.new_metadata)

    def test_revision_is_content_derived_and_stable_across_store_instances(self):
        first = self.store.snapshot(self.identifier).revision
        self.assertEqual(first, study_plan_store.plan_revision(*self.state()))
        self.assertEqual(StudyPlanStore(self.root).snapshot(self.identifier).revision, first)
        self.assertEqual(StudyPlanStore(self.root).list_plans(self.identifier)[0]["revision"], first)

    def test_context_only_change_changes_the_revision_and_keeps_the_sidecar_shape(self):
        snapshot = self.store.snapshot(self.identifier)
        revision = self.store.update_with_context(snapshot, self.csv, self.new_metadata)
        self.assertNotEqual(revision, snapshot.revision)
        self.assertEqual(self.store.snapshot(self.identifier).revision, revision)
        record = json.loads(self.metadata.read_text(encoding="utf-8"))
        self.assertEqual(list(record), ["version", "exam_date", "preparation_start", "availability_snapshot",
                                        "certification_id"])
        self.assertEqual(record["exam_date"], "2026/10/25/00/00")
        item = self.store.list_plans(self.identifier)[0]
        self.assertEqual((item["exam_date"], item["preparation_start"]), ("2026/10/25/00/00", "2026/10/01/00/00"))

    def test_successful_publication_leaves_no_intent_or_stage(self):
        self.publish()
        self.assertEqual(self.state(), self.new_state())
        self.assertEqual(sorted(p.name for p in self.root.iterdir()), sorted([self.path.name, self.metadata.name]))

    def test_identical_rows_keep_the_revision(self):
        snapshot = self.store.snapshot(self.identifier)
        self.assertEqual(self.store.update(snapshot, self.csv), snapshot.revision)

    def test_interruption_before_the_intent_keeps_the_old_pair(self):
        before = self.state()
        old_revision = self.store.snapshot(self.identifier).revision
        with self.crash_on_replace(1), self.assertRaises(SimulatedCrash):
            self.publish()
        # A crash leaves stray stages; they are neither listed nor applied.
        (self.root / f"{self.path.stem}.csv.leftover.stage").write_bytes(self.new_csv.encode())
        fresh = StudyPlanStore(self.root)
        self.assertEqual(self.state(), before)
        self.assertEqual(fresh.snapshot(self.identifier).revision, old_revision)
        self.assertEqual([item["schedule_csv_file"] for item in fresh.list_plans()], [self.identifier])

    def test_interruption_after_the_intent_or_either_rename_rolls_forward(self):
        for number, label in ((2, "after intent"), (3, "after sidecar rename")):
            with self.subTest(label):
                self.setUp()
                with self.crash_on_replace(number), self.assertRaises(SimulatedCrash):
                    self.publish()
                self.assertTrue(self.path.with_name(self.path.stem + ".commit.json").exists())
                fresh = StudyPlanStore(self.root)
                self.assertEqual(fresh.snapshot(self.identifier).revision,
                                 study_plan_store.plan_revision(*self.new_state()))
                self.assertEqual(self.state(), self.new_state())
                self.assertEqual(sorted(p.name for p in self.root.iterdir()),
                                 sorted([self.path.name, self.metadata.name]))

    def test_interruption_around_intent_cleanup_reads_the_complete_pair(self):
        real_unlink = Path.unlink

        def unlink(path, missing_ok=False):
            if path.name.endswith(".commit.json"):
                raise SimulatedCrash()
            return real_unlink(path, missing_ok=missing_ok)
        with patch.object(Path, "unlink", unlink), self.assertRaises(SimulatedCrash):
            self.publish()
        # Both targets already match the intent; recovery only removes it.
        for read in (lambda s: s.snapshot(self.identifier), lambda s: s.list_plans(),
                     lambda s: s.download(self.path.name)):
            self.assertIsNotNone(read(StudyPlanStore(self.root)))
        self.assertEqual(self.state(), self.new_state())
        self.assertFalse(self.path.with_name(self.path.stem + ".commit.json").exists())
        # After the intent is gone a later commit from the old revision conflicts.
        with self.assertRaises(PlanConflictError):
            self.store.update_with_context(
                study_plan_store.PlanSnapshot(self.identifier, b"", (), revision="stale"), self.csv, self.new_metadata)

    def test_lost_success_response_is_visible_on_readback(self):
        revision = self.publish()
        item = StudyPlanStore(self.root).list_plans(self.identifier)[0]
        self.assertEqual((item["revision"], item["exam_date"]), (revision, "2026/10/25/00/00"))

    def test_row_edit_and_context_edit_from_one_revision_cannot_both_publish(self):
        for first in ("rows", "context"):
            with self.subTest(first=first):
                self.setUp()
                snapshot = self.store.snapshot(self.identifier)
                rows = lambda: self.store.update(snapshot, self.new_csv)
                context = lambda: self.store.update_with_context(snapshot, self.csv, self.new_metadata)
                winner, loser = (rows, context) if first == "rows" else (context, rows)
                winner()
                after = self.state()
                with self.assertRaises(PlanConflictError):
                    loser()
                self.assertEqual(self.state(), after)

    def test_concurrent_publications_admit_exactly_one(self):
        import threading
        snapshot = self.store.snapshot(self.identifier)
        original_metadata = self.metadata.read_bytes()
        barrier, outcomes = threading.Barrier(2), []

        def run(action):
            barrier.wait()
            try:
                action()
                outcomes.append("saved")
            except PlanConflictError:
                outcomes.append("conflict")
        threads = [threading.Thread(target=run, args=(lambda: self.store.update(snapshot, self.new_csv),)),
                   threading.Thread(target=run, args=(lambda: self.store.update_with_context(
                       snapshot, self.csv, self.new_metadata),))]
        for thread in threads:
            thread.start()
        for thread in threads:
            thread.join()
        self.assertEqual(sorted(outcomes), ["conflict", "saved"])
        # Exactly one edit is visible, never a mix of both.
        self.assertIn(self.state(), [(self.new_csv.encode(), original_metadata),
                                     (self.csv.encode(), self.new_metadata.encode())])

    def corrupt_intent(self):
        with self.crash_on_replace(2), self.assertRaises(SimulatedCrash):
            self.publish()
        intent = self.path.with_name(self.path.stem + ".commit.json")
        return intent

    def test_corrupt_intent_fails_closed(self):
        for damage in ("malformed", "missing stage"):
            with self.subTest(damage):
                self.setUp()
                intent = self.corrupt_intent()
                before = self.state()
                if damage == "malformed":
                    intent.write_text("{", encoding="utf-8")
                else:
                    for stage in self.root.glob("*.stage"):
                        stage.unlink()
                for operation in (lambda: self.store.snapshot(self.identifier),
                                  lambda: self.store.list_plans(self.identifier),
                                  lambda: self.store.download(self.path.name),
                                  lambda: self.store.delete(self.identifier)):
                    with self.assertRaises(PlanStorageError):
                        operation()
                self.assertEqual(self.state(), before)

    def test_delete_resolves_a_recoverable_intent_and_removes_remnants(self):
        self.corrupt_intent()
        (self.root / f"{self.path.stem}.csv.leftover.stage").write_bytes(b"x")
        self.store.delete(self.identifier)
        self.assertEqual(list(self.root.iterdir()), [])

    def test_pruning_skips_an_unrecoverable_plan_and_resolves_a_recoverable_one(self):
        recoverable_path, recoverable_intent = self.path, self.corrupt_intent()
        # A second, newer plan in the same store whose intent cannot be recovered.
        self.identifier = self.store.create(self.csv, EXAM, preparation_start=datetime(2026, 10, 1),
                                            availability=self.context)
        self.path = self.root / self.identifier.rsplit("/", 1)[1]
        self.metadata = self.path.with_name(self.path.stem + ".meta.json")
        broken = self.corrupt_intent()
        broken.write_text("{", encoding="utf-8")
        os.utime(recoverable_path, ns=(1, 1))
        os.utime(self.path, ns=(2, 2))
        with patch.object(study_plan_store, "MAX_STUDY_PLAN_CSV_FILES", 1):
            self.store.create(self.csv)
        names = {p.name for p in self.root.iterdir()}
        self.assertFalse({recoverable_path.name, recoverable_intent.name} & names)
        self.assertFalse(any(name.startswith(recoverable_path.stem) for name in names))
        self.assertTrue({self.path.name, self.metadata.name, broken.name} <= names)

    def test_unreadable_sidecar_omits_revision_and_dates(self):
        self.metadata.write_text("{", encoding="utf-8")
        item = self.store.list_plans(self.identifier)[0]
        self.assertFalse({"revision", "exam_date", "preparation_start", "availability_snapshot"} & item.keys())
