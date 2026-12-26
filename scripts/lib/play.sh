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
  if play_uploaded; then return 0; fi
  if [[ -n "$BY_HAND$LOCAL" ]] || ! has_account; then
    play_upload_by_hand
    play_note "by hand"
  else
    play_upload
    play_note "as a draft, track $TRACK"
  fi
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

# Everything goes in one edit of Google's: all of it is taken, or nothing.
play_upload() {
  local listing
  listing="$(play_folder)/listing"
  if [[ "${TRACK,,}" == production ]]; then
    confirm "The track is production, not a test. The bundle becomes a draft there." || stop "Nothing was published."
  fi
  # The listing of the tag, not of what is checked out.
  rm -rf -- "$listing"
  mkdir -p -- "$listing"
  git archive "refs/tags/$TAG" fastlane/metadata/android | tar -x -C "$listing"
  # The gems come before the account, and both signing keys are gone.
  forget_secret
  play_fastlane bundle install --quiet || stop "fastlane was not installed, so nothing was published. Is scripts/fastlane trusted? mise trust scripts/fastlane"
  load_account
  play_fastlane bundle exec fastlane supply --package_name "$PACKAGE" --json_key "$SECRET_FOLDER/account.json" --aab "$(play_bundle)" \
    --version_name "${TAG#v}" --track "$TRACK" --release_status draft --metadata_path "$listing/fastlane/metadata/android" \
    --sync_image_upload true ||
    stop "The upload failed, and nothing was published on GitHub (docs/RELEASING.md, \"If a step fails\")."
  forget_secret
  printf 'Google Play has %s as a draft on the track %s. Send it on its way in the Play Console.\n' "$TAG" "$TRACK"
}

# Before there is a tag: a bundle of this commit, built here.
play_rehearse() {
  if [[ -z "$LOCAL" ]]; then load_key upload; fi
  tools/sign-bundle.py --head "$TAG"
  forget_secret
}
