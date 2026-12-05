# PICS Glass

交差点の信号機が出している **高度化PICS** のBLEアドバタイズをAndroidで受信し、
ARグラス **SABERA** にリアルタイムで表示するアプリ。
PICSの解析方法は [ble-pics-viewer](https://github.com/yumu19/ble-pics-viewer) に基づいている。

```
 スマホ（Android）                                 SABERA
 ┌──────────────────────────┐   キャンバス画像   ┌──────────────┐
 │ BLEスキャン（受信のみ）    │ ───────────────▶ │ 576×360 8階調 │
 │  ├ 0x01CE 高度化PICS       │   SABERA App SDK  └──────────────┘
 │  ├ 0xFFFF テスト送信機      │
 │  └ 周辺のBLE機器            │
 │ 画面を描いて差分だけ送信     │
 └──────────────────────────┘
```

## グラスの表示

| 画面 | いつ | 内容 |
|---|---|---|
| 信号 | PICS（またはテスト・デモ）の信号を受信中 | 交差点名、歩行者信号の絵柄（赤=立つ人 / 青=歩く人、青点滅は点滅）、状態、残り8段階、もう一方の信号、受信からの経過 |
| 信号（更新なし） | 5秒以上更新がない | 絵柄を暗くして点滅を止め、経過秒数を出す。30秒で周辺BLEへ戻る |
| 周辺BLE | PICSが見つからない／タップで切替 | 周辺のBLE機器の台数、電波の強い順に3台 |

グラスのタッチ操作: **タップ** 表示切替（自動 ⇄ 周辺BLE）／**ダブルタップ** 信号1と2の入れ替え／**長押し** 表示の一時停止・再開。

### グラスへの描き方

「グラス」タブの「グラスの見え方」で切り替えられる。

- **コマ送り（既定）**: 上半分（交差点名・絵柄・状態・残り）を 544×168 の画像に描き、
  `startCanvasAnimation()` の枠へ `sendCanvasAnimationFrame()` で1コマとして送る。
  グラスはコマを受け取り切ってから表示を切り替えるので、送っている途中の乱れが見えない。
  中身が変わったときだけ1コマ送る。下半分（もう一方の信号・受信状態）と青点滅の印は
  キャンバスのテキスト要素で出し、変わった行だけ送る。テキストはグラスの字形で描かれるので、
  アプリのプレビューとは字の形と大きさが少し違う。
- **タイル**: 画面を7枚の画像タイルに分けて `sendCanvasImage()` で送り、変わったタイルだけ送り直す。
  画像を送り直している間、その部分に横線などの乱れが出る（実機で確認）。比べるために残している。

どちらも 3bit RLE の圧縮サイズから送信時間を見積もり、送り切る前に次を積まないようにしている（遅延が溜まらない）。

### 明るさ

「グラスの見え方」で自動または5段階（`BRIGHTNESS_LEVEL` 0..4）を選べる。グラス本体の設定を
書き換えるため、ほかのアプリにも効く。アプリで選んだ値は保存し、つなぎ直したときに送り直す。

## PICS が近くにないとき

- **テスト送信機**: 2台目のAndroidで「テスト送信」タブを開いて送信を始めると、
  PICSと同じ形のデータを出す。メーカーIDはBluetooth SIGのテスト用 `0xFFFF` にしてあり、
  本物の `0x01CE` は名乗らないので、近くの信GO!などに偽の信号が出ることはない。
- **デモ**: 「グラス」タブの「デモ」で、BLEなしで架空の交差点を流す（本物と同じ解析経路を通る）。
- **周辺BLE**: PICSがなくても、周りのスマホ・イヤホン・ビーコンの数と電波の強さを表示する。

## ビルド

[mise](https://mise.jdx.dev/) で JDK 17 と Android SDK を揃える。

```bash
cd pics-glass
mise install
mise run build      # デバッグAPK
mise run test       # ユニットテスト
mise run install    # 接続中の端末にインストールして起動
```

SDK `sabera-app-core:1.1.5` は `https://sdk.sabera.glass/maven` から認証なしで取得する。
`compileSdk` 37 が必要（`platforms;android-37.0`）。

### 表示の確認（デバッグビルド）

グラスへ送った画面と同じものを、アプリ内のPNGとして取り出せる。

```bash
mise run preview      # → build/preview.png（グラスに出している画面）
mise run screenshot   # → build/phone.png（スマホの画面）
# adb から状態を切り替える
adb shell am start -n shigo.sabera.picsglass/.MainActivity --ez demo true          # デモ開始
adb shell am start -n shigo.sabera.picsglass/.MainActivity --es view radar         # 周辺BLE表示
adb shell am start -n shigo.sabera.picsglass/.MainActivity --ez scan true --ei tab 0
```

## 安全とプライバシー

- グラスの表示は補助。横断の可否は判断せず、必ず現地の信号を確認するよう画面に出す。
- 残り値は仕様上の単位が確定していないため、秒数にせず8段階で表示する。
- 受信専用。信号機への送信・接続・操作はしない（テスト送信機も `0x01CE` は使わない）。
- 受信データはメモリー内だけで扱い、外部送信・保存はしない。

## ライセンス

このアプリは [Apache License 2.0](LICENSE)。ble-pics-viewer（MIT）と Sabera App SDK Samples（Apache-2.0）に
由来する部分を含む。SDK 本体には SABERA App SDK 利用規約が適用される。
詳細は [NOTICE](NOTICE) と [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。アプリ内では「情報」タブで全文を表示する。

## 依存の固定と更新

- Gradle 本体は `gradle/wrapper/gradle-wrapper.properties` の `distributionSha256Sum` で、
  ライブラリとプラグインはバージョンを `*.lockfile` で、中身を `gradle/verification-metadata.xml` の sha256 で固定している。
- 継続的な保守はしない前提なので、Dependabot などの自動更新は使っていない。
- 依存を足す・上げるときは、ビルドファイルを書き換えたあとに次を実行して、両方の差分をコミットする。

```bash
./gradlew buildEnvironment :app:dependencies --write-locks
./gradlew --write-verification-metadata sha256 :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest
```
