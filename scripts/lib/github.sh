# shellcheck shell=bash
# Sourced by scripts/release.sh: the tag, and the half of a release that is on GitHub. tools/sign-release.py does the work.

# The documented step 4 of "Release steps". tools/check-release.py says what is wrong with the commit.
github_tag() {
  local signers
  section "Tag $TAG"
  [[ "$(git branch --show-current)" == main ]] || stop "The checkout is not on main."
  [[ -z "$(git status --porcelain)" ]] || stop "The checkout has changes."
  signers="$(git config --type=path --get gpg.ssh.allowedSignersFile)" ||
    stop "git's setting gpg.ssh.allowedSignersFile is not set (docs/RELEASING.md, \"The keys your computer trusts\")."
  [[ -f "$signers" ]] || stop "git's setting gpg.ssh.allowedSignersFile names no file."
  git -c gpg.minTrustLevel=fully verify-commit HEAD || stop "HEAD has no good signature by a key that this computer trusts."
  git fetch --quiet --tags origin '+refs/heads/main:refs/remotes/origin/main'
  tools/check-release.py "$TAG" || stop "$TAG cannot be tagged. If the tag is there already, leave out --tag."
  tools/check-library-signatures.py || stop "The files of talos-kmp do not fit."
  printf '\nThe tag %s goes on this commit, and cannot be moved once it is pushed:\n\n' "$TAG"
  git --no-pager log -1 --stat --format='%H%n%an, %ad%n%n%B' HEAD
  printf '\n'
  confirm "Is its CI green, and did the minified check pass? Then it is tagged and pushed." || stop "Not tagged."
  git tag -s "$TAG" -m "poctos ${TAG#v}"
  tools/check-release.py --tagged "$TAG" || stop "The tag is not right. It is on this computer only: git tag -d $TAG"
  git push origin "refs/tags/$TAG" ||
    stop "The tag is on this computer only. Push it with git push origin $TAG, then run this without --tag."
}

# Until the workflow has made the draft. Whether the draft is right is for tools/sign-release.py to say.
wait_for_draft() {
  local run='' try
  if gh release view "$TAG" --repo "$REPOSITORY" > /dev/null 2>&1; then return 0; fi
  # A run shows up some seconds after the push.
  for try in 1 2 3 4 5 6; do
    run="$(gh run list --repo "$REPOSITORY" --workflow release.yml --branch "$TAG" --limit 1 --json databaseId --jq '.[0].databaseId // empty')" ||
      stop "GitHub did not say whether the workflow runs."
    [[ -z "$run" && "$try" != 6 ]] || break
    sleep "${POCTOS_WAIT_SECONDS:-10}"
  done
  [[ -n "$run" ]] || stop "There is no draft $TAG and no run of release.yml for it. Is the tag pushed?"
  printf 'Waiting for GitHub to build %s, run %s.\n' "$TAG" "$run"
  gh run watch "$run" --repo "$REPOSITORY" --exit-status || stop "The run $run did not succeed (docs/RELEASING.md, \"If a step fails\")."
}

github_check() {
  # The checkout and the tag first: they need no wait.
  tools/sign-release.py --check "$TAG"
  wait_for_draft
  tools/sign-release.py --check-draft "$TAG"
}

github_sign() {
  local code=0
  tools/sign-release.py --signed --no-publish "$TAG" || code=$?
  # 3: there is something to sign. Only then is the key loaded.
  case "$code" in
    0) return 0 ;;
    3) ;;
    *) exit "$code" ;;
  esac
  if [[ -z "$LOCAL" ]]; then load_key release; fi
  tools/sign-release.py --no-publish "$TAG"
  forget_secret
}

github_ready() {
  tools/sign-release.py --signed --no-publish "$TAG" || stop "The APK is not ready, so nothing was published. scripts/release.sh sign $TAG"
}

github_publish() { tools/sign-release.py --signed "$TAG"; }

github_next() {
  cat << END
Before it goes public (docs/RELEASING.md, "Sign and publish"):
  - build the tag yourself in another clone and compare it with the signed APK,
  - try the signed APK on a phone. If the release is not public yet, it is in
    $ROOT/build/signing/$TAG
END
}
