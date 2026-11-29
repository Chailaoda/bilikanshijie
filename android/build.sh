#!/bin/bash
# BILIBILI看世界 电视版：构建 APK，可选通过 Wi-Fi 装到电视。不需要 Android Studio 和 Gradle。
#   bash android/build.sh              只构建，产物 android/out/BiliPicks-kanshijie.apk
#   bash android/build.sh install      构建并装到 $DEVICE，然后打开
# 需要：JDK 17+、Python 3、Android SDK 的 build-tools;34.0.0 和 platforms;android-34。
set -euo pipefail
ANDROID_DIR="$(cd "$(dirname "$0")" && pwd)"
ROOT_DIR="$(cd "$ANDROID_DIR/.." && pwd)"
cd "$ANDROID_DIR"

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ]; then
  echo "错误：未设置 ANDROID_HOME 或 ANDROID_SDK_ROOT" >&2
  exit 1
fi
BT="$SDK/build-tools/34.0.0"
JAR="$SDK/platforms/android-34/android.jar"
DEVICE="${DEVICE:-192.168.0.106:5555}"

# 签名钥匙路径、密码、别名从环境变量读取；本地开发时钥匙不存在会自动生成。
KEYSTORE="${KEYSTORE:-$HOME/.android/kanshijie.keystore}"
KS_PASS="${KS_PASS:-kanshijie}"
KEY_ALIAS="${KEY_ALIAS:-kanshijie}"

if [ -n "${JAVA_HOME:-}" ]; then
  export PATH="$JAVA_HOME/bin:$PATH"
fi

for f in "$BT/aapt2" "$BT/d8" "$BT/zipalign" "$BT/apksigner" "$JAR"; do
  [ -e "$f" ] || { echo "缺少 $f，请先安装 build-tools;34.0.0 与 platforms;android-34" >&2; exit 1; }
done

# 1. 生成最新清单数据 web/data.js
python3 "$ROOT_DIR/tools/build_data.py"

# 2. 复制页面与数据到临时构建目录的 assets
rm -rf build && mkdir -p build/classes build/dex build/assets build/test out
cp "$ROOT_DIR/web/tv.html" "$ROOT_DIR/web/data.js" build/assets/

# 3. 编译资源并打包 assets
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$JAR" --manifest AndroidManifest.xml -A build/assets build/res.zip

# 4. 编译 Java（仅编译新包 com.home.kanshijie）
javac -nowarn -Xlint:-options -source 8 -target 8 -bootclasspath "$JAR" -d build/classes $(find src/com/home/kanshijie -name '*.java')
javac -cp build/classes -d build/test test/com/home/kanshijie/EmbedQueryTest.java
java -cp build/classes:build/test com.home.kanshijie.EmbedQueryTest
(cd build/classes && jar cf ../classes.jar .)
"$BT/d8" --release --min-api 21 --lib "$JAR" --output build/dex build/classes.jar
(cd build/dex && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk

# 5. 签名
if [ ! -f "$KEYSTORE" ]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  keytool -genkeypair -keystore "$KEYSTORE" -storepass "$KS_PASS" -keypass "$KS_PASS" -alias "$KEY_ALIAS" \
    -keyalg RSA -keysize 2048 -validity 36500 -dname "CN=BILIBILI KanShiJie TV" >/dev/null 2>&1
  echo "新建了签名钥匙：$KEYSTORE"
fi

OUT_APK="$ANDROID_DIR/out/BiliPicks-kanshijie.apk"
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass "pass:$KS_PASS" --ks-key-alias "$KEY_ALIAS" --out "$OUT_APK" build/aligned.apk
"$BT/apksigner" verify --print-certs "$OUT_APK"   # 签名不对就在这里失败
rm -f "${OUT_APK}.idsig"
echo "构建完成：$OUT_APK（$(du -h "$OUT_APK" | cut -f1 | tr -d ' ')）"

if [ "${1:-}" = install ]; then
  adb connect "$DEVICE" >/dev/null
  adb -s "$DEVICE" install -r "$OUT_APK"
  adb -s "$DEVICE" shell am start -n com.home.kanshijie/.MainActivity >/dev/null
  echo "已装到 $DEVICE 并打开"
fi
