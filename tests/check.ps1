param([Parameter(Mandatory=$true)][string]$App)
$ErrorActionPreference='Stop'
$bin=Join-Path $App 'runtime\bin'
$libs=Join-Path $App 'plugins\org.freeplane.plugin.paperreader\lib'
$classes=Join-Path (Split-Path $PSScriptRoot) 'build\smoke'
$null=[IO.Directory]::CreateDirectory($classes)
$classpath="$classes;$libs\paper.jar;$libs\pdfbox.jar;$App\framework.jar;$App\freeplanelauncher.jar;$App\core\org.freeplane.core\lib\*"
& "$bin\javac.exe" -encoding UTF-8 -cp $classpath -d $classes "$PSScriptRoot\ReaderSmoke.java" "$PSScriptRoot\NavigationSmoke.java" "$PSScriptRoot\ReaderLifecycle.java"
if($LASTEXITCODE){throw 'Smoke test compilation failed'}
& "$bin\java.exe" '-Djava.awt.headless=true' -cp $classpath local.papermap.ReaderSmoke
if($LASTEXITCODE){throw 'Smoke test failed'}
& "$bin\java.exe" '-Djava.awt.headless=true' -cp $classpath local.papermap.NavigationSmoke
if($LASTEXITCODE){throw 'Navigation smoke test failed'}
& "$bin\java.exe" '-Djava.awt.headless=true' -cp $classpath local.papermap.ReaderLifecycle
if($LASTEXITCODE){throw 'Lifecycle smoke test failed'}
