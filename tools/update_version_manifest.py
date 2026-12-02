#!/usr/bin/env python3
"""After publication succeeds, update the stable or inclusive preview feed using the CI token."""

import base64
import argparse
import json
import os
from pathlib import Path
import re
import sys
from urllib.error import HTTPError, URLError
from urllib.request import HTTPRedirectHandler, Request, build_opener

from ci_release import LEGACY_REPOSITORY, PACKAGE_ID, REPOSITORY, release_metadata
from release_notes import HISTORY_START, history_version, release_version, stable_version, validate_release_history, validate_release_notes

ROOT = Path(__file__).resolve().parents[1]
BRANCH = 'main'  # Must match ProjectInfo.VERSION_MANIFEST in the Android client.
FEED_PATH = 'updates/remrss/version.json'  # Keep the old app's root version.json unchanged.
PREVIEW_FEED_PATH = 'updates/remrss/preview.json'


class ApiError(Exception):
    def __init__(self, status):
        self.status = status
        super().__init__(f'GitHub API returned HTTP {status}')


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


class GitHubApi:
    def __init__(self, token):
        if not token:
            raise ValueError('GH_TOKEN is required in CI; never bundle it in the app.')
        self.token = token
        self.opener = build_opener(NoRedirect())

    def __call__(self, method, path, payload=None):
        request = Request('https://api.github.com' + path, method=method,
                          data=None if payload is None else json.dumps(payload).encode('utf-8'),
                          headers={'Authorization': 'Bearer ' + self.token,
                                   'Accept': 'application/vnd.github+json',
                                   'Content-Type': 'application/json',
                                   'X-GitHub-Api-Version': '2026-03-10',
                                   'User-Agent': 'ReMRSS-release-manifest'})
        try:
            with self.opener.open(request, timeout=30) as response:
                data = response.read(1024 * 1024 + 1)
                if len(data) > 1024 * 1024:
                    raise ValueError('GitHub response is too large.')
                return json.loads(data)
        except HTTPError as error:
            # Do not print request headers, credentials or arbitrary API error bodies.
            raise ApiError(error.code) from None


def validate_manifest(manifest, require_apk=False, allow_preview=False):
    if not isinstance(manifest, dict) or type(manifest.get('schemaVersion')) is not int or manifest['schemaVersion'] != 1:
        raise ValueError('Unsupported version manifest schema.')
    name, code, tag = (manifest.get(key) for key in ('versionName', 'versionCode', 'tag'))
    version = release_version(tag)
    if not isinstance(name, str) or version is None or (not allow_preview and not version[3]):
        raise ValueError('The manifest must describe an allowed semantic version.')
    if type(code) is not int or not 0 < code <= 2100000000 or tag != 'v' + name:
        raise ValueError('Invalid manifest versionCode or tag.')
    minimum = manifest.get('minSdk')
    if 'minSdk' in manifest and (type(minimum) is not int or not 1 <= minimum <= 10000):
        raise ValueError('Invalid minimum Android API.')
    apk = manifest.get('apk')
    if 'releaseNotes' in manifest:
        # Optional display metadata must never invalidate an otherwise usable APK update.
        try:
            validate_release_notes(manifest['releaseNotes'])
        except (TypeError, ValueError):
            pass
    if apk is not None or require_apk:
        if not isinstance(apk, dict) or not isinstance(apk.get('sha256'), str) or not re.fullmatch(r'[0-9a-f]{64}', apk['sha256']):
            raise ValueError('Invalid APK SHA256 metadata.')
        if type(apk.get('size')) is not int or not 0 < apk['size'] <= 256 * 1024 * 1024:
            raise ValueError('Invalid APK size metadata.')
        if apk.get('packageName') != PACKAGE_ID:
            raise ValueError('Invalid release package name.')
        # Check the repository-specific prefix against the published asset below.
        if not isinstance(apk.get('url'), str) or not re.fullmatch(r'https://github\.com/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+/releases/download/'
                + re.escape(tag) + r'/[A-Za-z0-9][A-Za-z0-9._-]{0,150}\.apk', apk['url']):
            raise ValueError('Invalid release download URL.')
    return version if allow_preview else version[:3]


