#!/usr/bin/env bash
set -e
cd "$(dirname "$0")"

# ---------------------------------------------------------------------------
# 项目固定使用 JDK 21：Lombok 1.18.34 在 JDK 22+ 上注解处理阶段会直接崩，
# 堆栈里看不出根因，所以脚本自己挑 JDK 21，挑不到就给能照做的提示。
# ---------------------------------------------------------------------------
jdk_major() {
    local home="$1"
    [ -x "$home/bin/java" ] || return 1
    local ver
    ver="$("$home/bin/java" -version 2>&1 | head -n 1 | sed -E 's/.*version "([0-9]+).*/\1/')"
    [ -n "$ver" ] || return 1
    echo "$ver"
}

find_jdk21() {
    local candidates=()
    [ -n "$JAVA_HOME_21_X64" ] && candidates+=("$JAVA_HOME_21_X64")
    [ -n "$JAVA_HOME" ] && candidates+=("$JAVA_HOME")
    for dir in /usr/lib/jvm/*21* /opt/homebrew/opt/openjdk@21 /usr/local/opt/openjdk@21 \
               /Library/Java/JavaVirtualMachines/*21*/Contents/Home "$HOME/.jdks/"*21*; do
        [ -d "$dir" ] && candidates+=("$dir")
    done
    for candidate in "${candidates[@]}"; do
        if [ "$(jdk_major "$candidate")" = "21" ]; then
            echo "$candidate"
            return 0
        fi
    done
    return 1
}

JDK21="$(find_jdk21 || true)"
if [ -z "$JDK21" ]; then
    echo "[ERROR] 找不到 JDK 21，本项目必须用 JDK 21 构建和运行。" >&2
    echo "        当前 JAVA_HOME=${JAVA_HOME:-<未设置>}" >&2
    echo "        安装 JDK 21 后重试，或执行：export JAVA_HOME=/path/to/jdk-21" >&2
    exit 1
fi

export JAVA_HOME="$JDK21"
export PATH="$JAVA_HOME/bin:$PATH"
echo "Using JDK 21: $JAVA_HOME"

echo "Compiling backend and resolving runtime classpath..."
mvn -q -DskipTests compile dependency:build-classpath "-Dmdep.outputFile=target/cp.txt" "-Dmdep.includeScope=runtime"

CP="target/classes:$(cat target/cp.txt)"
echo "Starting learning-agent-system on http://localhost:8080 ..."
java -cp "$CP" com.example.learning.LearningApplication
