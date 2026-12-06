"""Archive a quiesced plan root and restore it into a fresh directory."""

import argparse
import os
import shutil
import sys
import tarfile
import tempfile
from pathlib import Path, PurePosixPath


def plan_member(member: tarfile.TarInfo) -> tarfile.TarInfo:
    path = PurePosixPath(member.name)
    if path.is_absolute() or ".." in path.parts:
        raise ValueError(f"invalid plan archive path: {member.name}")
    if not (member.isdir() or member.isfile()) or any(
        part == ".env" or part.startswith(".env.") for part in path.parts
    ):
        raise ValueError(f"unexpected plan archive entry: {member.name}")
    return member


def backup(source: Path, archive: Path) -> None:
    source = source.resolve(strict=True)
    if not source.is_dir() or archive.resolve().is_relative_to(source):
        raise ValueError("the source must be a directory and the archive must be outside it")
    with tempfile.NamedTemporaryFile(dir=archive.parent) as pending:
        with tarfile.open(fileobj=pending, mode="w:gz") as output:
            output.add(source, arcname=".", filter=plan_member)
        pending.flush()
        os.fsync(pending.fileno())
        os.link(pending.name, archive)


def restore(archive: Path, destination: Path) -> None:
    with tarfile.open(archive, mode="r:gz") as source:
        root = source.next()
        if root is None or root.name != "." or not root.isdir():
            raise ValueError("the archive must begin with a plan directory")
        destination.mkdir(mode=0o700)
        try:
            while member := source.next():
                plan_member(member)
                target = destination / member.name
                if member.isdir():
                    target.mkdir(mode=0o700)
                else:
                    with source.extractfile(member) as data, target.open("xb") as output:
                        shutil.copyfileobj(data, output)
        except BaseException:
            shutil.rmtree(destination)
            raise


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    capture = commands.add_parser("backup", help="Archive a snapshot or stopped service's plan root")
    capture.add_argument("source", type=Path)
    capture.add_argument("archive", type=Path)
    unpack = commands.add_parser("restore", help="Restore to a directory that does not exist yet")
    unpack.add_argument("archive", type=Path)
    unpack.add_argument("destination", type=Path)
    args = parser.parse_args()
    os.umask(0o077)
    try:
        if args.command == "backup":
            backup(args.source, args.archive)
        else:
            restore(args.archive, args.destination)
    except (EOFError, OSError, ValueError, tarfile.TarError) as error:
        print(f"FAIL: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
