# BalanceBar v0.3.0 リリースノート案

## 日本語

### ウィジェットのサイズが増えました
ホーム画面ウィジェットを5種から選べるようになりました：4×2（従来）／4×1スリム／2×2コンパクト／2×1ミニ／1×4縦型。リサイズでも実サイズに合わせてレイアウトが自動で切り替わります。ウィジェットに現在の再生デバイス名も表示します。

### 確認音・左右反転・Undo・直接入力
- 確認音：左のみ／両ch／右のみを鳴らして、左右の聞こえ方をその場で確認できます
- 左右反転：ワンタップで値を反転します
- Undo：直前の変更を取り消せます
- 数値をタップして直接入力できるようになりました

### 設定の追加
- 触覚の強さ（アプリ・ウィジェット共通）
- 中央スナップ幅
- スライダーの刻み値への吸着

### 安定化
同期・ライブ書込・ウィジェット連打まわりの競合対策、プリセット適用時の保存先修正、警告表示の区別を入れました。

実機未確認の項目を含みます。Shizukuが必要です。権限はShizuku APIとバイブレーションのみで、ネットワーク送信はしません。デバイス別プリセットの自動適用はアプリのプロセスが生きている間と、アプリ起動・ウィジェット操作時に働きます。

---

## English

### More widget sizes
The home-screen widget now comes in five sizes: 4×2 (original), 4×1 slim, 2×2 compact, 2×1 mini, and 1×4 tall. Resizing switches the layout automatically to fit. The widget also shows the current playback device name.

### Test tone, swap, undo, direct input
- Test tone: play left-only / both / right-only to check balance by ear
- Swap L/R with one tap
- Undo the last change
- Tap the value to type it directly

### New settings
- Haptic strength (shared by app and widget)
- Center snap width
- Slider step snapping

### Stability
Race fixes around sync, live writes and rapid widget taps, a preset save-target fix, and clearer warning states.

Includes items not yet verified on a real device. A running Shizuku is required. Only Shizuku API and vibration permissions are used; no network traffic. Per-device preset auto-apply works while the app process is alive and on app launch / widget interaction.
