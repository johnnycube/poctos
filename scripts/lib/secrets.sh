# shellcheck shell=bash
# Sourced by scripts/release.sh: gets one secret at a time from OpenBao, for the length of one step (docs/RELEASING.md, "The release
# script"). What makes a release right is checked by the tools under tools/, not here.
#
# Settings, from the environment or else from ~/.config/poctos/release.env, a file of lines NAME=value or NAME="value". No secret belongs in it:
#
#   BAO_ADDR                         the address of the OpenBao server
#   POCTOS_BAO_MOUNT                 the KV version 2 mount; kv without it
#   POCTOS_BAO_RELEASE_PATH          the entry of the release key; projects/poctos/android without it
#   POCTOS_BAO_UPLOAD_PATH           the entry of the upload key; projects/poctos/play-upload-key without it
#   POCTOS_BAO_ACCOUNT_PATH          the entry of the service account for Google Play; projects/poctos/play-service-account without it
#   POCTOS_RELEASE_KEYSTORE, POCTOS_PLAY_UPLOAD_KEYSTORE, each also with _PASSWORD_FILE
#                                    where the keystores and their password files lie on this computer, for --local

stop() {
  printf 'STOPPED: %s\n' "$*" >&2
  exit 1
}

# With xtrace bash would print what it runs. No secret is in a variable or an argument here, and it stays refused all the same.
refuse_xtrace() {
  case $- in *x*) stop "Not with set -x or bash -x: a trace does not belong beside a key." ;; esac
}

need_tools() {
  local tool
  for tool in "$@"; do
    command -v "$tool" > /dev/null || stop "$tool is not there."
  done
}

