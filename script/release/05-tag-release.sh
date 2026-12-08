#!/usr/bin/env bash
#
# Licensed to the Apache Software Foundation (ASF) under one
# or more contributor license agreements.  See the NOTICE file
# distributed with this work for additional information
# regarding copyright ownership.  The ASF licenses this file
# to you under the Apache License, Version 2.0 (the
# "License"); you may not use this file except in compliance
# with the License.  You may obtain a copy of the License at
#
#   http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing,
# software distributed under the License is distributed on an
# "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
# KIND, either express or implied.  See the License for the
# specific language governing permissions and limitations
# under the License.
#

set -euo pipefail

# Promotes an approved RC tag to the final release tag (AUTOMATION F).
#
# After the community vote passes on an RC (e.g. 10.3.0-rc2), this script
# creates the final release tag pointing to the same commit:
#
#   git tag 10.3.0 10.3.0-rc2
#
# By default the tag is created locally only.  Pass --push to publish it.
#
# Usage:
#   ./script/release/05-tag-release.sh --rc-tag <rc-tag> [--push] [--dry-run]
#
# Examples:
#   ./script/release/05-tag-release.sh --rc-tag 10.3.0-rc2
#   ./script/release/05-tag-release.sh --rc-tag 10.3.0-rc2 --push

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"

RC_TAG=""
PUSH=false
DRY_RUN=false

while [[ $# -gt 0 ]]; do
    case $1 in
        --rc-tag)
            RC_TAG="${2:-}"
            shift 2
            ;;
        --push)
            PUSH=true
            shift
            ;;
        --dry-run)
            DRY_RUN=true
            shift
            ;;
        *)
            echo "Unknown option: $1"
            echo "Usage: $0 --rc-tag <rc-tag> [--push] [--dry-run]"
            exit 1
            ;;
    esac
done

if [[ -z "${RC_TAG}" ]]; then
    echo "ERROR: --rc-tag is required."
    echo "Usage: $0 --rc-tag 10.3.0-rc2 [--push]"
    exit 1
fi

if [[ ! "${RC_TAG}" =~ -rc[0-9]+$ ]]; then
    echo "ERROR: --rc-tag must be an RC tag ending in -rc<N> (e.g. 10.3.0-rc2), got '${RC_TAG}'."
    exit 1
fi

# Derive the final release tag (strip -rcN suffix).
RELEASE_TAG="$(echo "${RC_TAG}" | sed 's/-rc[0-9]*$//')"

cd "${REPO_ROOT}"

# Verify the RC tag exists.
if ! git rev-parse "${RC_TAG}" &>/dev/null; then
    echo "ERROR: RC tag '${RC_TAG}' not found."
    echo "       Make sure you have fetched the tag: git fetch origin ${RC_TAG}"
    exit 1
fi

# Peel the RC tag to the commit it points to. The RC tag is annotated, so rev-parse without ^{commit}
# would return the tag object, and tagging it would create a nested tag instead of pointing at the commit.
RC_COMMIT="$(git rev-parse "${RC_TAG}^{commit}")"

# Verify the RC commit really carries the release version (project version in the root pom.xml,
# i.e. the first <version> after the </parent> block). Refuse to tag a wrong/unprepared commit.
RC_POM_VERSION="$(git show "${RC_COMMIT}:pom.xml" | awk '/<\/parent>/{p=1} p && /<version>/{gsub(/.*<version>|<\/version>.*/,""); print; exit}')"
if [[ "${RC_POM_VERSION}" != "${RELEASE_TAG}" ]]; then
    echo "ERROR: ${RC_TAG} (${RC_COMMIT:0:12}) has pom.xml version '${RC_POM_VERSION}', expected '${RELEASE_TAG}'."
    echo "       Refusing to create release tag '${RELEASE_TAG}' from a commit that does not carry that version."
    exit 1
fi

echo "========================================"
echo "Apache KIE repo — tag release"
echo "RC tag       : ${RC_TAG} (${RC_COMMIT:0:12})"
echo "Release tag  : ${RELEASE_TAG}"
echo "Push         : ${PUSH}"
echo "Dry run      : ${DRY_RUN}"
echo "========================================"

if [[ "${DRY_RUN}" == "true" ]]; then
    echo ""
    echo "[DRY RUN] Would execute:"
    echo "  git tag -a ${RELEASE_TAG} ${RC_TAG} -m \"Release ${RELEASE_TAG}\""
    if [[ "${PUSH}" == "true" ]]; then
        echo "  git push origin ${RELEASE_TAG}"
    fi
    exit 0
fi

# Make reruns idempotent: if a previous run already pushed the release tag (e.g. it failed in a
# later pipeline stage), reuse it as long as it points to the same commit as the RC tag.
if [[ "${PUSH}" == "true" ]] && git ls-remote --exit-code --tags origin "refs/tags/${RELEASE_TAG}" >/dev/null 2>&1; then
    # Annotated tags need the peeled ref (^{}) to get the commit; lightweight tags only have the plain ref.
    REMOTE_COMMIT="$(git ls-remote origin "refs/tags/${RELEASE_TAG}^{}" | awk '{print $1}')"
    if [[ -z "${REMOTE_COMMIT}" ]]; then
        REMOTE_COMMIT="$(git ls-remote origin "refs/tags/${RELEASE_TAG}" | awk '{print $1}')"
    fi
    if [[ "${REMOTE_COMMIT}" != "${RC_COMMIT}" ]]; then
        echo "ERROR: Tag '${RELEASE_TAG}' already exists on origin at ${REMOTE_COMMIT:0:12}, which differs from ${RC_TAG} (${RC_COMMIT:0:12})."
        exit 1
    fi
    echo ""
    echo "Tag ${RELEASE_TAG} already exists on origin at the same commit as ${RC_TAG}, skipping tag creation"
    exit 0
fi

echo ""
echo "--- Creating release tag ${RELEASE_TAG} at ${RC_TAG} ---"
git tag -a "${RELEASE_TAG}" "${RC_COMMIT}" -m "Release ${RELEASE_TAG}"

if [[ "${PUSH}" == "true" ]]; then
    echo ""
    echo "--- Pushing release tag ${RELEASE_TAG} to origin ---"
    git push origin "${RELEASE_TAG}"
fi

echo ""
echo "========================================"
echo "Release tag complete: ${RELEASE_TAG}"
if [[ "${PUSH}" == "false" ]]; then
    echo ""
    echo "Tag is LOCAL only. To push when ready:"
    echo "  git push origin ${RELEASE_TAG}"
fi
echo ""
echo "Next steps (AUTOMATION G — promote artifacts):"
echo "  1. Release the Nexus staging repository (manual, in https://repository.apache.org)."
echo "  2. Announce the release on dev@kie.apache.org."
echo "========================================"
