"""Generated-plan storage shared by generation, downloads and adjustment.

AI-assisted implementation with Codex, 2026-10-17; execution verification pending.
"""
from __future__ import annotations

import csv
import hashlib
import io
import json
import os
import re
import tempfile
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path
from threading import Lock
from uuid import uuid4

from schedule_adjuster.csv_io import parse_schedule_csv
from schedule_adjuster.models import ScheduleEntry
from study_availability import AvailabilityContext, context_payload, parse_availability_payload, make_context

PLAN_PREFIX = "license_planner/output/"
STUDY_PLAN_FILENAME = re.compile(r"study_plan_[0-9A-Fa-fT+_-]+\.csv")
MAX_STUDY_PLAN_CSV_FILES = 100
METADATA_SUFFIX = ".meta.json"
# A pending two-file publication; neither name ever matches STUDY_PLAN_FILENAME.
INTENT_SUFFIX = ".commit.json"
STAGE_SUFFIX = ".stage"
_INTENT_KEYS = {"version", "plan", "csv", "metadata"}
EXAM_DATE_FORMAT = "%Y/%m/%d/%H/%M"
CONTEXT_METADATA_VERSION = 2
_CONTEXT_METADATA_KEYS = {"version", "exam_date", "preparation_start", "availability_snapshot"}
_CERTIFIED_CONTEXT_METADATA_KEYS = _CONTEXT_METADATA_KEYS | {"certification_id"}
STUDY_PLAN_OUTPUT_LOCK = Lock()
DEVICE_TOKEN = re.compile(r"[0-9a-f]{64}")
MISSING_PLAN_MESSAGE = "The selected study plan was not found."
CONFLICT_MESSAGE = "The selected plan has changed. Reload it before adjusting."
UNRECOVERABLE_UPDATE_MESSAGE = "Stored study plan has an unfinished update that cannot be recovered"


def plan_revision(content: bytes, metadata: bytes | None) -> str:
    """Opaque content revision over the CSV bytes and the sidecar bytes or their absence."""
    digest = hashlib.sha256(content)
    digest.update(b"\x00sidecar\x00")
    digest.update(b"\x00" if metadata is None else b"\x01" + metadata)
    return digest.hexdigest()


def metadata_record(exam_date: datetime, preparation_start: datetime | None = None,
                    availability: AvailabilityContext | None = None,
                    certification_id: str | None = None) -> str:
    """Serialized sidecar: exam-only, or version 2 with the retained context."""
    record: dict = {"exam_date": exam_date.strftime(EXAM_DATE_FORMAT)}
    if availability is not None:
        record = {"version": CONTEXT_METADATA_VERSION, **record,
                  "preparation_start": preparation_start.strftime(EXAM_DATE_FORMAT),
                  "availability_snapshot": context_payload(availability, include_end=False)}
    if certification_id is not None:
        record["certification_id"] = certification_id
    return json.dumps(record, ensure_ascii=False, separators=(",", ":"))


class PlanNotFoundError(Exception):
    pass


class PlanConflictError(Exception):
    pass


class PlanStorageError(Exception):
    pass


@dataclass(frozen=True)
class PlanSnapshot:
    identifier: str
    digest: bytes
    entries: tuple[ScheduleEntry, ...]
    # None means the plan has no stored exam metadata (a legacy plan).
    exam_date: datetime | None = None
    metadata_digest: bytes | None = None
    # Only plans created with retained availability context store these two.
    preparation_start: datetime | None = None
    availability: AvailabilityContext | None = None
    certification_id: str | None = None
    revision: str | None = None


@dataclass(frozen=True)
class PlanMetadata:
    exam_date: datetime
    preparation_start: datetime | None = None
    availability: AvailabilityContext | None = None
    certification_id: str | None = None


def owner_digest(token: str) -> str:
    """Owner directory name for one device token; the raw token is never stored."""
    if not isinstance(token, str) or not DEVICE_TOKEN.fullmatch(token):
        raise ValueError("device token must be 64 lowercase hexadecimal characters")
    return hashlib.sha256(token.encode("ascii")).hexdigest()


