# shellcheck shell=bash
# Sourced by scripts/release.sh: the half of a release that is on Google Play. tools/sign-bundle.py signs and checks the bundle; fastlane, at
# the version of scripts/fastlane, sends it with the listing.

PACKAGE=io.github.johnnycube.poctos

# Whether release.yml builds no bundle yet. PLAY_MISSING is then the reason, which tools/sign-release.py has.
play_missing() {
  PLAY_MISSING="$(sed -n 's/^NO_PLAY_BUNDLE = "\(.*\)"$/\1/p' "$ROOT/tools/sign-release.py")"
  [[ -n "$PLAY_MISSING" ]]
}

play_folder() { printf '%s' "$ROOT/build/play/$TAG"; }
play_bundle() { printf '%s/poctos-%s.aab' "$(play_folder)" "${TAG#v}"; }

# The note that this very bundle was uploaded. Google Play takes a version code once, so it is not signed or sent again.
play_note() { printf '%s  %s\n' "$(sha256sum < "$(play_bundle)" | cut -d ' ' -f 1)" "$1" > "$(play_folder)/uploaded"; }

play_uploaded() {
  local note sum
  note="$(play_folder)/uploaded"
  [[ -f "$note" && -f "$(play_bundle)" ]] || return 1
  sum="$(sha256sum < "$(play_bundle)" | cut -d ' ' -f 1)"
  [[ "$(< "$note")" == "$sum  "* ]] || return 1
  printf 'Uploaded before: %s. What comes next for it is in the Play Console.\n' "$(cut -d ' ' -f 3- "$note")"
}

play_sign() {
  local code=0
  if play_uploaded; then return 0; fi
  tools/sign-bundle.py --signed "$TAG" || code=$?
  case "$code" in
    0) return 0 ;;
    3) ;;
    *) exit "$code" ;;
  esac
  if [[ -z "$LOCAL" ]]; then load_key upload; fi
  tools/sign-bundle.py "$TAG"
  forget_secret
}

play_ready() {
  if play_uploaded; then return 0; fi
  tools/sign-bundle.py --signed "$TAG" || stop "The bundle is not ready, so nothing was published. scripts/release.sh sign $TAG"
}

play_publish() {
  if play_uploaded; then
    if [[ -n "$PRODUCTION" ]]; then play_promote_by_hand; fi
    return 0
  fi
  if [[ -n "$PRODUCTION" ]]; then
    has_account ||
      stop "OpenBao has no service account for Google Play, and --production needs it. Nothing was published. Without --production the upload is by hand."
    play_upload
    play_note "as a full release, track $TRACK"
  elif [[ -n "$BY_HAND$LOCAL" ]] || ! has_account; then
    play_upload_by_hand
    play_note "by hand"
  else
    play_upload
    play_note "as a draft, track $TRACK"
  fi
}

# --production came too late for this bundle, unless it is what sent it.
play_promote_by_hand() {
  if [[ "$(< "$(play_folder)/uploaded")" == *"  as a full release, "* ]]; then return 0; fi
  cat << END
--production changed nothing on Google Play: Google takes a bundle once, and this script moves none that is there.
To bring it to everybody, open its release in the Play Console: on a testing track take Promote release, Production; a draft on
production is only sent on.
END
}

play_upload_by_hand() {
  cat << END
Upload this file in the Play Console:
  $(play_bundle)
Testing, Internal testing, Create new release. The notes are in fastlane/metadata/android/en-US/changelogs of the tag.
docs/RELEASING.md, "Upload by hand", says what else to look at.
END
  confirm "Did Google Play take the bundle?" || stop "Nothing was published. Run this stage again when the bundle is there."
}

# Runs a command with fastlane's Ruby and gems, which lie under build/. Of the environment it gets only what is named here: no token, no
# address and no path of a key. The three settings of fastlane: it sends nothing about its use, looks for no newer version, and does not look
# its error messages up on GitHub.
play_fastlane() (
  while read -r name; do
    case "$name" in
      PATH | HOME | USER | LOGNAME | LANG | LC_* | TERM | TMPDIR | XDG_*) ;;
      MISE_DATA_DIR | MISE_CONFIG_DIR | MISE_CACHE_DIR | MISE_STATE_DIR | MISE_TRUSTED_CONFIG_PATHS) ;;
      http_proxy | https_proxy | no_proxy | HTTP_PROXY | HTTPS_PROXY | NO_PROXY | SSL_CERT_FILE | SSL_CERT_DIR) ;;
      # Bash keeps some of its own, which cannot be unset and say nothing.
      *) unset "$name" 2> /dev/null || true ;;
    esac
  done < <(compgen -e)
  BUNDLE_GEMFILE="$ROOT/scripts/fastlane/Gemfile" BUNDLE_PATH="$ROOT/build/fastlane" BUNDLE_APP_CONFIG="$ROOT/build/fastlane/config" \
    BUNDLE_FROZEN=true FASTLANE_OPT_OUT_USAGE=1 FASTLANE_SKIP_UPDATE_CHECK=1 FASTLANE_HIDE_GITHUB_ISSUES=1 \
    mise -C "$ROOT/scripts/fastlane" exec -- "$@" < /dev/null
)

