#!/bin/sh
# Builds desktop/dist/jobHunt-<version>.dmg. Run on a Mac with JDK 21 and Maven.
# Signs it when MAC_SIGN_IDENTITY is set, and has Apple approve it when APPLE_ID is set too.
set -e
: "${JOBHUNT_SERVER:?Set JOBHUNT_SERVER to your account server, such as https://accounts.example.com}"
VERSION="${APP_VERSION:-1.0.0}"
cd "$(dirname "$0")"
mvn -q clean package
rm -rf dist
set -- --type dmg --name jobHunt --app-version "$VERSION" --input target/app --main-jar jobhunt.jar --dest dist \
  --add-modules java.base,java.desktop,java.naming,java.net.http,java.security.sasl,java.sql,jdk.crypto.ec,jdk.httpserver \
  --icon icons/jobhunt.icns --vendor "sys titan" --mac-package-identifier app.jobhunt.desktop --java-options -Xmx512m --java-options "-Djobhunt.server=$JOBHUNT_SERVER"
if [ -n "$MAC_SIGN_IDENTITY" ]; then
  # Apple also wants the library inside the SQLite jar signed.
  (cd target/app && JAR=$(ls sqlite-jdbc-*.jar) && for A in aarch64 x86_64; do
    F="org/sqlite/native/Mac/$A/libsqlitejdbc.dylib"
    unzip -qo "$JAR" "$F"; codesign --force --timestamp --options runtime -s "Developer ID Application: $MAC_SIGN_IDENTITY" "$F"; zip -q "$JAR" "$F"
  done; rm -rf org)
  set -- "$@" --mac-sign --mac-signing-key-user-name "$MAC_SIGN_IDENTITY"
fi
jpackage "$@"
if [ -n "$MAC_SIGN_IDENTITY" ] && [ -n "$APPLE_ID" ]; then
  xcrun notarytool submit "dist/jobHunt-$VERSION.dmg" --apple-id "$APPLE_ID" --team-id "$APPLE_TEAM_ID" --password "$APPLE_APP_PASSWORD" --wait
  xcrun stapler staple "dist/jobHunt-$VERSION.dmg"
fi
mv "dist/jobHunt-$VERSION.dmg" "dist/jobHunt-$VERSION-$(uname -m).dmg"
ls dist
