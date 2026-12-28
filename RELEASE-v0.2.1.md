# BalanceBar v0.2.1 リリースノート案

## 日本語

Shizuku経由でAndroidの音量左右バランスを調節するアプリ「BalanceBar（左右バランス）」の初公開です。rootは不要です。

### 機能
- 中央原点カプセルバー（ドラッグ＋中央スナップ）と−／＋ボタン（タップ／長押し連続）
- ±ボタンの刻み値をアプリとウィジェットで別々に設定（1 / 2 / 5 / 10 / 20）
- ホーム画面ウィジェット（バー表示＋−／＋／リセット）
- 再生デバイス検知とデバイス別プリセット：本体スピーカー / USB / Bluetooth（デバイスごと）/ 有線 / HDMIなどを検知し、値をデバイスごとに覚えて切替時に自動適用（ON/OFF可）
- アプリ内でShizuku権限リクエストを表示
- Material You / ダークモード、日本語・英語

### 必要なもの
- Android 8.0 (API 26) 以上
- Shizukuが起動していること（ワイヤレスデバッグ等）

権限はShizuku APIとバイブレーションのみで、ネットワーク送信はしません。自動適用はアプリのプロセスが生きている間と、アプリ起動・ウィジェット操作時に働きます。

---

## English

First public release of BalanceBar, an app to adjust Android's master L/R audio balance via Shizuku. No root required.

### Features
- Center-origin capsule slider plus − / + buttons (tap / long-press repeat)
- Separate +/− step sizes for the app and the widget (1 / 2 / 5 / 10 / 20)
- Home-screen widget with bar, − / + and reset
- Playback-device detection with per-device presets (built-in speaker / USB / Bluetooth per device / wired / HDMI), auto-applied on device change (toggleable)
- In-app Shizuku permission request
- Material You, dark mode, Japanese / English

### Requirements
- Android 8.0 (API 26) or later
- A running Shizuku (e.g. via wireless debugging)

Only Shizuku API and vibration permissions are used; no network traffic. Auto-apply works while the app process is alive and on app launch / widget interaction.
