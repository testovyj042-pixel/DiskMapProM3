#!/bin/sh
#
# Gradle start up script for POSIX (упрощённая обёртка Gradle Wrapper 8.10.2)
#

APP_HOME=$(cd "$(dirname "$0")" && pwd -P) || exit 1
CLASSPATH="$APP_HOME/gradle/wrapper/gradle-wrapper.jar"

if [ -n "$JAVA_HOME" ]; then
    JAVACMD="$JAVA_HOME/bin/java"
else
    JAVACMD=java
fi

if [ ! -f "$CLASSPATH" ]; then
    echo "ERROR: не найден $CLASSPATH" >&2
    exit 1
fi

exec "$JAVACMD" \
    -Xmx64m -Xms64m \
    -classpath "$CLASSPATH" \
    org.gradle.wrapper.GradleWrapperMain \
    "$@"
