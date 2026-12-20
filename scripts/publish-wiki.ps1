# Publishes README and docs/ to the GitHub Wiki.
# Before the first run, create any page once in the browser (Wiki > Create the first page),
# because the wiki git repository only exists after that.
#   .\scripts\publish-wiki.ps1
$ErrorActionPreference = "Stop"
$wikiUrl = "https://github.com/odriew3j/meet-p.wiki.git"
$tmp = Join-Path $env:TEMP "meet-p-wiki"
if (Test-Path $tmp) { Remove-Item $tmp -Recurse -Force }
git clone $wikiUrl $tmp
Copy-Item README.md (Join-Path $tmp "Home.md") -Force
Copy-Item docs\architecture.md (Join-Path $tmp "Architecture.md") -Force
Copy-Item docs\media-model.md (Join-Path $tmp "Media-Model.md") -Force
Copy-Item docs\deployment.md (Join-Path $tmp "Deployment.md") -Force
Copy-Item docs\test-plan.md (Join-Path $tmp "Test-Plan.md") -Force
Set-Location $tmp
git add -A
git commit -m "docs: sync wiki from repository docs"
git push
Set-Location -
Write-Host "Wiki updated: https://github.com/odriew3j/meet-p/wiki"
