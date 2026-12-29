#!/usr/bin/env bash
# Makes a release for GitHub and for Google Play, from one tag and one build of GitHub's (docs/RELEASING.md, "The release script").
set -euo pipefail
# A crash of a program that holds a key must not leave its memory in a file.
ulimit -c 0

usage() {
  cat << 'END'
scripts/release.sh vX.Y.Z [options]            check and sign, then stop, so that the APK can be tried
scripts/release.sh vX.Y.Z --publish            check, sign and publish
scripts/release.sh STAGE vX.Y.Z [options]      one stage alone
scripts/release.sh vX.Y.Z --listing            shows what Google Play would get as the listing, and sends nothing
scripts/release.sh publish vX.Y.Z --listing    sends it, after a question

Stages:
  check          the checkout, the tag, and what GitHub built from it; waits for the build
  sign           the APK with the release key, then the bundle with the upload key
  publish        Google Play first, then GitHub, once both are signed

Options:
  --only MODULE  github or play alone
  --tag          before the check: looks at the commit, asks, then makes the signed tag and pushes it, which starts the build on GitHub
  --track NAME   the track of Google Play that gets the bundle, as a draft; internal without it. production asks once more
  --production   with publish or --publish: the bundle is no draft but a full release on the track production. Google reviews it and then shows
                 it to everybody, with no click in the Play Console. It asks once, and needs the service account
  --by-hand      the bundle is uploaded in the Play Console, also where there is a service account
  --local        takes the keys that POCTOS_RELEASE_KEYSTORE and POCTOS_PLAY_UPLOAD_KEYSTORE name on this computer, not those in OpenBao;
                 the upload is then by hand
  --allow-disk   lets a key be written to a disk for its step when there is no folder in memory
  --listing      only the texts and pictures of the tag, through the service account: no bundle, no notes of a version, no release. Google
                 takes them once a bundle of the tag is on the track that --track names; internal without it
  --head         instead of all that, before the tag: builds a bundle of the current commit on this computer, for a trial. It is no release

Run it again after it stopped: what is done is recognised. It runs on Linux.
END
}

ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
REPOSITORY=johnnycube/poctos
# shellcheck source=scripts/lib/secrets.sh
source "$ROOT/scripts/lib/secrets.sh"
# shellcheck source=scripts/lib/github.sh
source "$ROOT/scripts/lib/github.sh"
# shellcheck source=scripts/lib/play.sh
source "$ROOT/scripts/lib/play.sh"
refuse_xtrace
# stat, shred and flock are those of Linux, and macOS has an older bash.
[[ "$OSTYPE" == linux* ]] || stop "This runs on Linux."

wrong_usage() {
  usage >&2
  stop "$1"
}

STAGE='' TAG='' PUBLISH='' ONLY='' MAKE_TAG='' TRACK='' PRODUCTION='' BY_HAND='' LOCAL='' DISK='' LISTING='' HEAD_ONLY=''
while (($#)); do
  case "$1" in
    check | sign | publish)
      [[ -z "$STAGE" ]] || wrong_usage "One stage at a time, or none for all of them."
      STAGE="$1"
      ;;
    --publish) PUBLISH=yes ;;
    --only)
      ONLY="${2:-}"
      [[ "$ONLY" == github || "$ONLY" == play ]] || wrong_usage "--only takes github or play."
      shift
      ;;
    --tag) MAKE_TAG=yes ;;
    --track)
      TRACK="${2:-}"
      [[ "$TRACK" =~ ^[A-Za-z0-9][A-Za-z0-9._-]*$ ]] || wrong_usage "--track takes the name of a track."
      shift
      ;;
    --production) PRODUCTION=yes ;;
    --by-hand) BY_HAND=yes ;;
    --local) LOCAL=yes ;;
    --allow-disk) DISK=yes ;;
    --listing) LISTING=yes ;;
    --head) HEAD_ONLY=yes ;;
    -h | --help)
      usage
      exit 0
      ;;
    -*) wrong_usage "There is no option $1." ;;
    *)
      [[ -z "$TAG" ]] || wrong_usage "One version at a time."
      TAG="$1"
      ;;
  esac
  shift