def published_manifest(metadata, tag, release, repository, manifest, allow_preview=False):
    validate_manifest(manifest, require_apk=True, allow_preview=allow_preview)
    if any((manifest['versionName'] != metadata['version'], manifest['versionCode'] != int(metadata['build_number']), manifest['tag'] != tag)):
        raise ValueError('Verified artifact metadata does not match the release tag.')
    try:
        notes = validate_release_notes(manifest.get('releaseNotes'))
    except (TypeError, ValueError):
        raise ValueError('Verified artifact is missing valid categorized release notes.') from None
    if 'releaseHistory' in manifest:
        validate_release_history(manifest['releaseHistory'], tag, notes)
    prerelease = metadata['prerelease'] == 'true'
    if prerelease != (stable_version(tag) is None) or (prerelease and not allow_preview):
        raise ValueError('Release type is not allowed in this update channel.')
    if allow_preview and 'minSdk' not in manifest:
        raise ValueError('Preview channel requires a verified minimum Android API.')
    if allow_preview and release_version(tag)[:3] >= HISTORY_START and 'releaseHistory' not in manifest:
        raise ValueError('Preview channel requires verified release history.')
    if not isinstance(release, dict) or any((
            release.get('tag_name') != tag,
            release.get('draft') is not False,
            release.get('prerelease') is not prerelease,
            not release.get('published_at'),
            release.get('html_url') != f'https://github.com/{repository}/releases/tag/{tag}')):
        raise ValueError('Only a published, non-draft release of the expected type may update its feed.')
    uploaded = {asset.get('name') for asset in release.get('assets', [])
                if isinstance(asset, dict) and asset.get('state') == 'uploaded'
                and type(asset.get('size')) is int and asset['size'] > 0}
    if not {metadata['apk_name'], 'SHA256SUMS', 'LICENSE', 'NOTICE'} <= uploaded:
        raise ValueError('Published release is missing the verified APK or required assets.')
    from release_notes import format_release_notes
    if release.get('body') != format_release_notes(notes):
        raise ValueError('Published release body differs from the verified feature notes.')
    assets = [asset for asset in release['assets'] if asset.get('name') == metadata['apk_name']]
    expected_url = f'https://github.com/{repository}/releases/download/{tag}/{metadata["apk_name"]}'
    apk = manifest['apk']
    if len(assets) != 1 or apk['url'] != expected_url or any((
            assets[0].get('browser_download_url') != expected_url, assets[0].get('size') != apk['size'],
            assets[0].get('digest') != 'sha256:' + apk['sha256'])):
        raise ValueError('Published APK URL, size or SHA256 differs from the verified artifact.')
    return manifest


def verify_published_history(api, repository, candidate):
    """Check history after the current candidate has passed published_manifest()."""
    history = candidate.get('releaseHistory')
    if history is None:
        return  # Legacy artifacts have no history.
    target = release_version(candidate['tag'])
    # The tag endpoint already confirmed this release and APK. The collection may lag publication.
    published = {candidate['tag']}
    newest_published = target
    page = 1
    while True:
        releases = api('GET', f'/repos/{repository}/releases?per_page=30&page={page}')
        if not isinstance(releases, list):
            raise ValueError('Unexpected release history response.')
        for release in releases:
            if not isinstance(release, dict):
                raise ValueError('Unexpected release history entry.')
            release_tag = release.get('tag_name')
            version = release_version(release_tag)
            if (version is not None and version[:3] >= HISTORY_START and release.get('draft') is False
                    and release.get('prerelease') is (not version[3]) and release.get('published_at')):
                newest_published = max(newest_published, version)
                if history_version(release_tag, target) is not None:
                    published.add(release_tag)
        if len(releases) < 30:
            break
        page += 1
    recorded = {entry['tag'] for entry in history}
    if recorded != published:
        missing = ', '.join(sorted(published - recorded)) or '-'
        extra = ', '.join(sorted(recorded - published)) or '-'
        raise ValueError(f'Release history does not match published tags (missing: {missing}; unpublished: {extra}).')
    return newest_published


def should_update(current, candidate, allow_preview=False):
    old_version = validate_manifest(current, allow_preview=allow_preview)
    new_version = validate_manifest(candidate, allow_preview=allow_preview)
    if new_version < old_version:
        return False  # A delayed older job must never roll back the stable feed.
    if new_version == old_version:
        if current['versionCode'] != candidate['versionCode']:
            raise ValueError('An existing release tag cannot change its versionCode.')
        if 'apk' not in current:
            return True  # Upgrade an older four-field feed after verifying its published APK.
        if current['apk'] != candidate['apk']:
            raise ValueError('An existing release tag cannot change its APK metadata.')
        current_notes = current.get('releaseNotes')
        if current_notes is not None:
            try:
                normalized_current = validate_release_notes(current_notes)
            except (TypeError, ValueError):
                raise ValueError('Existing release notes are malformed; refusing same-tag metadata change.') from None
            if normalized_current != candidate.get('releaseNotes'):
                raise ValueError('An existing release tag cannot change its release notes.')
        if 'releaseHistory' in current:
            if current['releaseHistory'] != candidate.get('releaseHistory'):
                raise ValueError('An existing release tag cannot change its release history.')
        if 'minSdk' in current and current['minSdk'] != candidate.get('minSdk'):
            raise ValueError('An existing release tag cannot change its minimum Android API.')
        return (('minSdk' not in current and 'minSdk' in candidate)
                or (current_notes is None and 'releaseNotes' in candidate)
                or ('releaseHistory' not in current and 'releaseHistory' in candidate))
    if candidate['versionCode'] <= current['versionCode']:
        raise ValueError('New releases must increase versionCode.')
    if 'releaseHistory' in candidate:
        history = {entry['tag'] for entry in candidate['releaseHistory']}
        target = release_version(candidate['tag'])
        # A finalized or superseded preview cycle is replaced by its stable summary.
        if history_version(current['tag'], target) is not None and current['tag'] not in history:
            raise ValueError('New release history must include the previous published release.')
        if any(history_version(entry['tag'], target) is not None and entry['tag'] not in history
               for entry in current.get('releaseHistory', [])):
            raise ValueError('New release history must retain prior published tags.')
    elif 'releaseHistory' in current:
        raise ValueError('New releases must retain release history.')
    return True


