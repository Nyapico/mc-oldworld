#!/usr/bin/env bash
# oldworld のビルド（Gradle 不使用。paper-api と Towny に対して直接コンパイルする）
#
# 使い方:
#   bash build.sh
#
# 出力:
#   dist/oldworld-<version>.jar   （version は src/main/resources/plugin.yml から読む）
#
# 必要なもの:
#   - JDK 21 以上（javac / jar）
#   - paper-api の jar と Towny の jar
#
# 依存 jar は次の順で探す:
#   1. 環境変数 LIBS に jar を置いたディレクトリを指定
#   2. このリポジトリ直下の libs/     （Towny はここに置いてある）
#   3. ../NationSystem/libs/          （paper-api と adventure 一式はこちらを借りる）
#
# MySQL ドライバは同梱しない。Paper が libraries/com/mysql/mysql-connector-j を
# 展開しているので、実行時は DriverManager が拾う。コンパイルには java.sql しか要らない。
set -e

ROOT="$(cd "$(dirname "$0")" && pwd)"
MODULE="$ROOT/oldworld"
SRC="$MODULE/src/main/java"
RES="$MODULE/src/main/resources"
OUT="$ROOT/build"
DIST="$ROOT/dist"

# plugin.yml が CRLF で保存されていると version に \r が混ざり、
# ls では見えるのに開けない jar ができる。tr で必ず落とす。
VERSION="$(grep -E '^version:' "$RES/plugin.yml" | head -1 | tr -d '\r' | awk '{print $2}')"
[ -n "$VERSION" ] || { echo "plugin.yml から version を読めませんでした" >&2; exit 1; }

# --- 依存 jar を集める -------------------------------------------------------
CP=""
add_dir() {
  [ -d "$1" ] || return 0
  for j in "$1"/*.jar; do
    [ -e "$j" ] || continue
    CP="$CP:$j"
  done
}

add_dir "${LIBS:-}"
add_dir "$ROOT/libs"
add_dir "$ROOT/../NationSystem/libs"

CP="${CP#:}"
[ -n "$CP" ] || { echo "依存 jar が見つかりません。LIBS を指定してください" >&2; exit 1; }

case "$CP" in
  *paper-api*) ;;
  *) echo "paper-api が見つかりません。../NationSystem/libs か LIBS を確認すること" >&2; exit 1 ;;
esac

# --- コンパイル --------------------------------------------------------------
rm -rf "$OUT"
mkdir -p "$OUT/classes" "$DIST"

echo "== version: $VERSION"
echo "== compile: $SRC"
find "$SRC" -name '*.java' > "$OUT/sources.txt"
javac -nowarn -encoding UTF-8 --release 21 -cp "$CP" -d "$OUT/classes" @"$OUT/sources.txt"

# --- パッケージング ----------------------------------------------------------
cp -r "$RES/." "$OUT/classes/"
JAR="$DIST/oldworld-$VERSION.jar"
rm -f "$JAR"
(cd "$OUT/classes" && jar --create --file "$JAR" .)

echo "== built: $JAR"
echo "OK"
