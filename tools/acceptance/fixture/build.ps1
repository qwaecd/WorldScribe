$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../../..')).Path
$output = Join-Path $root 'temp/capture'
$classes = Join-Path $output 'fixture-classes'
New-Item -ItemType Directory -Force -Path $classes | Out-Null
$libraries = Get-Content -LiteralPath (Join-Path $root 'build/moddev/serverLegacyClasspath.txt')
$neo = (Get-Content -LiteralPath (Join-Path $root 'gradle.properties') | Select-String '^neo_version=').Line.Split('=')[1]
$game = Join-Path $root "build/moddev/artifacts/neoforge-$neo.jar"
$classpath = (@($game) + $libraries) -join [IO.Path]::PathSeparator
& "$env:JAVA_HOME/bin/javac" --release 21 -encoding UTF-8 -proc:none -cp $classpath -d $classes (Join-Path $PSScriptRoot 'BlockFixture.java')
if ($LASTEXITCODE -ne 0) { throw "Fixture compilation failed" }
$jar = Join-Path $output 'worldscribe-fixture.jar'
& "$env:JAVA_HOME/bin/jar" --create --file $jar -C $classes fixture -C $PSScriptRoot META-INF
if ($LASTEXITCODE -ne 0) { throw "Fixture packaging failed" }
Write-Output $jar