def plan_fields(identifier: str) -> dict[str, str]:
    return {"schedule_csv_file": identifier,
            "schedule_csv_url": f"/api/v1/study-plans/{identifier.removeprefix(PLAN_PREFIX)}"}


class StudyPlanStore:
    """Single-process optimistic updates; never hold the lock during LLM calls.

    A store from ``for_owner`` holds one device owner's plans in its own
    directory directly under the plan root; plans at the root itself have no
    owner and are never reached through an owner store.
    """

    def __init__(self, directory: Path, *, owner_root: Path | None = None):
        self.directory = directory
        self._owner_root = owner_root

    @classmethod
    def for_owner(cls, root: Path, token: str) -> StudyPlanStore:
        resolved = Path(root).resolve()
        return cls(resolved / owner_digest(token), owner_root=resolved)

    def check_owner_directory(self) -> None:
        """Refuse an owner directory that is a symlink or no longer directly under its root."""
        if self._owner_root is None:
            return
        try:
            invalid = self.directory.is_symlink() or (
                self.directory.exists() and (not self.directory.is_dir()
                                             or self.directory.resolve().parent != self._owner_root))
        except OSError as error:
            raise PlanStorageError("Could not access study plan storage") from error
        if invalid:
            raise PlanStorageError("Study plan storage is invalid")

    def _resolve(self, identifier: str) -> Path:
        if not isinstance(identifier, str) or not identifier.startswith(PLAN_PREFIX):
            raise ValueError("schedule_csv_file must be a server-issued plan identifier")
        filename = identifier[len(PLAN_PREFIX):]
        if not STUDY_PLAN_FILENAME.fullmatch(filename):
            raise ValueError("Invalid schedule_csv_file")
        self.check_owner_directory()
        path = self.directory / filename
        if path.is_symlink() or path.resolve().parent != self.directory.resolve():
            raise ValueError("Invalid schedule_csv_file")
        return path

    def _read(self, path: Path) -> bytes:
        try:
            return path.read_bytes()
        except FileNotFoundError as error:
            raise PlanNotFoundError(MISSING_PLAN_MESSAGE) from error
        except OSError as error:
            raise PlanStorageError("Could not read study plan") from error

    def _parse(self, content: bytes) -> tuple[ScheduleEntry, ...]:
        try:
            return parse_schedule_csv(content.decode("utf-8"))
        except (ValueError, UnicodeError, csv.Error) as error:
            raise PlanStorageError("Stored study plan contains invalid schedule data") from error

    def _metadata_path(self, path: Path) -> Path:
        """Derive the sidecar only from an already validated plan path."""
        metadata = path.with_name(path.stem + METADATA_SUFFIX)
        if metadata.is_symlink() or metadata.resolve().parent != self.directory.resolve():
            raise PlanStorageError("Stored study plan metadata is invalid")
        return metadata

    def _read_metadata(self, path: Path) -> bytes | None:
        """Return sidecar bytes, or None when the plan has no metadata."""
        try:
            return self._metadata_path(path).read_bytes()
        except FileNotFoundError:
            return None
        except OSError as error:
            raise PlanStorageError("Could not read study plan metadata") from error

    @staticmethod
    def _parse_timestamp(value: object, field: str) -> datetime:
        if not isinstance(value, str):
            raise ValueError(f"{field} must be a string")
        parsed = datetime.strptime(value, EXAM_DATE_FORMAT)
        if parsed.strftime(EXAM_DATE_FORMAT) != value:
            raise ValueError(f"{field} is not in canonical form")
        return parsed

    @classmethod
    def _parse_metadata(cls, content: bytes) -> PlanMetadata:
        """Read an exam-only sidecar or retained context with an optional certification ID."""
        try:
            data = json.loads(content.decode("utf-8"))
            if isinstance(data, dict) and data.keys() == {"exam_date"}:
                return PlanMetadata(cls._parse_timestamp(data["exam_date"], "exam_date"))
            if (not isinstance(data, dict) or data.keys() not in (_CONTEXT_METADATA_KEYS, _CERTIFIED_CONTEXT_METADATA_KEYS)
                    or type(data["version"]) is not int or data["version"] != CONTEXT_METADATA_VERSION):
                raise ValueError("unsupported study plan metadata")
            certification_id = data.get("certification_id")
            if "certification_id" in data and (not isinstance(certification_id, str) or not certification_id.strip()):
                raise ValueError("certification_id must be a non-empty string")
            exam_date = cls._parse_timestamp(data["exam_date"], "exam_date")
            preparation_start = cls._parse_timestamp(data["preparation_start"], "preparation_start")
            if preparation_start >= exam_date:
                raise ValueError("preparation_start must be before exam_date")
            snapshot = data["availability_snapshot"]
            if not isinstance(snapshot, dict) or snapshot.keys() != {"weekly_availability",
                                                                    "availability_overrides"}:
                raise ValueError("availability_snapshot must contain base and overrides")
            base, overrides = parse_availability_payload(snapshot)
            return PlanMetadata(exam_date, preparation_start, make_context(base, overrides or ()), certification_id)
        except (ValueError, UnicodeError) as error:
            raise PlanStorageError("Stored study plan metadata is invalid") from error

    @staticmethod
    def _fsync_directory(directory: Path) -> None:
        # Windows cannot open a directory with os.open. Staged files are still
        # synced and atomically replaced. Linux also syncs the directory entries.
        if os.name == "nt":
            return
        descriptor = os.open(directory, os.O_RDONLY)
        try:
            os.fsync(descriptor)
        finally:
            os.close(descriptor)

    def _intent_path(self, path: Path) -> Path:
        return path.with_name(path.stem + INTENT_SUFFIX)

    def _stage_name(self, path: Path, role: str) -> str:
        return f"{path.stem}.{role}.{uuid4().hex}{STAGE_SUFFIX}"

    def _plan_stage_paths(self, path: Path) -> list[Path]:
        prefix = path.stem + "."
        return [entry for entry in self.directory.iterdir()
                if entry.name.startswith(prefix) and entry.name.endswith(STAGE_SUFFIX)]

    def _stage_path(self, path: Path, name: object) -> Path:
        if (not isinstance(name, str) or "/" in name or "\\" in name
                or not name.startswith(path.stem + ".") or not name.endswith(STAGE_SUFFIX)):
            raise PlanStorageError(UNRECOVERABLE_UPDATE_MESSAGE)
        return self.directory / name

    @staticmethod
    def _matches(path: Path, digest: str) -> bool:
        try:
            if path.is_symlink():
                return False
            return hashlib.sha256(path.read_bytes()).hexdigest() == digest
        except FileNotFoundError:
            return False
        except OSError as error:
            raise PlanStorageError("Could not read study plan") from error

    def _resolve_intent(self, path: Path) -> None:
        """Finish a durable two-file publication for ``path``, or fail closed.

        A target already holding its intended bytes is complete; otherwise its
        stage must hold them.  Both targets are checked before any rename.
        """
        intent = self._intent_path(path)
        try:
            if not os.path.lexists(intent):
                return  # The common case: no unfinished publication.
            if intent.is_symlink():
                raise PlanStorageError(UNRECOVERABLE_UPDATE_MESSAGE)
            raw = intent.read_bytes()
        except FileNotFoundError:
            return
        except OSError as error:
            raise PlanStorageError("Could not read study plan") from error
        try:
            data = json.loads(raw.decode("utf-8"))
            valid = (isinstance(data, dict) and data.keys() == _INTENT_KEYS and data["version"] == 1
                     and data["plan"] == path.name
                     and all(isinstance(data[key], dict) and data[key].keys() == {"stage", "sha256"}
                             and isinstance(data[key]["sha256"], str) for key in ("csv", "metadata")))
        except (ValueError, UnicodeError):
            valid = False
        if not valid:
            raise PlanStorageError(UNRECOVERABLE_UPDATE_MESSAGE)
        pending = []
        for target, record in ((self._metadata_path(path), data["metadata"]), (path, data["csv"])):
            stage = self._stage_path(path, record["stage"])
            if self._matches(target, record["sha256"]):
                continue
            if not self._matches(stage, record["sha256"]):
                raise PlanStorageError(UNRECOVERABLE_UPDATE_MESSAGE)
            pending.append((stage, target))
        try:
            for stage, target in pending:
                os.replace(stage, target)
            self._fsync_directory(self.directory)
            intent.unlink()
            self._fsync_directory(self.directory)
        except OSError as error:
            raise PlanStorageError("Could not finish saving study plan") from error

    def snapshot(self, identifier: str) -> PlanSnapshot:
        with STUDY_PLAN_OUTPUT_LOCK:
            path = self._resolve(identifier)
            self._resolve_intent(path)
            content = self._read(path)
            entries = self._parse(content)
            metadata = self._read_metadata(path)
            revision = plan_revision(content, metadata)
            if metadata is None:
                return PlanSnapshot(identifier, hashlib.sha256(content).digest(), entries, revision=revision)
            parsed = self._parse_metadata(metadata)
            return PlanSnapshot(identifier, hashlib.sha256(content).digest(), entries,
                                parsed.exam_date, hashlib.sha256(metadata).digest(),
                                parsed.preparation_start, parsed.availability, parsed.certification_id,
                                revision)

    def download(self, filename: str) -> tuple[str, str]:
        with STUDY_PLAN_OUTPUT_LOCK:
            try:
                path = self._resolve(PLAN_PREFIX + filename)
            except ValueError as error:
                raise FileNotFoundError("Study plan CSV not found") from error
            self._resolve_intent(path)
            try:
                return self._read(path).decode("utf-8"), filename
            except UnicodeError as error:
                raise PlanStorageError("Stored study plan is not UTF-8") from error

    def delete(self, identifier: str) -> None:
        """Remove a plan under the same lock used by updates and pruning."""
        with STUDY_PLAN_OUTPUT_LOCK:
            try:
                path = self._resolve(identifier)
            except ValueError as error:
                raise FileNotFoundError("Study plan CSV not found") from error
            metadata = self._metadata_path(path)
            self._resolve_intent(path)
            try:
                found = True
                try:
                    path.unlink()
                except FileNotFoundError:
                    found = False
                # A retry can finish cleaning up metadata left by a failed unlink.
                metadata.unlink(missing_ok=True)
                if self.directory.exists():
                    for stage in self._plan_stage_paths(path):
                        stage.unlink(missing_ok=True)
            except OSError as error:
                raise PlanStorageError("Could not delete study plan") from error
            if not found:
                raise PlanNotFoundError(MISSING_PLAN_MESSAGE)

    def _plan_item(self, identifier: str, path: Path, content: bytes) -> dict:
        """One listed plan; CSV-only, exam-only and damaged sidecars stay listable.

        A damaged sidecar omits the revision, dates and context rather than
        fabricating them.
        """
        self._parse(content)
        item = {**plan_fields(identifier),
                "schedules": list(csv.DictReader(io.StringIO(content.decode("utf-8"))))}
        try:
            metadata = self._read_metadata(path)
            parsed = None if metadata is None else self._parse_metadata(metadata)
        except PlanStorageError:
            return item
        item["revision"] = plan_revision(content, metadata)
        if parsed is not None:
            item["exam_date"] = parsed.exam_date.strftime(EXAM_DATE_FORMAT)
            if parsed.preparation_start is not None:
                item["preparation_start"] = parsed.preparation_start.strftime(EXAM_DATE_FORMAT)
            if parsed.availability is not None:
                item["availability_snapshot"] = context_payload(parsed.availability, include_end=True)
        return item

    def list_plans(self, identifier: str | None = None) -> list[dict]:
        with STUDY_PLAN_OUTPUT_LOCK:
            try:
                if identifier is not None:
                    # Read only the selected file so damage elsewhere cannot block it.
                    path = self._resolve(identifier)
                    self._resolve_intent(path)
                    try:
                        content = self._read(path)
                    except PlanNotFoundError:
                        return []
                    return [self._plan_item(identifier, path, content)]
                self.check_owner_directory()
                if not self.directory.exists():
                    return []
                paths = [p for p in self.directory.iterdir()
                         if STUDY_PLAN_FILENAME.fullmatch(p.name)
                         and p.is_file() and not p.is_symlink()]
                paths.sort(key=lambda p: (p.stat().st_mtime_ns, p.name), reverse=True)
                plans = []
                for path in paths:
                    resolved = self._resolve(PLAN_PREFIX + path.name)
                    self._resolve_intent(resolved)
                    content = self._read(resolved)
                    plans.append(self._plan_item(PLAN_PREFIX + path.name, resolved, content))
                return plans
            except OSError as error:
                raise PlanStorageError("Could not list study plans") from error

    def _atomic_write(self, path: Path, content: str) -> None:
        temporary = None
        try:
            with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", newline="",
                                             dir=self.directory, suffix=".tmp", delete=False) as stream:
                temporary = Path(stream.name)
                stream.write(content)
                stream.flush()
                os.fsync(stream.fileno())
            os.replace(temporary, path)
        except OSError as error:
            raise PlanStorageError("Could not save study plan") from error
        finally:
            if temporary is not None:
                try:
                    temporary.unlink(missing_ok=True)
                except OSError:
                    pass

    def create(self, content: str, exam_date: datetime | None = None, *,
               preparation_start: datetime | None = None,
               availability: AvailabilityContext | None = None,
               certification_id: str | None = None) -> str:
        """Save a new plan; API generation always passes its validated exam date.

        With ``preparation_start`` and ``availability`` the sidecar is version 2
        and retains the accepted context and any supplied certification ID;
        otherwise it is the exam-only form.
        The metadata sidecar is published before the CSV, so a listed plan
        never lacks a deadline or context it was created with.
        """
        if (preparation_start is None) != (availability is None) or (
                exam_date is None and preparation_start is not None):
            raise ValueError("preparation_start and availability require each other and exam_date")
        if certification_id is not None and (
                preparation_start is None or not isinstance(certification_id, str) or not certification_id.strip()):
            raise ValueError("certification_id requires retained context and must be a non-empty string")
        with STUDY_PLAN_OUTPUT_LOCK:
            try:
                self.directory.mkdir(parents=True, exist_ok=True)
                self.check_owner_directory()
                timestamp = datetime.now().astimezone().strftime("%Y%m%dT%H%M%S%f%z")
                filename = f"study_plan_{timestamp}_{uuid4().hex[:8]}.csv"
                path = self.directory / filename
                if exam_date is not None:
                    metadata = self._metadata_path(path)
                    self._atomic_write(metadata, metadata_record(exam_date, preparation_start, availability,
                                                                 certification_id))
                    try:
                        self._atomic_write(path, content)
                    except PlanStorageError:
                        try:
                            metadata.unlink(missing_ok=True)
                        except OSError:
                            pass
                        raise
                else:
                    self._atomic_write(path, content)
                self._prune()
                return PLAN_PREFIX + filename
            except OSError as error:
                raise PlanStorageError("Could not create study plan") from error

    def _prune(self) -> None:
        # Cleanup is best-effort; it shares the write lock with updates.
        try:
            paths = [p for p in self.directory.iterdir()
                     if STUDY_PLAN_FILENAME.fullmatch(p.name) and p.is_file() and not p.is_symlink()]
            paths.sort(key=lambda p: (p.stat().st_mtime_ns, p.name))
            for path in paths[:-MAX_STUDY_PLAN_CSV_FILES]:
                try:
                    self._resolve_intent(path)
                except (PlanStorageError, OSError):
                    continue  # An unfinished update that cannot be recovered keeps its plan.
                try:
                    path.unlink()
                except OSError:
                    continue  # A surviving plan keeps its metadata.
                try:
                    path.with_name(path.stem + METADATA_SUFFIX).unlink(missing_ok=True)
                    for stage in self._plan_stage_paths(path):
                        stage.unlink(missing_ok=True)
                except OSError:
                    pass
        except OSError:
            pass

    def update(self, snapshot: PlanSnapshot, content: str) -> str:
        """Replace the CSV only if its bytes and metadata match the snapshot; return the new revision."""
        with STUDY_PLAN_OUTPUT_LOCK:
            path = self._resolve(snapshot.identifier)
            self._resolve_intent(path)
            if hashlib.sha256(self._read(path)).digest() != snapshot.digest:
                raise PlanConflictError(CONFLICT_MESSAGE)
            metadata = self._read_metadata(path)
            metadata_digest = None if metadata is None else hashlib.sha256(metadata).digest()
            if metadata_digest != snapshot.metadata_digest:
                raise PlanConflictError(CONFLICT_MESSAGE)
            self._atomic_write(path, content)
            return plan_revision(content.encode("utf-8"), metadata)

    def _write_stage(self, stage: Path, content: bytes) -> None:
        with open(stage, "xb") as stream:
            stream.write(content)
            stream.flush()
            os.fsync(stream.fileno())

    def update_with_context(self, snapshot: PlanSnapshot, content: str, metadata: str) -> str:
        """Publish new rows and a new sidecar together if the plan is still at the snapshot's revision.

        Both files are staged and synced, then a durable intent names them
        before either target is replaced.  Every later access under the store
        lock finishes or refuses an interrupted publication, so readers never
        see new rows with old metadata or the reverse.
        """
        csv_bytes, metadata_bytes = content.encode("utf-8"), metadata.encode("utf-8")
        with STUDY_PLAN_OUTPUT_LOCK:
            path = self._resolve(snapshot.identifier)
            self._resolve_intent(path)
            current = self._read(path)
            if plan_revision(current, self._read_metadata(path)) != snapshot.revision:
                raise PlanConflictError(CONFLICT_MESSAGE)
            sidecar, intent = self._metadata_path(path), self._intent_path(path)
            csv_stage = self.directory / self._stage_name(path, "csv")
            metadata_stage = self.directory / self._stage_name(path, "meta")
            intent_stage = self.directory / self._stage_name(path, "intent")
            record = {"version": 1, "plan": path.name,
                      "csv": {"stage": csv_stage.name, "sha256": hashlib.sha256(csv_bytes).hexdigest()},
                      "metadata": {"stage": metadata_stage.name,
                                   "sha256": hashlib.sha256(metadata_bytes).hexdigest()}}
            published = False
            try:
                self._write_stage(csv_stage, csv_bytes)
                self._write_stage(metadata_stage, metadata_bytes)
                self._write_stage(intent_stage, json.dumps(record, separators=(",", ":")).encode("utf-8"))
                os.replace(intent_stage, intent)
                published = True
                self._fsync_directory(self.directory)
                os.replace(metadata_stage, sidecar)
                os.replace(csv_stage, path)
                self._fsync_directory(self.directory)
                intent.unlink()
                self._fsync_directory(self.directory)
            except OSError as error:
                if not published:
                    for stage in (csv_stage, metadata_stage, intent_stage):
                        try:
                            stage.unlink(missing_ok=True)
                        except OSError:
                            pass
                # After publication the next access under the lock completes the update.
                raise PlanStorageError("Could not save study plan") from error
            return plan_revision(csv_bytes, metadata_bytes)