done
[[ -n "$TAG" ]] || wrong_usage "Which version?"
[[ "$TAG" =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ ]] || stop "A version looks like v1.2.3."
[[ -z "$STAGE" || -z "$PUBLISH$MAKE_TAG" ]] || wrong_usage "--publish and --tag go without a stage."
[[ -z "$HEAD_ONLY" || -z "$STAGE$PUBLISH$MAKE_TAG$ONLY" ]] || wrong_usage "--head goes alone."
if [[ -n "$PRODUCTION" ]]; then
  [[ -z "$TRACK$BY_HAND$LOCAL$LISTING" && "$ONLY" != github ]] ||
    wrong_usage "--production goes without --track, --by-hand, --local, --listing and --only github."
  [[ "$STAGE" == publish || -n "$PUBLISH" ]] || wrong_usage "--production goes with publish or --publish."
  TRACK=production
fi
TRACK="${TRACK:-internal}"
if [[ -n "$LISTING" ]]; then
  [[ -z "$MAKE_TAG$ONLY$BY_HAND$LOCAL$HEAD_ONLY" && (-z "$STAGE" || "$STAGE" == publish) ]] ||
    wrong_usage "--listing goes alone or with publish, --track and --allow-disk."
  ONLY=play
fi

cd -- "$ROOT"
if play_missing; then
  [[ "$ONLY" != play && -z "$HEAD_ONLY$PRODUCTION" ]] || stop "$PLAY_MISSING"
  printf 'Google Play is left out: %s\n' "$PLAY_MISSING"
  ONLY=github
fi
need_tools git gh python3 flock
if [[ "$ONLY" != github ]]; then need_tools mise; fi
read_settings
# Two runs at once would take each other's files away, or send a bundle twice. The lock goes with the last program of this run.
mkdir -p build
exec {LOCK}> build/release.lock
flock -n "$LOCK" || stop "Another run of this script is not over yet in this checkout."

section() { printf '\n== %s\n' "$1"; }
wants() { [[ -z "$ONLY" || "$ONLY" == "$1" ]]; }

# Both modules are made of the same files of the same draft. The tools that sign get and check them again, each for itself.
check_stage() {
  section "Check $TAG"
  github_check
}

# One after the other: a key is gone before the next one comes.
sign_stage() {
  if wants github; then
    section "Sign the APK for GitHub"
    github_sign
  fi
  if wants play; then
    section "Sign the bundle for Google Play"
    play_sign
  fi
}

# Nothing goes out before both are there. Google can refuse an upload, and a public release cannot be taken back: so GitHub is last.
publish_stage() {
  section "Look at what is signed"
  if wants github; then github_ready; fi
  if wants play; then play_ready; fi
  if wants play; then
    section "Google Play"
    play_publish
  fi
  if wants github; then
    section "GitHub"
    github_publish
  fi
}

# Copied as it stands, a command without --production leaves a draft on Google Play. So both are named, each with what it does.
publish_next() {
  local command="scripts/release.sh publish $TAG${ONLY:+ --only $ONLY}"
  if ! wants play; then
    printf 'Then: %s\n' "$command"
    return 0
  fi
  cat << END
Then one of these. With --production the bundle goes straight to production, for everybody once Google has reviewed it:
  $command --production
Without it, it is only a draft on the track internal, or uploaded by hand:
  $command
END
}

if [[ -n "$HEAD_ONLY" ]]; then
  play_rehearse
  exit 0
fi
if [[ -n "$LISTING" ]]; then
  section "The listing of $TAG on Google Play"
  play_listing
  exit 0
fi
if [[ -n "$MAKE_TAG" ]]; then github_tag; fi
if [[ -z "$STAGE" || "$STAGE" == check ]]; then check_stage; fi
if [[ -z "$STAGE" || "$STAGE" == sign ]]; then sign_stage; fi
if [[ "$STAGE" == publish || -n "$PUBLISH" ]]; then
  publish_stage
elif [[ "$STAGE" != check ]]; then
  section "Signed, and nothing is public"
  if wants github; then github_next; fi
  publish_next
fi
