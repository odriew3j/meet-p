# Creates labels, milestones, issues and a GitHub Project for Meet-P.
# Requirements: GitHub CLI (winget install GitHub.cli), then:
#   gh auth login
#   gh auth refresh -s project      (needed for GitHub Projects)
# Run from the repository root:  .\scripts\setup-github.ps1
$ErrorActionPreference = "Stop"
$owner = "odriew3j"
$repo = "$owner/meet-p"

# Labels (bug, enhancement and documentation already exist by default).
$labels = @{ networking = "0E8A16"; mobile = "5319E7"; ui = "FBCA04"; "course-requirement" = "B60205" }
foreach ($name in $labels.Keys) {
    gh label create $name --color $labels[$name] --repo $repo --force | Out-Null
}

# Milestones.
$milestones = @(
    "v0.2 Media quality",
    "v0.3 Network analysis",
    "v1.0 Platform"
)
foreach ($title in $milestones) {
    gh api "repos/$repo/milestones" -f title="$title" | Out-Null
}

# Project board.
$project = gh project create --owner $owner --title "Meet-P Roadmap" --format json | ConvertFrom-Json
gh project link $project.number --owner $owner --repo $repo | Out-Null

# Issues: title, labels, milestone, body.
$issues = @(
    @{ t = "Course: capture Wireshark pcaps for the 3 scenarios"; l = "documentation,networking,course-requirement"; m = "v0.3 Network analysis";
       b = "Signaling connection, media stream, disconnect/reconnect. See docs/test-plan.md." },
    @{ t = "Course: bad-network tests (tc netem / Clumsy) and results table"; l = "documentation,networking,course-requirement"; m = "v0.3 Network analysis";
       b = "Delay, loss and bandwidth limits. Fill the results table in docs/test-plan.md." },
    @{ t = "Course: measure real bandwidth and update media-model.md"; l = "documentation,networking,course-requirement"; m = "v0.3 Network analysis";
       b = "Replace the estimate (about 1.5 Mbit/s per client) with captured numbers." },
    @{ t = "Move media transport from WebSocket/TCP to UDP"; l = "enhancement,networking"; m = "v0.2 Media quality";
       b = "Custom media transport over UDP (bonus). Compare with TCP under packet loss." },
    @{ t = "System audio sharing during screen share (F6.4)"; l = "enhancement"; m = "v0.2 Media quality"; b = "Bonus requirement F6.4." },
    @{ t = "Select camera/microphone before and during the meeting (F3.6)"; l = "enhancement,ui"; m = "v0.2 Media quality"; b = "Bonus requirement F3.6." },
    @{ t = "Highlight the active speaker (F3.7)"; l = "enhancement,ui"; m = "v0.2 Media quality"; b = "Bonus requirement F3.7." },
    @{ t = "Persian (RTL) user interface"; l = "enhancement,ui"; m = "v1.0 Platform"; b = "Bonus: Persian and right-to-left layout." },
    @{ t = "Room password, host lock and waiting room (F1.6)"; l = "enhancement"; m = "v1.0 Platform"; b = "Bonus requirement F1.6." },
    @{ t = "Chat history for newcomers (F5.4) and private messages (F5.5)"; l = "enhancement"; m = "v1.0 Platform"; b = "Bonus requirements F5.4 and F5.5." },
    @{ t = "Mobile client (Flutter or React Native)"; l = "enhancement,mobile"; m = "v1.0 Platform"; b = "Reuse the same JSON and binary protocol documented in README.md." },
    @{ t = "Add tests for chat limits, rate limiting and reconnect with token"; l = "enhancement"; m = "v0.3 Network analysis"; b = "Extend tests/test_server.py." }
)
foreach ($i in $issues) {
    $url = gh issue create --repo $repo --title $i.t --label $i.l --milestone $i.m --body $i.b
    gh project item-add $project.number --owner $owner --url $url | Out-Null
    Write-Host "Created: $url"
}
Write-Host "Done. Project: $($project.url)"
