#!/bin/sh
set -eu
mkdir -p /tmp/boot
cd /tmp/boot
if [ ! -f .ready ] || [ /demo/platform.jar -nt .ready ]; then
  jar xf /demo/platform.jar BOOT-INF/classes BOOT-INF/lib
  touch .ready
fi
java -Xmx256m -cp '/demo:BOOT-INF/classes:BOOT-INF/lib/*' Prepare
unset DEMO_LOGIN
exec java -Xms128m -Xmx640m -jar /demo/platform.jar
