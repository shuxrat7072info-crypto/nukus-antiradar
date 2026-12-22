# Creates the permanent APK signing key and stores it in GitHub Actions secrets.
# Run once. Keep the output folder backed up: without this key, installed apps cannot be updated.
param(
    [string]$Dir = (Join-Path $HOME 'UZAntiradar-signing'),
    [switch]$SkipUpload
)
$ErrorActionPreference = 'Stop'
$repo = 'shuxrat7072info-crypto/nukus-antiradar'

# <git root>/mingw64/libexec/git-core -> <git root>
$gitRoot = Split-Path (Split-Path (Split-Path (git --exec-path)))
$openssl = @("$gitRoot\mingw64\bin\openssl.exe", "$gitRoot\usr\bin\openssl.exe") |
    Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $openssl) { throw 'openssl.exe topilmadi (Git for Windows kerak).' }

New-Item -ItemType Directory -Force $Dir | Out-Null
# Relative file names: openssl may fail on non-Latin characters in the path
Push-Location $Dir
try {
    if (Test-Path 'release.p12') {
        if (-not (Test-Path 'password.txt')) { throw "release.p12 bor, lekin password.txt yo'q: $Dir" }
        Write-Host 'Mavjud kalit ishlatiladi.'
    } else {
        $bytes = New-Object byte[] 24
        [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
        Set-Content 'password.txt' (($bytes | ForEach-Object { $_.ToString('x2') }) -join '') -Encoding Ascii -NoNewline

        # openssl writes progress to stderr, which must not stop the script
        $ErrorActionPreference = 'Continue'
        & $openssl req -x509 -newkey rsa:4096 -sha256 -days 10000 -nodes -subj '/CN=UZ Antiradar' -keyout key.pem -out cert.pem 2>$null
        if ($LASTEXITCODE -ne 0) { throw 'Kalit yaratilmadi.' }
        & $openssl pkcs12 -export -inkey key.pem -in cert.pem -name antiradar -out release.p12 -passout file:password.txt
        if ($LASTEXITCODE -ne 0) { throw 'PKCS12 fayl yaratilmadi.' }
        $ErrorActionPreference = 'Stop'
        Remove-Item key.pem, cert.pem
        Write-Host "Kalit yaratildi: $Dir"
    }

    if (-not $SkipUpload) {
        [Convert]::ToBase64String([IO.File]::ReadAllBytes((Join-Path $PWD.Path 'release.p12'))) |
            gh secret set SIGNING_KEYSTORE_B64 --repo $repo
        if ($LASTEXITCODE -ne 0) { throw 'SIGNING_KEYSTORE_B64 yozilmadi.' }
        Get-Content 'password.txt' | gh secret set SIGNING_PASSWORD --repo $repo
        if ($LASTEXITCODE -ne 0) { throw 'SIGNING_PASSWORD yozilmadi.' }
        Write-Host 'GitHub secrets yozildi.'
    }
    Write-Host "MUHIM: $Dir papkasini flesh yoki bulutga zaxiralang va hech kimga bermang."
} finally {
    Pop-Location
}
