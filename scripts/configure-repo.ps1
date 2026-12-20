# Configures repository settings: description, topics, features, security and branch protection.
# Requires: gh auth login (you are the repository admin). Run once from the repo root:
#   .\scripts\configure-repo.ps1
$repo = "odriew3j/meet-p"

function Step([string]$name, [scriptblock]$run) {
    $global:LASTEXITCODE = 0
    & $run | Out-Null
    if ($LASTEXITCODE -ne 0) { Write-Warning "FAILED: $name" } else { Write-Host "OK: $name" }
}

Step "Description, topics, features" {
    gh repo edit $repo --description "Client-server online meeting system (WebSocket signaling, media relay, screen share) for a Computer Networks course" `
        --add-topic websocket,video-conference,computer-networks,python,docker,wireshark `
        --enable-discussions --enable-wiki --enable-issues --enable-projects --delete-branch-on-merge
}
Step "Vulnerability alerts" { gh api -X PUT "repos/$repo/vulnerability-alerts" }
Step "Automated security fixes (Dependabot)" { gh api -X PUT "repos/$repo/automated-security-fixes" }
Step "Private vulnerability reporting" { gh api -X PUT "repos/$repo/private-vulnerability-reporting" }
Step "Secret scanning and push protection" {
    '{"security_and_analysis":{"secret_scanning":{"status":"enabled"},"secret_scanning_push_protection":{"status":"enabled"}}}' |
        gh api -X PATCH "repos/$repo" --input -
}
# Requires the CI jobs (test, docker) to pass before merging; admins can still bypass.
Step "Branch protection for master" {
    '{"required_status_checks":{"strict":true,"contexts":["test","docker"]},"enforce_admins":false,"required_pull_request_reviews":null,"restrictions":null}' |
        gh api -X PUT "repos/$repo/branches/master/protection" --input -
}
Write-Host "Done. Discussion categories are created in the web UI (Discussions > pencil icon)."
