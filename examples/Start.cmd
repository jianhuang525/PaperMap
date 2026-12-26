@echo off
setlocal DisableDelayedExpansion
set "DEMO_HOME=%~dp0"
set "PREPARE_ONLY=0"
if /i "%~1"=="--prepare" set "PREPARE_ONLY=1"
"%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe" -NoLogo -NoProfile -NonInteractive -Command ^
  "$ErrorActionPreference='Stop';" ^
  "$base=$env:DEMO_HOME; $map=Join-Path $base 'Microbiome.mm';" ^
  "$pdf=Join-Path $base 'PMC4386023.2.pdf';" ^
  "$url='https://pmc-oa-opendata.s3.amazonaws.com/PMC4386023.2/PMC4386023.2.pdf';" ^
  "$sha='CECD972B4ACCB90A8C0A209E9DB1B00023632C7FC49DA8EFE3704895F51E2EB9';" ^
  "if($pdf -notmatch '^[A-Za-z]:[\\/]'){throw 'Extract the example to a local drive first.'};" ^
  "if(!(Test-Path -LiteralPath $map -PathType Leaf)){throw 'Extract the complete example folder before running Start.cmd.'};" ^
  "$templates=@(Get-ChildItem -LiteralPath $base -File -Depth 1 -Filter 'Microbiome.*.tsv.in');" ^
  "if($templates.Count -ne 1){throw 'Keep the original folder structure. See README.md.'};" ^
  "$template=$templates[0].FullName; $target=$template.Substring(0,$template.Length-3);" ^
  "$source=[IO.File]::ReadAllText($template); $utf8=New-Object Text.UTF8Encoding($false);" ^
  "if(!$source.Contains('@PDF@') -or !$source.Contains($sha.ToLowerInvariant())){throw 'Unexpected template.'};" ^
  "if(![IO.File]::Exists($pdf)){" ^
  "  Write-Host 'Downloading the open-access article from PubMed Central (820,383 bytes)...';" ^
  "  Add-Type -AssemblyName System.Net.Http; [Net.ServicePointManager]::SecurityProtocol=[Net.SecurityProtocolType]::Tls12;" ^
  "  $client=New-Object System.Net.Http.HttpClient; $client.MaxResponseContentBufferSize=820383;" ^
  "  try{$bytes=$client.GetByteArrayAsync($url).GetAwaiter().GetResult()}finally{$client.Dispose()};" ^
  "  $actual=[BitConverter]::ToString([Security.Cryptography.SHA256]::Create().ComputeHash($bytes)).Replace('-','');" ^
  "  if($actual -ne $sha){throw 'Download did not match the published PDF. See README.md.'};" ^
  "  $f=[IO.File]::Open($pdf,'CreateNew','Write','None'); try{$f.Write($bytes,0,$bytes.Length)}finally{$f.Dispose()}" ^
  "};" ^
  "if((Get-Item -LiteralPath $pdf).Length -ne 820383 -or [BitConverter]::ToString([Security.Cryptography.SHA256]::Create().ComputeHash([IO.File]::ReadAllBytes($pdf))).Replace('-','') -ne $sha){throw 'The existing PDF does not match. No file was replaced. See README.md.'};" ^
  "$data=$source.Replace('@PDF@',$pdf);" ^
  "if([IO.File]::Exists($target)){" ^
  "  $old=[IO.File]::ReadAllText($target);" ^
  "  if($old -cne $data){" ^
  "    $pattern='(?m)^D\tS1\t9\t[0-9a-f]{64}\t[^\r\n]*';" ^
  "    if(($old -creplace $pattern,'D') -cne ($source -creplace $pattern,'D')){throw 'Custom annotations found. Back up the TSV and use a fresh copy.'};" ^
  "    [IO.File]::WriteAllText($target,$data,$utf8)" ^
  "  }" ^
  "}else{[IO.File]::WriteAllText($target,$data,$utf8)};" ^
  "Write-Host 'Ready: Microbiome.mm'; if($env:PREPARE_ONLY -eq '1'){exit 0};" ^
  "$dir=Get-ItemPropertyValue -LiteralPath 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\PaperMap' -Name InstallLocation -ErrorAction SilentlyContinue;" ^
  "if(!$dir -or ![IO.File]::Exists((Join-Path $dir 'PaperMap.exe'))){throw 'Open Microbiome.mm from the File menu in PaperMap.'};" ^
  "Start-Process -FilePath (Join-Path $dir 'PaperMap.exe') -ArgumentList ([char]34+$map+[char]34)"
if not errorlevel 1 exit /b 0
echo See README.md for the manual download link and troubleshooting.
if "%PREPARE_ONLY%"=="0" pause
exit /b 1
