# Blind Hub: Google Sign-In ki config files ko apne-aap dhundhna, kholna (zip), sahi folder me rakhna.
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
function Say($m) { Write-Host $m }

Say 'Step 1 of 5: looking for Google config files (project, Downloads, Desktop)'
$dirs = @($root, (Join-Path $env:USERPROFILE 'Downloads'), (Join-Path $env:USERPROFILE 'Desktop')) | Where-Object { Test-Path $_ }
$tmp = Join-Path $env:TEMP 'bh-google'
if (Test-Path $tmp) { Remove-Item $tmp -Recurse -Force }
New-Item -ItemType Directory -Path $tmp | Out-Null
foreach ($d in $dirs) {
    Get-ChildItem -Path $d -Filter *.zip -File -ErrorAction SilentlyContinue | Where-Object { $_.Name -match 'google|oauth|client|firebase' } | ForEach-Object {
        try { Expand-Archive -Path $_.FullName -DestinationPath (Join-Path $tmp $_.BaseName) -Force; Say ('  Extracted: ' + $_.Name) } catch { Say ('  Could not extract: ' + $_.Name) }
    }
}
$services = $null
$secrets = @()
foreach ($d in $dirs) {
    if (-not $services) { $services = Get-ChildItem -Path $d -Filter 'google-services.json' -Recurse -Depth 2 -File -ErrorAction SilentlyContinue | Select-Object -First 1 }
    $secrets += @(Get-ChildItem -Path $d -Filter 'client_secret*.json' -Recurse -Depth 2 -File -ErrorAction SilentlyContinue)
}
if (-not $services) { $services = Get-ChildItem -Path $tmp -Filter 'google-services.json' -Recurse -File -ErrorAction SilentlyContinue | Select-Object -First 1 }
$secrets += @(Get-ChildItem -Path $tmp -Filter 'client_secret*.json' -Recurse -File -ErrorAction SilentlyContinue)

Say 'Step 2 of 5: moving files into the right folders'
$secDir = Join-Path $root 'secrets'
New-Item -ItemType Directory -Force -Path $secDir | Out-Null
if ($services) {
    Copy-Item -Path $services.FullName -Destination (Join-Path $root 'app\google-services.json') -Force
    Say '  google-services.json -> app\'
} else {
    Say '  google-services.json not found. It is optional, skipping.'
}
foreach ($f in ($secrets | Sort-Object FullName -Unique)) {
    $dest = Join-Path $secDir $f.Name
    if ($f.FullName -ne $dest) { Move-Item -Path $f.FullName -Destination $dest -Force }
    Say ('  ' + $f.Name + ' -> secrets\ (kept out of Git)')
}

Say 'Step 3 of 5: reading the Web Client ID'
$cid = $null
foreach ($f in (Get-ChildItem -Path $secDir -Filter 'client_secret*.json' -File -ErrorAction SilentlyContinue)) {
    try {
        $j = Get-Content -Path $f.FullName -Raw -Encoding UTF8 | ConvertFrom-Json
        if ($j.web -and $j.web.client_id) { $cid = $j.web.client_id; break }
    } catch { }
}
if (-not $cid) {
    $g = Join-Path $root 'app\google-services.json'
    if (Test-Path $g) {
        try {
            $gj = Get-Content -Path $g -Raw -Encoding UTF8 | ConvertFrom-Json
            foreach ($c in $gj.client) { foreach ($o in $c.oauth_client) { if ($o.client_type -eq 3 -and $o.client_id) { $cid = $o.client_id } } }
        } catch { }
    }
}
if (-not $cid -or $cid -notmatch '\.apps\.googleusercontent\.com$') {
    Say '  No Web Client ID found. Download the Web application client JSON from Google Cloud (Credentials) and run again.'
    exit 1
}
Say ('  Web Client ID found: ' + $cid)

Say 'Step 4 of 5: writing it into the app strings'
foreach ($rel in @('app\src\main\res\values\strings.xml', 'app\src\main\res\values-hi\strings.xml')) {
    $p = Join-Path $root $rel
    $t = [IO.File]::ReadAllText($p, [Text.Encoding]::UTF8)
    $n = [regex]::Replace($t, '(<string name="google_web_client_id"[^>]*>)[^<]*(</string>)', ('${1}' + $cid + '${2}'))
    [IO.File]::WriteAllText($p, $n, (New-Object Text.UTF8Encoding($false)))
    Say ('  updated ' + $rel)
}

Say 'Step 5 of 5: keeping secrets out of Git'
$gi = Join-Path $root '.gitignore'
$existing = ''
if (Test-Path $gi) { $existing = Get-Content -Path $gi -Raw }
foreach ($line in @('secrets/', 'client_secret*.json')) {
    if ($existing -notmatch [regex]::Escape($line)) { Add-Content -Path $gi -Value $line }
}
Say '  .gitignore is ready'
Say 'Google setup done. Pushing to Git next.'
exit 0