play_metadata() { printf '%s/listing/fastlane/metadata/android' "$(play_folder)"; }

# The listing of the tag, not of what is checked out.
play_unpack_listing() {
  local listing
  listing="$(play_folder)/listing"
  rm -rf -- "$listing"
  mkdir -p -- "$listing"
  git archive "refs/tags/$TAG" fastlane/metadata/android | tar -x -C "$listing"
}

# play_supply <what to say when it fails> <options>. Everything goes in one edit of Google's: all of it is taken, or nothing.
play_supply() {
  local failed="$1"
  shift
  # The gems come before the account, and both signing keys are gone.
  forget_secret
  play_fastlane bundle install --quiet || stop "fastlane was not installed, so nothing was sent. Is scripts/fastlane trusted? mise trust scripts/fastlane"
  load_account
  play_fastlane bundle exec fastlane supply --package_name "$PACKAGE" --json_key "$SECRET_FOLDER/account.json" --track "$TRACK" \
    --metadata_path "$(play_metadata)" --sync_image_upload true "$@" || stop "$failed"
  forget_secret
}

play_upload() {
  local status=draft
  if [[ -n "$PRODUCTION" ]]; then
    status=completed
    confirm "This is no draft: the bundle goes to production as a full release. Google reviews it, and after the review shows it to everybody without \
another click, unless managed publishing is on in the Play Console." || stop "Nothing was published."
  elif [[ "${TRACK,,}" == production ]]; then
    confirm "The track is production, not a test. The bundle becomes a draft there." || stop "Nothing was published."
  fi
  play_unpack_listing
  play_supply "The upload failed, and nothing was published on GitHub (docs/RELEASING.md, \"If a step fails\")." \
    --aab "$(play_bundle)" --version_name "${TAG#v}" --release_status "$status"
  if [[ -n "$PRODUCTION" ]]; then
    printf 'Google Play has %s as a full release on the track %s. Everybody gets it once Google has reviewed it.\n' "$TAG" "$TRACK"
    printf 'Look under Publishing overview in the Play Console: with managed publishing, or after Google rejected a change, it waits there for you.\n'
    return 0
  fi
  printf 'Google Play has %s as a draft on the track %s. Send it on its way in the Play Console.\n' "$TAG" "$TRACK"
}

# The texts and the pictures of the tag alone. fastlane changes no track and no release for it: it only looks for the release with the tag's
# version code on the track, and stops where there is none. The notes of a version belong to its release, so they stay out.
play_listing() {
  local code
  tools/sign-release.py --check "$TAG"
  code="$(git show "refs/tags/$TAG:app-android/build.gradle.kts" | sed -n 's/^ *versionCode = \([0-9][0-9]*\)$/\1/p')"
  [[ "$code" =~ ^[0-9]+$ ]] || stop "The versionCode of $TAG cannot be read."
  play_unpack_listing
  printf 'The listing of %s:\n' "$TAG"
  (cd -- "$(play_metadata)" && find . -mindepth 2 \( -path './*/images/*.png' -o -path './*/*.txt' ! -path './*/*/*' \) -printf '  %P\n' | sort)
  if [[ -z "$STAGE$PUBLISH" ]]; then
    printf 'Nothing was sent. To send it: scripts/release.sh publish %s --listing --track %s\n' "$TAG" "$TRACK"
    return 0
  fi
  has_account || stop "OpenBao has no service account for Google Play, so nothing was sent. The listing can be changed by hand in the Play Console."
  confirm "It is no draft: Google reviews it, and may show it to everybody once it did." || stop "Nothing was sent."
  play_supply "Google Play did not take the listing. All of it is taken, or nothing." \
    --version_code "$code" --skip_upload_aab true --skip_upload_apk true --skip_upload_changelogs true
  printf 'Google Play has the listing of %s. No bundle was sent, and no release was changed.\n' "$TAG"
}

# Before there is a tag: a bundle of this commit, built here.
play_rehearse() {
  if [[ -z "$LOCAL" ]]; then load_key upload; fi
  tools/sign-bundle.py --head "$TAG"
  forget_secret
}