def publish(api, repository, tag, metadata, artifact, channel='stable'):
    if channel not in ('stable', 'preview'):
        raise ValueError('Unknown update channel.')
    allow_preview = channel == 'preview'
    feed_path = PREVIEW_FEED_PATH if allow_preview else FEED_PATH
    if not re.fullmatch(r'[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+', repository):
        raise ValueError('Invalid repository name.')
    # Validate the tag before constructing any request paths.
    validate_manifest({'schemaVersion': 1, 'versionName': metadata['version'],
                       'versionCode': int(metadata['build_number']), 'tag': tag}, allow_preview=allow_preview)
    release = api('GET', f'/repos/{repository}/releases/tags/{tag}')
    candidate = published_manifest(metadata, tag, release, repository, artifact, allow_preview)
    newest_published = verify_published_history(api, repository, candidate)
    if allow_preview and newest_published is not None and newest_published > release_version(tag):
        # Never initialize/advance the inclusive feed to a lower release just because its job ran later.
        print('A newer published release exists; its verified artifact must populate the preview feed.')
        return False
    if repository == REPOSITORY:
        # Installed clients before the repository rename require this exact download prefix.
        # Rewrite only the feed URL, after validating the canonical published attachment.
        legacy_url = f'https://github.com/{LEGACY_REPOSITORY}/releases/download/{tag}/{metadata["apk_name"]}'
        candidate = dict(candidate, apk=dict(candidate['apk'], url=legacy_url))
    endpoint = f'/repos/{repository}/contents/{feed_path}'
    for attempt in range(3):
        sha = None
        try:
            file = api('GET', endpoint + '?ref=' + BRANCH)
        except ApiError as error:
            if error.status != 404:
                raise
        else:
            if file.get('type') != 'file' or file.get('encoding') != 'base64' or not file.get('sha'):
                raise ValueError('Unexpected version.json contents response.')
            current = json.loads(base64.b64decode(''.join(file['content'].split()), validate=True))
            if not should_update(current, candidate, allow_preview):
                return False
            sha = file['sha']
        content = json.dumps(candidate, ensure_ascii=False, indent=2) + '\n'
        payload = {'message': f'chore: update ReMRSS {channel} manifest to {tag}',
                   'branch': BRANCH,
                   'content': base64.b64encode(content.encode('utf-8')).decode('ascii')}
        if sha:
            payload['sha'] = sha
        try:
            api('PUT', endpoint, payload)
            return True
        except ApiError as error:
            if error.status != 409 or attempt == 2:
                raise
            # Re-read the current file/SHA after a conflicting concurrent update.
    return False


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--artifact', type=Path, default=Path('dist/version-artifact.json'))
    parser.add_argument('--version-properties', type=Path, default=ROOT / 'version.properties')
    parser.add_argument('--channel', choices=('stable', 'preview'), default='stable')
    args = parser.parse_args()
    try:
        if os.environ.get('GITHUB_ACTIONS') != 'true':
            raise ValueError('This publishing command may only run in GitHub Actions.')
        tag = os.environ.get('RELEASE_TAG', '')
        metadata = release_metadata(args.version_properties.read_text(), tag)
        updated = publish(GitHubApi(os.environ.get('GH_TOKEN', '')),
                          os.environ.get('GITHUB_REPOSITORY', ''), tag, metadata, json.loads(args.artifact.read_text()), args.channel)
        print(f'{args.channel} manifest updated.' if updated else f'{args.channel} manifest is already current or newer; unchanged.')
    except (ValueError, OSError, KeyError, TypeError, ApiError, URLError) as error:
        print(f'Version manifest update failed: {error}', file=sys.stderr)
        sys.exit(1)


if __name__ == '__main__':
    main()
