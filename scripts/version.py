"""Prints the app's versionName from app/build.gradle.kts (for example 1.2)."""
import pathlib
import re


def version():
    text = pathlib.Path('app/build.gradle.kts').read_text()
    name = re.search(r'versionName\s*=\s*"([0-9]+\.[0-9]+(?:\.[0-9]+)?)"', text)
    code = re.search(r'versionCode\s*=\s*(\d+)', text)
    if not name or not code or int(code[1]) < 1:
        raise ValueError('Invalid Android version metadata')
    return name[1]


def update_repo():
    text = pathlib.Path('app/build.gradle.kts').read_text()
    repo = re.search(r'"UPDATE_REPO",\s*"\\"([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+)\\""', text)
    if not repo:
        raise ValueError('UPDATE_REPO not found')
    return repo[1]


if __name__ == '__main__':
    import sys
    print(update_repo() if sys.argv[1:] == ['repo'] else version())
