# اجرای لوکال Meet-P روی شبکهٔ محلی (اکسس‌پوینت یا هات‌اسپات)
Set-Location $PSScriptRoot
if (Test-Path ".venv\Scripts\python.exe") {
    & ".venv\Scripts\python.exe" scripts\run_local.py @args
} elseif (Get-Command py -ErrorAction SilentlyContinue) {
    py -3 scripts\run_local.py @args
} else {
    python scripts\run_local.py @args
}
