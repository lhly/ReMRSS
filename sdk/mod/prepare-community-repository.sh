#!/usr/bin/env sh
# Prepare files for a separate, not-yet-published directory repository.
set -eu
source_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
if [ "$#" != 1 ] || [ -e "$1" ]; then
    echo "Usage: $0 NEW_DIRECTORY" >&2
    exit 1
fi
mkdir -p -- "$1/.github/workflows" "$1/entries"
cp "$source_dir/community/README.md" "$source_dir/community/catalog.py" "$source_dir/community/catalog_signature.py" \
   "$source_dir/community/index.json" "$1/"
cp "$source_dir/community/.github/CODEOWNERS" "$source_dir/community/.github/PULL_REQUEST_TEMPLATE.md" "$1/.github/"
cp "$source_dir/community/.github/workflows/catalog.yml" "$1/.github/workflows/"
cp "$source_dir/community/entries/.gitkeep" "$1/entries/"
cp "$source_dir/remrss_mod.py" "$source_dir/../../LICENSE" "$source_dir/../../NOTICE" "$1/"
