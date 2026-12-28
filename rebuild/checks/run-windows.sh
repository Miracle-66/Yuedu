#!/usr/bin/env bash
# Git Bash adaptation of checks/run.sh: same jars, compiler flags and Verify.kt.
set -eu
cd "$(dirname "$0")/.."
K=${K:-"$HOME/.cache/yuedu-kotlin"}
mkdir -p "$K"
get() {
  local group=$1 name=$2 v=$3
  local dest="$K/$name-$v.jar"
  if [ ! -s "$dest" ]; then
    curl -fsSL "https://repo.maven.apache.org/maven2/$group/$name/$v/$name-$v.jar" -o "$dest.tmp"
    mv "$dest.tmp" "$dest"
  fi
}
get org/jetbrains/kotlin kotlin-compiler-embeddable 2.1.21
get org/jetbrains/kotlin kotlin-stdlib 2.1.21
get org/jetbrains/kotlin kotlin-script-runtime 2.1.21
get org/jetbrains/kotlin kotlin-reflect 1.6.10
get org/jetbrains/intellij/deps trove4j 1.0.20200330
get org/jetbrains/kotlinx kotlinx-coroutines-core-jvm 1.8.0
get org/jetbrains annotations 13.0
get com/google/code/gson gson 2.11.0
get com/google/re2j re2j 1.8
KW="$(cygpath -m "$K")"
CP="$KW/kotlin-stdlib-2.1.21.jar;$KW/gson-2.11.0.jar;$KW/re2j-1.8.jar"
java -cp "$KW/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -classpath "$CP" -d "$KW/verify.jar" core/src/{commonMain,jvmShared}/kotlin/*.kt checks/Verify.kt
java -cp "$KW/verify.jar;$CP" yuedu.VerifyKt "${1:-http://127.0.0.1:8787}"
