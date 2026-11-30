#!/usr/bin/env python3
"""Extract categorized release notes and the stable release history from CHANGELOG.md."""

import argparse
import json
from pathlib import Path
import re
import sys

GROUPS = (('新增', 'added'), ('优化', 'improved'), ('修复', 'fixed'))
GROUP_KEYS = {key for _, key in GROUPS}
MAX_ITEMS_PER_GROUP = 12
MAX_ITEM_LENGTH = 500
MAX_TOTAL_LENGTH = 6000
# First release of the current application package; older packages use a different feed.
HISTORY_START = (3, 3, 3)
MAX_HISTORY_BYTES = 192 * 1024  # Leave room for the APK metadata inside the 256 KiB client limit.
TAG_PATTERN = re.compile(r'^v(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)(?:-([0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*))?$')
VERSION_HEADING = re.compile(r'^##\s+V?([0-9]+\.[0-9]+\.[0-9]+(?:-[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?)(?=\s|[（(]|$)', re.IGNORECASE)
GROUP_HEADING = {title: key for title, key in GROUPS}


def validate_release_notes(value):
    if not isinstance(value, dict) or set(value) != GROUP_KEYS:
        raise ValueError('releaseNotes must contain exactly added, improved and fixed arrays.')
    result = {}
    total = 0
    for key in ('added', 'improved', 'fixed'):
        items = value[key]
        if not isinstance(items, list) or len(items) > MAX_ITEMS_PER_GROUP:
            raise ValueError(f'releaseNotes.{key} must be an array of at most {MAX_ITEMS_PER_GROUP} strings.')
        normalized = []
        for item in items:
            if not isinstance(item, str):
                raise ValueError(f'releaseNotes.{key} items must be strings.')
            text = item.strip()
            if (not text or len(text) > MAX_ITEM_LENGTH or '\n' in text or '\r' in text
                    or any(ord(char) < 32 for char in text)):
                raise ValueError(f'releaseNotes.{key} contains an invalid item.')
            total += len(text)
            normalized.append(text)
        result[key] = normalized
    if total > MAX_TOTAL_LENGTH:
        raise ValueError(f'releaseNotes total text must not exceed {MAX_TOTAL_LENGTH} characters.')
    if not any(result.values()):
        raise ValueError('releaseNotes must contain at least one feature entry.')
    return result


def extract_release_notes(changelog, tag):
    if not isinstance(tag, str) or not TAG_PATTERN.fullmatch(tag):
        raise ValueError('Release tag must be a stable or prerelease vMAJOR.MINOR.PATCH tag.')
    wanted = tag[1:].lower()
    lines = changelog.splitlines()
    starts = []
    for index, line in enumerate(lines):
        match = VERSION_HEADING.match(line)
        if match and match.group(1).lower() == wanted:
            starts.append(index)
    if len(starts) != 1:
        raise ValueError(f'Expected exactly one CHANGELOG section for {tag}; found {len(starts)}.')
    start = starts[0] + 1
    end = next((index for index in range(start, len(lines)) if lines[index].startswith('## ')), len(lines))
    section = lines[start:end]

    headings = []
    for index, line in enumerate(section):
        if line.startswith('### '):
            title = line[4:].strip()
            if title not in GROUP_HEADING or title in headings:
                raise ValueError(f'Unsupported or duplicate release-note category in {tag}: {title}')
            headings.append(title)
    if set(headings) != set(GROUP_HEADING):
        missing = sorted(set(GROUP_HEADING) - set(headings))
        raise ValueError(f'{tag} CHANGELOG section is missing categories: {", ".join(missing)}')

    result = {'added': [], 'improved': [], 'fixed': []}
    heading_indexes = [(index, GROUP_HEADING[line[4:].strip()]) for index, line in enumerate(section) if line.startswith('### ')]
    for position, (heading_index, key) in enumerate(heading_indexes):
        group_end = heading_indexes[position + 1][0] if position + 1 < len(heading_indexes) else len(section)
        for line in section[heading_index + 1:group_end]:
            stripped = line.strip()
            if not stripped:
                continue
            bullet = re.match(r'^[-*]\s+(.+)$', stripped)
            if not bullet:
                raise ValueError(f'Unexpected text outside a categorized bullet in {tag}: {stripped[:80]}')
            result[key].append(bullet.group(1).strip())
    return validate_release_notes(result)


