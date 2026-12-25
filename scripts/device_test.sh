#!/usr/bin/env bash
# Guided test of Nexus AI on a real Android phone.
#
# Run from the project folder with the phone connected by USB and USB debugging on:
#   bash scripts/device_test.sh [--fresh] [path/to/app-debug.apk]
#
#   --fresh   clear app data first (shows onboarding again; deletes test chats and settings)
#
# Needs: bash and adb (Android platform-tools). Set ADB=/path/to/adb if adb is not in PATH.
# Output: device-shots/ (screenshots, logcat.txt, crash.txt, summary.txt). Send that folder back.

set -u

APK="app/build/outputs/apk/debug/app-debug.apk"
FRESH=0
for arg in "$@"; do
  case "$arg" in
    --fresh) FRESH=1 ;;
    *) APK="$arg" ;;
  esac
done

ADB="${ADB:-adb}"
PKG="com.nexusai.app"
OUT="${OUT:-device-shots}"
SESSION="$OUT/session.txt"

say() { printf '%s\n' "$*" | tee -a "$SESSION"; }
stop() { say ""; say "STOPPED: $*"; exit 1; }

command -v "$ADB" >/dev/null 2>&1 || stop "adb was not found. Install Android platform-tools, or run: ADB=/path/to/adb bash scripts/device_test.sh"
[ -f "$APK" ] || stop "APK not found at $APK. Copy it from the build machine, or build it with: ./gradlew --no-daemon assembleDebug"

mkdir -p "$OUT"
: > "$SESSION"

"$ADB" start-server >/dev/null 2>&1
DEVICE="$("$ADB" devices | awk 'NR>1 && $2=="device" {print $1; exit}')"
if [ -z "$DEVICE" ]; then
  if "$ADB" devices | grep -q unauthorized; then
    stop "The phone is connected but not allowed yet. Unlock the phone and tap Allow on the USB debugging prompt, then run this script again."
  fi
  stop "No phone found. Connect the phone by USB, turn on USB debugging (Settings > About phone > tap Build number 7 times > Developer options), then run this script again."
fi
A=("$ADB" -s "$DEVICE")
MODEL="$("${A[@]}" shell getprop ro.product.model | tr -d '\r')"
RELEASE="$("${A[@]}" shell getprop ro.build.version.release | tr -d '\r')"
SDK="$("${A[@]}" shell getprop ro.build.version.sdk | tr -d '\r')"
ABI="$("${A[@]}" shell getprop ro.product.cpu.abi | tr -d '\r')"

say "== Nexus AI phone test =="
say "Device: $MODEL, Android $RELEASE (SDK $SDK), ABI $ABI"
say "APK: $APK"
say "Time: $(date)"
say ""
say "The app ships native code for arm64-v8a and x86_64 only."
case "$ABI" in
  arm64-v8a|x86_64) say "ABI is supported." ;;
  *) say "WARNING: this phone's ABI is $ABI. Install will probably fail with NO_MATCHING_ABIS." ;;
esac
if [ "${SDK:-0}" -lt 26 ]; then
  say "WARNING: the app needs Android 8.0 (SDK 26) or newer. This phone has SDK $SDK."
fi

if [ "$FRESH" = "1" ]; then
  say "Clearing app data for a clean first-launch run..."
  "${A[@]}" shell pm clear "$PKG" >/dev/null 2>&1 || true
fi

say ""
say "Installing the APK (keep the phone unlocked)..."
if ! "${A[@]}" install -r "$APK" 2>&1 | tee -a "$SESSION" | grep -q "Success"; then
  stop "Install failed. Read the message above. Common causes: wrong ABI, Android older than 8.0, phone storage full, or 'Install via USB' is off in Developer options."
fi

"${A[@]}" logcat -c 2>/dev/null || true

shot() {
  local name="$1"
  "${A[@]}" exec-out screencap -p > "$OUT/$name.png" 2>/dev/null || say "(screenshot $name failed)"
}

crashes() {
  "${A[@]}" logcat -d -b crash -t 400 2>/dev/null | tr -d '\r' | grep -A12 "com.nexusai.app" | tail -30
}

# step <id> <title> <instructions...>
# Prints instructions, waits for Enter, takes a screenshot, and checks for crashes.
step() {
  local id="$1"; shift
  local title="$1"; shift
  say ""
  say "------------------------------------------------------------"
  say "STEP $id: $title"
  printf '%s\n' "$@" | tee -a "$SESSION"
  printf 'Press Enter when done (or type s and Enter to skip): '
  local answer=""
  read -r answer || true
  if [ "$answer" = "s" ]; then
    say "Skipped step $id."
    return 0
  fi
  shot "$id"
  local crash
  crash="$(crashes)"
  if [ -n "$crash" ]; then
    say ""
    say "CRASH DETECTED after step $id:"
    printf '%s\n' "$crash" | tee -a "$SESSION"
  fi
  if ! "${A[@]}" shell pidof "$PKG" >/dev/null 2>&1; then
    say "WARNING: the app process is not running after step $id. It may have been closed or crashed."
  fi
}

say ""
say "Launching Nexus AI..."
"${A[@]}" shell am start -W -n "$PKG/.MainActivity" 2>&1 | tr -d '\r' | tee -a "$SESSION" | tail -3
sleep 3

say ""
say "What this checks: onboarding (3 pages), on-device chat with Qwen2.5 0.5B, the message"
say "screens (Chat, History, Models, Settings), and cloud providers. Use Wi-Fi for the model"
say "download (about 469 MB). Cloud steps need your own API key, typed on the phone."

