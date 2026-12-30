# BalanceBar（左右バランス）

Shizuku 経由で Android の音量左右バランス（master balance）を調節するアプリです。root は不要です。

## 機能

- 中央原点カプセルバー（ドラッグ＋中央スナップ）と −／＋ ボタン（タップ／長押し連続）
- **± ボタンの刻み値をアプリとウィジェットで別々に設定**（1 / 2 / 5 / 10 / 20）
- ホーム画面ウィジェット（4×2／4×1スリム／2×2／2×1ミニ／1×4縦型、リサイズで自動切替）：バー表示＋ −／＋／リセット、再生デバイス名表示
- 確認音（左のみ／両ch／右のみ）、左右反転、Undo、数値タップで直接入力
- 触覚の強さ、中央スナップ幅、スライダーの刻み値吸着を設定可能
- **再生デバイス検知とデバイス別プリセット**
  - 本体スピーカー / USB / Bluetooth（デバイスごと）/ 有線 / HDMI などを検知
  - 値を決めると現在デバイスのプリセットとして自動で覚える
  - デバイスが切り替わったらプリセットを自動適用（ON/OFF 可）
  - 自動適用はアプリのプロセスが生きている間と、アプリ起動・ウィジェット操作時に働きます
- アプリ内で Shizuku 権限リクエストを表示
- Material You / ダークモード、日本語・英語

## 必要なもの

- Android 8.0 (API 26) 以上
- [Shizuku](https://shizuku.rikka.app/) が起動していること（ワイヤレスデバッグ等）

権限は Shizuku API とバイブレーションのみです。ネットワーク送信はしません。

## ビルド

GitHub Actions で自動ビルドします（`.github/workflows/build.yml`）。
push / pull request / 手動実行で debug APK と release APK が artifact として上がります。

release APK の署名は任意です。リポジトリ Secrets に以下を設定すると署名済み APK も生成されます。

- `BALANCEBAR_KEYSTORE_BASE64`（keystore を base64 化したもの）
- `BALANCEBAR_KEYSTORE_PASSWORD`
- `BALANCEBAR_KEY_ALIAS`
- `BALANCEBAR_KEY_PASSWORD`

Secrets が無い場合、release APK は未署名（インストール不可）で、debug APK のみインストール可能です。

ローカルビルド:

```sh
./gradlew assembleDebug assembleRelease
```

JDK 17 と Android SDK（compileSdk 35 / build-tools 35.0.0）が必要です。

## 仕組み

Shizuku UserService（shell / root 権限）から `AudioSystem.setMasterBalance` を呼び、
あわせて `Settings.System` の `master_balance` にも書き込んで永続化します。
読み戻しは実値 → 設定値 → 保存値の順です。

再生デバイスの検知は `AudioManager.getAudioDevicesForAttributes(USAGE_MEDIA)`（API 34+）を使い、
取得できない場合は出力デバイス一覧からの推定にフォールバックします。
Bluetooth は製品名（取得できればアドレス）でデバイスごとに区別します。追加権限は要求しません。

---

# BalanceBar (English)

Adjust Android's master L/R audio balance via Shizuku. No root required.

- Center-origin capsule slider plus − / + buttons (tap / long-press repeat)
- **Separate +/− step sizes for the app and the widget** (1 / 2 / 5 / 10 / 20)
- Home-screen widget in five sizes (4×2 / 4×1 slim / 2×2 / 2×1 mini / 1×4 tall, auto-switching on resize) with bar, − / + , reset and playback-device name
- Test tone (left / both / right), L/R swap, undo, tap value for direct input
- Haptic strength, center snap width and slider step snapping settings
- **Playback-device detection with per-device presets** (built-in speaker / USB /
  Bluetooth per device / wired / HDMI). Values are remembered per device and
  auto-applied on device change (toggleable).
- In-app Shizuku permission request, Material You, Japanese / English

Requires Android 8.0+ and a running Shizuku. Only Shizuku API and vibration
permissions are used; no network traffic.

Builds run on GitHub Actions; see the Japanese section above for signing secrets.
