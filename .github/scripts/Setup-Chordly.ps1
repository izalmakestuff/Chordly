# Run once in Windows PowerShell. Never share the signing file or its password.
$ErrorActionPreference = 'Stop'
$repo = 'userbotic/chordly'
$folder = Join-Path $env:LOCALAPPDATA 'ChordlySigning'
$file = Join-Path $folder 'Chordly.pfx'
$cli = Get-Command gh.exe -ErrorAction SilentlyContinue
if (!$cli) { throw 'Install GitHub CLI using winget install --id GitHub.cli, then reopen PowerShell.' }
gh auth status --hostname github.com
if ($LASTEXITCODE -ne 0) { gh auth login --hostname github.com --web }
if ($LASTEXITCODE -ne 0) { throw 'GitHub sign-in failed.' }
gh repo view $repo --json nameWithOwner
if ($LASTEXITCODE -ne 0) { throw 'Check GitHub access to userbotic/chordly.' }
$names = gh secret list --repo $repo --json name --jq '.[].name'
if ($LASTEXITCODE -ne 0) { throw 'Repository secret access is required.' }
if ($names -contains 'CHORDLY_SIGNING_P12') {
    throw 'A signing key is already configured. This script will never replace it.'
}
New-Item -ItemType Directory -Force -Path $folder | Out-Null
Write-Host "Back up $file offline and save its password in your password manager."
$pw = Read-Host 'Signing backup password (16 or more ASCII letters/numbers)' -AsSecureString
$plain = [Net.NetworkCredential]::new('', $pw).Password
try {
    if ($plain -cnotmatch '^[A-Za-z0-9]{16,100}$') { throw 'Use 16-100 ASCII letters or numbers.' }
    if (!(Test-Path -LiteralPath $file)) {
        $again = Read-Host 'Confirm password' -AsSecureString
        if ([Net.NetworkCredential]::new('', $again).Password -cne $plain) { throw 'Passwords did not match.' }
        $cert = New-SelfSignedCertificate -Type CodeSigningCert -Subject 'CN=Chordly, O=IZAL' -KeyAlgorithm RSA -KeyLength 3072 -HashAlgorithm SHA256 -KeyExportPolicy Exportable -CertStoreLocation Cert:\CurrentUser\My -NotAfter (Get-Date).AddYears(40)
        try {
            Export-PfxCertificate -Cert $cert -FilePath $file -Password $pw -ChainOption EndEntityCertOnly -NoClobber | Out-Null
        } finally {
            Remove-Item -LiteralPath ("Cert:\CurrentUser\My\" + $cert.Thumbprint) -DeleteKey
        }
    }
    $check = Get-PfxData -FilePath $file -Password $pw
    if ($check.EndEntityCertificates.Count -ne 1) { throw 'Expected one signing certificate.' }
    $plain | gh secret set CHORDLY_SIGNING_PASSWORD --repo $repo
    if ($LASTEXITCODE -ne 0) { throw 'Could not configure signing password.' }
    [Convert]::ToBase64String([IO.File]::ReadAllBytes($file)) | gh secret set CHORDLY_SIGNING_P12 --repo $repo
    if ($LASTEXITCODE -ne 0) { throw 'Could not configure signing key. Retry using the same backup.' }
} finally {
    $plain = $null
    $pw.Dispose()
}
gh workflow run chordly.yml --repo $repo --ref main
if ($LASTEXITCODE -ne 0) { throw 'Key saved. Start Build Chordly manually on main.' }
Write-Host "Signed build requested. Keep your encrypted backup at $file and its password safe."
