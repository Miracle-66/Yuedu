#!/usr/bin/env bash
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
CP="$K/kotlin-stdlib-2.1.21.jar:$K/gson-2.11.0.jar:$K/re2j-1.8.jar"
java -cp "$K/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -classpath "$CP" -d "$K/verify.jar" core/src/{commonMain,jvmShared}/kotlin/*.kt checks/Verify.kt
java -cp "$K/verify.jar:$CP" yuedu.VerifyKt "${1:-http://127.0.0.1:8787}"
