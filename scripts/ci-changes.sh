#!/usr/bin/env bash
# Prints what a pull request needs of the Build workflow, as GitHub step outputs: build=true|false (the tests, lint and
# the rest) and release=true|false (the release APK). Reads EVENT (github.event_name) and BASE (the pull request's base
# commit), and compares BASE with HEAD, the pull request merged into its base.
#
# Everything runs unless the change is shown to touch less: anything but a pull request, a comparison that fails or
# finds nothing, and any file not known to be documentation or a test count as code.
set -u

build=true
release=true
# Without renames, a file moved lists the path it left as well as the one it came to: moved out of app/ unchanged,
# it is still a change to the app.
if [ "${EVENT:-}" = pull_request ] && [ -n "${BASE:-}" ] && files=$(git diff --name-only --no-renames "$BASE" HEAD) && [ -n "$files" ]; then
  build=false
  release=false
  while IFS= read -r file; do
    case "$file" in
      # Documentation: not built into the app, nor read by a test.
      docs/* | store/*) ;;
      # Tests are built and run, but are no part of the release APK. Anything else under app/ is.
      app/src/test/* | app/src/androidTest/*) build=true ;;
      app/*) build=true release=true ;;
      *.md) ;;
      *) build=true release=true ;;
    esac
  done <<< "$files"
fi

echo "build=$build release=$release" >&2
echo "build=$build"
echo "release=$release"
