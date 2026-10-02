# One-command backend deploy: copies backend/ to the Ubuntu server over
# Tailscale, applies additive migrations, rebuilds the api image, and restarts the API container.
#
# Usage (from a PowerShell prompt, in this folder):
#   .\deploy-backend.ps1
#
# Requires: Windows OpenSSH client (built into Windows 10/11 -- ssh.exe and
# scp.exe should already be on PATH) and your SSH key already accepted by
# the server (i.e. you can already run `ssh aminul@100.115.158.49` without
# being prompted to set anything up for the first time).

$ErrorActionPreference = "Stop"

$ServerUser   = "aminul"
$ServerHost   = "100.115.158.49"          # Tailscale IP of the Ubuntu server
$ServerPath   = "/home/aminul/docker/projects/rokto" # absolute project root on the server
$LocalBackend = Join-Path $PSScriptRoot "backend"
$LocalCompose = Join-Path $PSScriptRoot "infra\docker-compose.yml"

Write-Host "==> Copying backend/ to ${ServerUser}@${ServerHost}:${ServerPath}/ ..." -ForegroundColor Cyan
scp -r $LocalBackend "${ServerUser}@${ServerHost}:${ServerPath}/"
if ($LASTEXITCODE -ne 0) { throw "Backend copy failed with exit code $LASTEXITCODE" }

Write-Host "==> Updating the remote Docker Compose definition ..." -ForegroundColor Cyan
scp $LocalCompose "${ServerUser}@${ServerHost}:${ServerPath}/infra/docker-compose.yml"
if ($LASTEXITCODE -ne 0) { throw "Compose-file copy failed with exit code $LASTEXITCODE" }

Write-Host "==> Rebuilding and restarting the api container on the server ..." -ForegroundColor Cyan
$remoteCmd = @"
set -e
cd $ServerPath
if grep -q '^REQUEST_RADIUS_KM=' infra/.env; then
  sed -i 's/^REQUEST_RADIUS_KM=.*/REQUEST_RADIUS_KM=50/' infra/.env
else
  printf '\nREQUEST_RADIUS_KM=50\n' >> infra/.env
fi
if grep -q '^PRIVACY_OPERATOR_NAME=' infra/.env; then
  sed -i 's|^PRIVACY_OPERATOR_NAME=.*|PRIVACY_OPERATOR_NAME="Md Aminul Islam"|' infra/.env
else
  printf '\nPRIVACY_OPERATOR_NAME="Md Aminul Islam"\n' >> infra/.env
fi
if grep -q '^PRIVACY_CONTACT_EMAIL=' infra/.env; then
  sed -i 's|^PRIVACY_CONTACT_EMAIL=.*|PRIVACY_CONTACT_EMAIL=privacy@scholarpath.au|' infra/.env
else
  printf '\nPRIVACY_CONTACT_EMAIL=privacy@scholarpath.au\n' >> infra/.env
fi
if grep -q '^PUBLIC_BASE_URL=' infra/.env; then
  sed -i 's|^PUBLIC_BASE_URL=.*|PUBLIC_BASE_URL=https://rokto.scholarpath.au|' infra/.env
else
  printf '\nPUBLIC_BASE_URL=https://rokto.scholarpath.au\n' >> infra/.env
fi
echo '--- blood-match radius: 50 km ---'
echo '--- verifying uploaded compose file ---'
test -f infra/docker-compose.yml
grep -qE '^[[:space:]]+postgres:' infra/docker-compose.yml || { echo 'ERROR: uploaded compose file has no postgres service' >&2; exit 1; }
echo '--- compose services detected on server ---'
docker compose --env-file infra/.env -f infra/docker-compose.yml config --services
docker compose --env-file infra/.env -f infra/docker-compose.yml up -d postgres
docker compose --env-file infra/.env -f infra/docker-compose.yml exec -T postgres sh -c 'until pg_isready -U postgres; do sleep 2; done' < /dev/null
echo '--- applying additive database migrations ---'
for migration in 0002_match_confirmation.sql 0003_healthcare_facilities.sql 0004_request_location_provenance.sql 0005_donor_status.sql 0006_unlisted_facility_review.sql 0007_interaction_feedback.sql 0008_match_state_revision.sql; do
  docker compose --env-file infra/.env -f infra/docker-compose.yml exec -T postgres psql -v ON_ERROR_STOP=1 -U postgres -d roktobondhu -f "/docker-entrypoint-initdb.d/`$migration" < /dev/null
done
docker compose --env-file infra/.env -f infra/docker-compose.yml build api
docker compose --env-file infra/.env -f infra/docker-compose.yml up -d api
echo '--- api container started at: ---'
docker inspect -f '{{.State.StartedAt}}' rokto_api
"@

# PowerShell here-strings use CRLF on Windows. Strip carriage returns before
# passing the script to the Linux shell; otherwise arguments become e.g.
# "postgres\r" and Docker Compose reports a misleading missing-service error.
$remoteCmd = $remoteCmd.Replace("`r", "")
$remoteCmd | ssh "${ServerUser}@${ServerHost}" "bash -s"
if ($LASTEXITCODE -ne 0) { throw "Remote deployment failed with exit code $LASTEXITCODE" }

Write-Host "==> Done. Re-test the app now." -ForegroundColor Green
