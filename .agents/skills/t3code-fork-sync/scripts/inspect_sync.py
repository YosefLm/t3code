"""Show sync scope without changing branches, index, or worktree."""
import argparse
from pathlib import Path
import re
import subprocess


def git(*args):
    return subprocess.check_output(["git", *args], text=True, encoding="utf8").strip()


def changed(start, end):
    return set(git("diff", "--name-only", start, end).splitlines())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--fetch", action="store_true", help="refresh the two main refs")
    args = parser.parse_args()
    print("Repository", Path(git("rev-parse", "--show-toplevel")))
    for remote, owner in (("origin", "YosefLm"), ("upstream", "pingdotgg")):
        pattern = rf"(?:https://github\.com/|git@github\.com:|ssh://git@github\.com/){owner}/t3code(?:\.git)?/?"
        for mode in ([], ["--push"]):
            if not re.fullmatch(pattern, git("remote", "get-url", *mode, "--all", remote), re.I):
                raise SystemExit(f"Check {remote} URL before syncing")
    if args.fetch:
        for remote in ("origin", "upstream"):
            git("fetch", remote, f"refs/heads/main:refs/remotes/{remote}/main")
    print(git("status", "-sb").splitlines()[0])
    for ref in ("origin/main", "upstream/main"):
        print(ref, git("rev-parse", "--short", ref), "ahead/behind",
              git("rev-list", "--left-right", "--count", f"HEAD...{ref}"))
    base = git("merge-base", "HEAD", "upstream/main")
    local = changed(base, "HEAD")
    incoming = changed(base, "upstream/main")
    print("Upstream files also changed by the fork")
    for path in sorted(local & incoming):
        print(" ", path)
    if git("status", "--porcelain") or Path(git("rev-parse", "--git-path", "MERGE_HEAD")).exists():
        print("Local changes or merge in progress. Inspect before integrating.")
    elif git("rev-parse", "--abbrev-ref", "HEAD") != "main":
        print("This is not the fork main checkout.")
    elif not incoming:
        print("No incoming file changes. Check commit counts above.")


if __name__ == "__main__":
    main()
