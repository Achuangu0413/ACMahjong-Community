param([Parameter(Mandatory=$true)][string]$Server)
$ErrorActionPreference = 'Stop'
function Install-Artifact($Name, $Relative, $Hash) {
    $file = Get-Item -LiteralPath (Join-Path $Server $Relative)
    if ($Hash -and (Get-FileHash -LiteralPath $file.FullName).Hash -ne $Hash) {
        throw "Snapshot mismatch: $Name. Check the build before updating dependencies."
    }
    mvn -q org.apache.maven.plugins:maven-install-plugin:3.1.2:install-file "-Dfile=$($file.FullName)" '-DgroupId=local.vv' "-DartifactId=$Name" '-Dversion=1.21.8-60-ce0212afbf' '-Dpackaging=jar' '-DgeneratePom=true'
    if ($LASTEXITCODE) { throw "Install failed: $Name" }
}
Install-Artifact paper-api 'libraries/io/papermc/paper/paper-api/1.21.8-R0.1-SNAPSHOT/paper-api-1.21.8-R0.1-SNAPSHOT.jar' 'aab18363ca5a1aaadd4e2716ee0de50bc26f352901af962177d86484baff7478'
Install-Artifact craft-engine 'plugins/craft-engine-paper-plugin-26.11-SNAPSHOT.jar' '0212afbf95b2f643924e18ceffebc0d0682c637f1d8b1c9aa0f829b9c2dda4cb'
foreach ($name in 'adventure-api','adventure-key') {
    Install-Artifact $name "libraries/net/kyori/$name/4.24.0/$name-4.24.0.jar"
}
Install-Artifact examination-api 'libraries/net/kyori/examination-api/1.3.0/examination-api-1.3.0.jar'
Install-Artifact bungeecord-chat 'libraries/net/md-5/bungeecord-chat/1.21-R0.2-deprecated+build.21/bungeecord-chat-1.21-R0.2-deprecated+build.21.jar'
Install-Artifact guava 'libraries/com/google/guava/guava/33.3.1-jre/guava-33.3.1-jre.jar'
Install-Artifact annotations 'libraries/org/jetbrains/annotations/24.1.0/annotations-24.1.0.jar'