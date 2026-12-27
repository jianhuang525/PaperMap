# Requires an unmodified Freeplane 1.13.5 distribution, PDFBox app 3.0.6, Java 21,
# Windows .NET Framework csc, Python with Pillow, and NSIS 3 on PATH.
param([string]$Freeplane, [string]$PdfBox, [string]$Python='python')
$ErrorActionPreference='Stop'
$src=$PSScriptRoot
$build=Join-Path (Split-Path $src) 'build'
$app=Join-Path $build 'app'
$module=Join-Path $app 'plugins\org.freeplane.plugin.paperreader'
$classes=Join-Path $build 'classes'
if((Test-Path -LiteralPath $app) -or (Test-Path -LiteralPath $classes)){throw 'Use a fresh build directory'}
if((Get-FileHash -LiteralPath $PdfBox).Hash -ne '28948291A7D6ADDB91A158292F2E9348D2143720E25A9C87C91BBDD4B088475F'){throw 'PDFBox version mismatch'}
$null=[IO.Directory]::CreateDirectory($app)
$null=[IO.Directory]::CreateDirectory((Join-Path (Split-Path $src) 'release'))
foreach($name in @('core','doc','plugins','resources','runtime','scripts','flatlaf-windows-x86_64.dll','framework.jar','freeplane.png','freeplane.policy','freeplane.svg','freeplane256.png','freeplaneIcons.dll','freeplanelauncher.jar','gitinfo.txt','init.xargs','props.xargs')){
 Copy-Item -LiteralPath (Join-Path $Freeplane $name) -Destination (Join-Path $app $name) -Recurse
}
foreach($d in @("$module\lib","$module\META-INF",$classes)){$null=[IO.Directory]::CreateDirectory($d)}
[IO.File]::WriteAllText("$module\META-INF\MANIFEST.MF",[IO.File]::ReadAllText("$src\MANIFEST.MF").TrimEnd()+"`r`n`r`n",[Text.Encoding]::ASCII)
Copy-Item -LiteralPath $PdfBox -Destination "$module\lib\pdfbox.jar"
& "$app\runtime\bin\javac.exe" -encoding UTF-8 -cp "$app\framework.jar;$app\freeplanelauncher.jar;$app\core\org.freeplane.core\lib\*;$PdfBox" -d $classes "$src\Activator.java" "$src\PaperPanel.java" "$src\ReadingNotes.java" "$src\Workspace.java"
if($LASTEXITCODE){throw 'javac'}
& "$app\runtime\bin\jar.exe" --create --file "$module\lib\paper.jar" -C $classes .
if($LASTEXITCODE){throw 'jar'}
& $Python -B -X utf8 "$src\package.py" icon
if($LASTEXITCODE){throw 'icon'}
& "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\csc.exe" /nologo /target:winexe /codepage:65001 /platform:x64 /optimize+ "/win32icon:$src\papermap.ico" "/out:$app\PaperMap.exe" /r:System.Windows.Forms.dll /r:System.Drawing.dll "$src\PaperMap.cs"
if($LASTEXITCODE){throw 'csc'}
& $Python -B -X utf8 "$src\package.py"
if($LASTEXITCODE){throw 'manifest'}
Push-Location -LiteralPath $build
try { & makensis.exe /NOCD /INPUTCHARSET UTF8 '..\src\setup.nsi'; if($LASTEXITCODE){throw 'NSIS'} } finally { Pop-Location }
