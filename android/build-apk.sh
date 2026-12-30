#!/usr/bin/env bash
# =====================================================================
# 올인U+ v2.2 APK 경량 빌드 (aapt2 + javac + d8 + zipalign + apksigner)
#   - Gradle/Maven 다운로드 없이 Android SDK build-tools 만으로 빌드
#   - 웹 자산(저장소 루트 index.html + fonts/*.woff2)을 assets 로 동기화 후 APK 에 내장
#   - 서명: ANDROID_KEYSTORE_B64(+ ANDROID_KEYSTORE_PASS, ANDROID_KEY_ALIAS) 가 있으면 그 키로,
#           없으면 빌드마다 임시 테스트 키를 새로 만들어 서명 (저장소에 키를 커밋하지 않음)
# 사용:  bash android/build-apk.sh      (GitHub Actions ubuntu-latest 기준)
# =====================================================================
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"          # .../android
REPO="$(cd "$ROOT/.." && pwd)"                 # 저장소 루트 (index.html, fonts/ 위치)
SRC="$ROOT/app/src/main"
OUT="$ROOT/build"
DIST="$ROOT/dist"
VERSION_NAME="2.2.0"
VERSION_CODE="22"
APK_NAME="allin-uplus-v2.2.apk"

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"
if [ ! -d "$SDK" ]; then
  echo "!! Android SDK 를 찾을 수 없음: $SDK" >&2; exit 1
fi
BT_DIR="$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)"
PLAT_DIR="$(ls -d "$SDK"/platforms/android-* | sort -V | tail -1)"
ANDROID_JAR="$PLAT_DIR/android.jar"
echo "== SDK: $SDK"
echo "== build-tools: $BT_DIR"
echo "== platform: $PLAT_DIR"

AAPT2="$BT_DIR/aapt2"
D8="$BT_DIR/d8"
ZIPALIGN="$BT_DIR/zipalign"
APKSIGNER="$BT_DIR/apksigner"

rm -rf "$OUT" "$DIST"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$DIST"

# ---------- 1) 웹 자산 동기화 (저장소 루트 → assets) ----------
echo "== sync assets"
rm -rf "$SRC/assets"
mkdir -p "$SRC/assets/fonts"
cp "$REPO/index.html" "$SRC/assets/index.html"
cp "$REPO"/fonts/*.woff2 "$SRC/assets/fonts/"
if ! grep -q "관리자 박기남" "$SRC/assets/index.html"; then
  echo "!! assets/index.html 에 '관리자 박기남' 표기가 없습니다" >&2; exit 1
fi
if grep -qiE "kujiking|쿠지킹|쿠지월드" "$SRC/assets/index.html"; then
  echo "!! 브랜드 격리 위반: 쿠지킹/쿠지월드 문구 감지" >&2; exit 1
fi
ls -la "$SRC/assets" "$SRC/assets/fonts"

# ---------- 2) 리소스 컴파일 + 링크 (manifest, res, assets) ----------
echo "== aapt2 compile/link"
"$AAPT2" compile --dir "$SRC/res" -o "$OUT/res.zip"
"$AAPT2" link \
  -o "$OUT/base-unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$SRC/AndroidManifest.xml" \
  --java "$OUT/gen" \
  -A "$SRC/assets" \
  --min-sdk-version 24 \
  --target-sdk-version 34 \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME" \
  "$OUT/res.zip"

# ---------- 3) Java 컴파일 (R.java + MainActivity.java) ----------
echo "== javac"
find "$OUT/gen" "$SRC/java" -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
  -bootclasspath "$ANDROID_JAR" \
  -d "$OUT/classes" \
  @"$OUT/sources.txt"

# ---------- 4) DEX 변환 후 APK 에 추가 ----------
echo "== d8"
find "$OUT/classes" -name '*.class' > "$OUT/classes.txt"
"$D8" --release --min-api 24 --lib "$ANDROID_JAR" --output "$OUT/dex" @"$OUT/classes.txt"
cp "$OUT/base-unsigned.apk" "$OUT/unaligned.apk"
python3 - "$OUT/unaligned.apk" "$OUT/dex/classes.dex" <<'PY'
import sys, zipfile
apk, dex = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(apk, 'a', zipfile.ZIP_DEFLATED) as z:
    z.write(dex, 'classes.dex')
PY

# ---------- 5) zipalign ----------
echo "== zipalign"
"$ZIPALIGN" -f -p 4 "$OUT/unaligned.apk" "$OUT/aligned.apk"

# ---------- 6) 서명 ----------
echo "== sign"
KS="$OUT/signing.p12"
KS_TYPE="PKCS12"
KS_ALIAS="allinuplus"
if [ -n "${ANDROID_KEYSTORE_B64:-}" ]; then
  echo "$ANDROID_KEYSTORE_B64" | base64 -d > "$KS"
  KS_PASS="${ANDROID_KEYSTORE_PASS:-}"
  KS_ALIAS="${ANDROID_KEY_ALIAS:-$KS_ALIAS}"
  echo "   (저장된 서명 키 사용 — alias=$KS_ALIAS)"
else
  KS_PASS="$(openssl rand -hex 16)"
  echo "   (임시 테스트 키를 이번 빌드용으로 새로 생성 — 저장소/아티팩트에 키 미포함)"
  openssl req -x509 -newkey rsa:2048 -sha256 -days 10000 -nodes \
    -keyout "$OUT/key.pem" -out "$OUT/cert.pem" \
    -subj "/CN=AllinU Plus Test/OU=Mobile/O=AllinU Plus/L=Seoul/C=KR" >/dev/null 2>&1
  openssl pkcs12 -export -inkey "$OUT/key.pem" -in "$OUT/cert.pem" \
    -name "$KS_ALIAS" -passout "pass:$KS_PASS" -out "$KS"
  rm -f "$OUT/key.pem" "$OUT/cert.pem"
fi

"$APKSIGNER" sign \
  --ks "$KS" --ks-type "$KS_TYPE" --ks-key-alias "$KS_ALIAS" \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out "$DIST/$APK_NAME" "$OUT/aligned.apk"

echo "== verify"
"$APKSIGNER" verify --verbose --print-certs "$DIST/$APK_NAME"

echo "== result"
ls -la "$DIST/$APK_NAME"
sha256sum "$DIST/$APK_NAME" | tee "$DIST/$APK_NAME.sha256"
echo "OK: $DIST/$APK_NAME"