step 01-onboarding-welcome "Onboarding, page 1 (Welcome)" \
  "You should see the splash wordmark, then 'Your own AI. On your phone.' with a sample chat card." \
  "Do not tap anything yet, or just look at the page. Press Enter to save the screenshot."

step 02-onboarding-provider "Onboarding, page 2 (Pick a brain)" \
  "Tap Continue. The page 'Pick a brain.' opens. On-device (llama.cpp) should be selected by default." \
  "If it is not selected, tap 'On-device (llama.cpp)'. Press Enter."

step 03-onboarding-models "Onboarding, page 3 (Model download)" \
  "Tap Continue. On 'Take a model with you.' tap 'Download' on Qwen2.5 0.5B Instruct (469 MB)." \
  "Wait until the download finishes and the card shows a green 'DOWNLOADED' tag." \
  "This is the biggest test of download, resume and byte-for-byte size check. Press Enter when done."

step 04-onboarding-finish "Onboarding, finish" \
  "Tap 'Start chatting'. The Chat screen opens with 'Ask anything.' and sample prompt chips." \
  "Press Enter."

step 05-chat-ondevice "On-device chat with Qwen2.5 0.5B" \
  "Tap a sample prompt chip, or type 'What is a GGUF file?' and tap Send." \
  "The reply should stream in with a blinking mint cursor. Wait until it stops, then press Enter." \
  "Note in your reply: did a reply appear, roughly how many seconds did it take, and any error text."

step 06-chat-stop "Stop button and cursor" \
  "Send one more prompt (for example 'Count from 1 to 100.'). While the reply is still writing, tap the Stop button." \
  "The partial text should stay as a message and streaming should end. Press Enter (or s + Enter to skip)."

step 07-chat-copy "Copy reply and code block" \
  "Tap the Copy icon under the last reply. A short 'Copied' message should appear." \
  "Optional: ask 'Write a Kotlin function that reverses a string.' to see a code block in a mono panel, and tap its copy button." \
  "Press Enter."

step 08-models "Models screen" \
  "Open the Models tab (bottom bar). You should see Qwen2.5 0.5B with 'ACTIVE MODEL', the storage chip at the top" \
  "right, and the other three models with 'Download' buttons." \
  "Optional: start a download of a second model and tap Pause, then Resume, to test resume." \
  "Press Enter."

step 09-history "History screen" \
  "Open the History tab. Your test chats should be listed with title, time and message count." \
  "Tap your chat to open it, then come back. Optional: rename one chat, and delete one chat (it must ask for confirmation)." \
  "Press Enter."

step 10-settings-ondevice "Settings screen with On-device provider" \
  "Open the Settings tab. Provider should show 'On-device (llama.cpp)'." \
  "API key, model name and base URL should be hidden, and an 'Active model' row should be shown." \
  "Also check the temperature slider and 'LAST 20 MESSAGES'. Press Enter."

step 11-settings-cloud "Settings screen with a cloud provider" \
  "Tap the Provider row and pick OpenAI (or Gemini, Anthropic or Groq)." \
  "Paste your API key for that provider. Leave the model name empty to use the default, or type one." \
  "Tap 'Save changes'. The key preview must show dots, not the full key. Press Enter."

step 12-chat-cloud "Cloud chat with OpenAI" \
  "Go to the Chat tab, tap the New chat icon (top right), and send 'Reply with one short sentence.'" \
  "Wait for the reply. Press Enter and note if it worked or which error text appeared."

step 13-chat-cloud-other "Other cloud providers (optional)" \
  "Optional: in Settings switch to a second provider (Gemini, Anthropic, Groq, or Custom with an OpenAI-compatible URL)," \
  "save, then send one message in a new chat. Skip this step with s + Enter if you do not have another key." \
  "Press Enter."

step 14-dark "System dark mode (optional)" \
  "Switch the phone to dark mode (quick settings tile or Display settings), then look at the Chat and Settings screens." \
  "The app should follow the system dark theme. Press Enter (or s + Enter to skip)."

say ""
say "------------------------------------------------------------"
say "Collecting logs..."
"${A[@]}" logcat -d -v time > "$OUT/logcat.txt" 2>/dev/null || true
"${A[@]}" logcat -d -b crash -v time > "$OUT/crash.txt" 2>/dev/null || true
{
  echo "Device: $MODEL, Android $RELEASE (SDK $SDK), ABI $ABI"
  echo "Date: $(date)"
  echo "APK: $APK"
  echo "App version: $("${A[@]}" shell dumpsys package "$PKG" 2>/dev/null | tr -d '\r' | grep -m1 versionName)"
  echo ""
  echo "-- crash buffer (com.nexusai.app) --"
  grep -A12 "com.nexusai.app" "$OUT/crash.txt" 2>/dev/null | tail -40 || true
  echo ""
  echo "-- app files --"
  "${A[@]}" shell run-as "$PKG" ls -la files 2>/dev/null | tr -d '\r' || true
  "${A[@]}" shell run-as "$PKG" ls -la files/models 2>/dev/null | tr -d '\r' || true
  echo ""
  echo "-- screenshots --"
  ls -1 "$OUT"/*.png 2>/dev/null || true
} > "$OUT/summary.txt" 2>&1

CRASH_LINES="$(grep -c "FATAL EXCEPTION" "$OUT/crash.txt" 2>/dev/null || true)"
say "Done. Screenshots and logs are in: $OUT/"
say "Crash entries in the crash buffer: ${CRASH_LINES:-0}"
say "Send back the whole $OUT folder (summary.txt, crash.txt, logcat.txt and the PNG files)."
