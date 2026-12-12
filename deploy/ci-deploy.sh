#!/usr/bin/env bash
set -euo pipefail

# Only executed by the deployment step; never print key or server env values.
: "${VPS_HOST:?}" "${VPS_PORT:?}" "${VPS_USER:?}" "${VPS_SSH_KEY:?}" "${VPS_KNOWN_HOSTS:?}"
: "${BUNDLE:?}" "${RELEASE_ID:?}"
[[ "$VPS_HOST" =~ ^[a-zA-Z0-9][a-zA-Z0-9.-]*$ ]]
[[ "$VPS_USER" =~ ^[a-z_][a-z0-9_-]*$ ]]
[[ "$VPS_PORT" =~ ^[0-9]{1,5}$ ]] && (( 10#$VPS_PORT > 0 && 10#$VPS_PORT < 65536 ))
[[ "$RELEASE_ID" =~ ^[a-zA-Z0-9][a-zA-Z0-9._-]{0,100}$ ]]
umask 077
ssh_dir=$(mktemp -d)
trap 'rm -f "$ssh_dir/key" "$ssh_dir/known_hosts" "$ssh_dir/config"; rmdir "$ssh_dir"' EXIT
printf '%s\n' "$VPS_SSH_KEY" > "$ssh_dir/key"
printf '%s\n' "$VPS_KNOWN_HOSTS" > "$ssh_dir/known_hosts"
lookup="$VPS_HOST"
if (( 10#$VPS_PORT != 22 )); then lookup="[$VPS_HOST]:$VPS_PORT"; fi
ssh-keygen -F "$lookup" -f "$ssh_dir/known_hosts" > /dev/null
cat > "$ssh_dir/config" <<EOF
Host studyconnect-vps
    HostName $VPS_HOST
    Port $VPS_PORT
    User $VPS_USER
    IdentityFile "$ssh_dir/key"
    UserKnownHostsFile "$ssh_dir/known_hosts"
    StrictHostKeyChecking yes
    IdentitiesOnly yes
    BatchMode yes
    ConnectTimeout 15
    ServerAliveInterval 15
    ServerAliveCountMax 3
EOF

# This check neither stops the application nor changes its release.
ssh -F "$ssh_dir/config" studyconnect-vps \
  'test -d /opt/studyconnect/incoming && python3 /opt/studyconnect/current/deploy/runtime.py preflight'
scp -F "$ssh_dir/config" "$BUNDLE" "studyconnect-vps:/opt/studyconnect/incoming/$RELEASE_ID.tar.gz"
scp -F "$ssh_dir/config" deploy/runtime.py "studyconnect-vps:/opt/studyconnect/incoming/$RELEASE_ID.py"
checksum=$(sha256sum "$BUNDLE" | cut -d ' ' -f 1)
printf '%s  %s.tar.gz\n' "$checksum" "$RELEASE_ID" | \
  ssh -F "$ssh_dir/config" studyconnect-vps \
  "cd /opt/studyconnect/incoming && sha256sum -c - && python3 '$RELEASE_ID.py' deploy --archive '/opt/studyconnect/incoming/$RELEASE_ID.tar.gz' --release '$RELEASE_ID'"