read_settings() {
  local file="${XDG_CONFIG_HOME:-$HOME/.config}/poctos/release.env" line name value number=0
  [[ -e "$file" ]] || return 0
  while IFS= read -r line || [[ -n "$line" ]]; do
    number=$((number + 1))
    line="${line%$'\r'}"
    [[ "$line" =~ ^[[:space:]]*(#.*)?$ ]] && continue
    name="${line%%=*}"
    case "$name" in
      BAO_ADDR | POCTOS_BAO_MOUNT | POCTOS_BAO_RELEASE_PATH | POCTOS_BAO_UPLOAD_PATH | POCTOS_BAO_ACCOUNT_PATH | \
        POCTOS_RELEASE_KEYSTORE | POCTOS_RELEASE_KEYSTORE_PASSWORD_FILE | \
        POCTOS_PLAY_UPLOAD_KEYSTORE | POCTOS_PLAY_UPLOAD_KEYSTORE_PASSWORD_FILE) ;;
      # Not the line itself: somebody may have put a secret there.
      *) stop "Line $number of $file is no setting that belongs there; scripts/lib/secrets.sh lists them." ;;
    esac
    value="${line#*=}"
    if [[ "$value" =~ ^\"(.*)\"$ || "$value" =~ ^\'(.*)\'$ ]]; then value="${BASH_REMATCH[1]}"; fi
    # The environment wins.
    [[ -n "${!name:-}" ]] || export "$name=$value"
  done < "$file"
}

# yes only for the word itself; no answer is a no.
confirm() {
  local answer=''
  printf '%s Type yes: ' "$1"
  read -r answer || true
  [[ "$answer" == yes ]]
}

SECRET_FOLDER=
SECRET_ON_DISK=
SECRET_PREFIX=

# Takes the secret away again, with the settings that name it.
forget_secret() {
  if [[ -n "$SECRET_FOLDER" ]]; then
    # In memory there is nothing to overwrite. On a disk shred tries; a file system that writes elsewhere, or an SSD, may keep a copy.
    if [[ -n "$SECRET_ON_DISK" ]]; then
      find "$SECRET_FOLDER" -type f -exec shred -u -- {} + || true
    fi
    rm -rf -- "$SECRET_FOLDER"
    SECRET_FOLDER=
  fi
  if [[ -n "$SECRET_PREFIX" ]]; then
    unset "${SECRET_PREFIX}_KEYSTORE" "${SECRET_PREFIX}_KEYSTORE_PASSWORD_FILE" "${SECRET_PREFIX}_KEY_ALIAS"
    SECRET_PREFIX=
  fi
}

make_secret_folder() {
  local base="${XDG_RUNTIME_DIR:-}" kind
  # Never two at once.
  forget_secret
  if [[ -z "$base" ]]; then
    [[ -n "$DISK" ]] || stop "XDG_RUNTIME_DIR is not set, so there is no folder in memory for the key. --allow-disk takes a temporary one."
    base="${TMPDIR:-/tmp}"
  fi
  kind="$(stat -f -c %T -- "$base")" || stop "$base cannot be looked at."
  if [[ "$kind" != tmpfs ]]; then
    [[ -n "$DISK" ]] || stop "$base is on $kind and not in memory (tmpfs). --allow-disk writes the key there all the same."
    SECRET_ON_DISK=yes
  fi
  # Bash runs these when the command that it waits for has ended, so no key goes away under a tool that still signs with it.
  trap forget_secret EXIT
  trap 'exit 129' HUP
  trap 'exit 130' INT
  trap 'exit 143' TERM
  SECRET_FOLDER="$(umask 077 && mktemp -d -- "$base/poctos-release.XXXXXXXX")" || stop "No folder for the key in $base."
}

need_login() {
  local name
  need_tools bao python3
  [[ -n "${BAO_ADDR:-}" ]] || stop "BAO_ADDR is not set; it is the address of the OpenBao server. Set it, or put it into ~/.config/poctos/release.env."
  # The secrets travel over this connection.
  [[ "$BAO_ADDR" =~ ^https://|^http://(127\.0\.0\.1|localhost)(:|/|$) ]] || stop "BAO_ADDR does not begin with https://."
  # bao would believe any server, or go to another address than the one just looked at.
  for name in BAO_SKIP_VERIFY VAULT_SKIP_VERIFY BAO_AGENT_ADDR VAULT_AGENT_ADDR; do
    [[ -z "${!name:-}" ]] || stop "$name is set. The secrets come only from BAO_ADDR, over a connection that is checked: unset it."
  done
  export BAO_ADDR
  # What it prints names the token, so none of it is shown.
  bao token lookup > /dev/null 2>&1 || stop "OpenBao knows no valid login. With BAO_ADDR set to your server:
  bao login -method=oidc
If the server cannot be reached (bao status), --local signs with the keystores on this computer."
}

# load_secret <release|upload|account> <path>: writes the entry into a new folder. What unpack_secret.py prints is in SECRET_NAME.
load_secret() {
  local mount="${POCTOS_BAO_MOUNT:-kv}"
  refuse_xtrace
  need_login
  make_secret_folder
  SECRET_NAME="$(bao kv get -mount="$mount" -format=json "$2" | python3 -I -B "$ROOT/scripts/lib/unpack_secret.py" "$1" "$SECRET_FOLDER")" ||
    stop "Nothing was loaded from $mount/$2."
}

# load_key <release|upload>: sets what tools/sign-release.py, tools/sign-bundle.py and Gradle read.
load_key() {
  local prefix path
  case "$1" in
    release) prefix=POCTOS_RELEASE path="${POCTOS_BAO_RELEASE_PATH:-projects/poctos/android}" ;;
    upload) prefix=POCTOS_PLAY_UPLOAD path="${POCTOS_BAO_UPLOAD_PATH:-projects/poctos/play-upload-key}" ;;
    *) stop "There is no key $1." ;;
  esac
  load_secret "$1" "$path"
  SECRET_PREFIX="$prefix"
  # Gradle would take a password from the environment before the one of the file, and the tools refuse one.
  unset "${prefix}_KEYSTORE_PASSWORD"
  export "${prefix}_KEYSTORE=$SECRET_FOLDER/key.p12" "${prefix}_KEYSTORE_PASSWORD_FILE=$SECRET_FOLDER/key.p12.password" \
    "${prefix}_KEY_ALIAS=$SECRET_NAME"
}

account_path() { printf '%s' "${POCTOS_BAO_ACCOUNT_PATH:-projects/poctos/play-service-account}"; }

# Whether OpenBao has an entry of the service account. Anything but a clear no stops: a login without the right must not look like one.
# It reads the entry and throws it away: "bao kv metadata get" would need a right of its own. The words are those of bao 2.7.3.
has_account() {
  local said
  need_login
  said="$(bao kv get -mount="${POCTOS_BAO_MOUNT:-kv}" -format=json "$(account_path)" 2>&1 > /dev/null)" && return 0
  [[ "$said" == *'No value found'* ]] && return 1
  stop "OpenBao did not say whether there is a service account for Google Play. --by-hand goes on without one.
$said"
}

# The service account for Google Play is then in SECRET_FOLDER/account.json.
load_account() { load_secret account "$(account_path)"; }