def release_version(tag):
    """Sortable SemVer key; a stable release sorts after all previews of its core version."""
    match = TAG_PATTERN.fullmatch(tag) if isinstance(tag, str) and len(tag) <= 128 else None
    if not match:
        return None
    parts = (match[4] or '').split('.') if match[4] else []
    if any(part.isdigit() and len(part) > 1 and part.startswith('0') for part in parts):
        return None
    prerelease = tuple((0, int(part)) if part.isdigit() else (1, part) for part in parts)
    return tuple(map(int, match.group(1, 2, 3))) + (not parts, prerelease)


def stable_version(tag):
    version = release_version(tag)
    return version[:3] if version is not None and version[3] else None


def history_version(tag, target):
    """Stable history plus previews of the selected, not-yet-finalized release cycle."""
    version = release_version(tag)
    if version is None or version[:3] < HISTORY_START or version > target:
        return None
    if not version[3] and (target[3] or version[:3] != target[:3]):
        return None
    return version


def validate_release_history(history, tag, latest_notes):
    """Validate an oldest-first history ending at the candidate tag."""
    target = release_version(tag)
    if target is None or not isinstance(history, list) or not history:
        raise ValueError('releaseHistory must be a nonempty release list.')
    result = []
    previous = None
    for entry in history:
        if not isinstance(entry, dict) or set(entry) != {'tag', 'releaseNotes'}:
            raise ValueError('Invalid releaseHistory entry.')
        version = history_version(entry['tag'], target)
        if version is None or (previous is not None and version <= previous):
            raise ValueError('releaseHistory tags must be unique ascending versions within the selected release cycle.')
        previous = version
        result.append({'tag': entry['tag'], 'releaseNotes': validate_release_notes(entry['releaseNotes'])})
    if stable_version(result[0]['tag']) != HISTORY_START or result[-1]['tag'] != tag:
        raise ValueError('releaseHistory must cover the release history through the candidate.')
    if result[-1]['releaseNotes'] != validate_release_notes(latest_notes):
        raise ValueError('releaseHistory latest notes differ from releaseNotes.')
    if len(json.dumps(result, ensure_ascii=False, indent=2).encode('utf-8')) > MAX_HISTORY_BYTES:
        raise ValueError('releaseHistory exceeds the update manifest size budget.')
    return result


def extract_release_history(changelog, tag, latest_notes):
    target = release_version(tag)
    if target is None or target[:3] < HISTORY_START:
        return None  # Legacy package tags do not advance the current application's feeds.
    tags = []
    for line in changelog.splitlines():
        match = VERSION_HEADING.match(line)
        if match:
            candidate = 'v' + match.group(1)
            if history_version(candidate, target) is not None:
                tags.append(candidate)
    history = [{'tag': candidate, 'releaseNotes': extract_release_notes(changelog, candidate)}
               for candidate in sorted(tags, key=release_version)]
    return validate_release_history(history, tag, latest_notes)


def format_release_notes(notes):
    notes = validate_release_notes(notes)
    sections = []
    for title, key in GROUPS:
        if notes[key]:
            sections.append(f'## {title}\n\n' + '\n'.join(f'- {item}' for item in notes[key]))
    return '\n\n'.join(sections) + '\n'


def write_extraction(tag, changelog_path, output_dir):
    changelog = Path(changelog_path).read_text(encoding='utf-8')
    notes = extract_release_notes(changelog, tag)
    history = extract_release_history(changelog, tag, notes)
    output_dir = Path(output_dir)
    output_dir.mkdir(parents=True, exist_ok=True)
    (output_dir / 'release-notes.md').write_text(format_release_notes(notes), encoding='utf-8')
    payload = {'tag': tag, 'releaseNotes': notes}
    if history is not None:
        payload['releaseHistory'] = history
    (output_dir / 'release-notes.json').write_text(
        json.dumps(payload, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    return notes


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('tag')
    parser.add_argument('--changelog', type=Path, default=Path(__file__).resolve().parents[1] / 'CHANGELOG.md')
    parser.add_argument('--output-dir', type=Path, default=Path('dist'))
    args = parser.parse_args()
    try:
        notes = write_extraction(args.tag, args.changelog, args.output_dir)
        print(f'Extracted categorized release notes for {args.tag}: '
              f'{sum(len(items) for items in notes.values())} feature entries.')
    except (OSError, UnicodeError, ValueError) as error:
        print(f'Release notes extraction failed: {error}', file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
