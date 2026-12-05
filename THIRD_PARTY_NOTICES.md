# サードパーティ表記

PICS Glass の配布物（APK）に含まれる第三者のソフトウェアと、その表記。
アプリ内では「情報」タブ →「オープンソースライセンス」で全文を表示する
（SABERA App SDK 利用規約 第5条1項の表示義務に対応）。

| ソフトウェア | ライセンス | 経路 | 全文 |
|---|---|---|---|
| ble-pics-viewer（解析方法を移植） | MIT · Copyright (c) 2025 Tsubasa Yumura | ソースに移植 | `app/src/main/assets/licenses/ble-pics-viewer-mit.txt` |
| Sabera App SDK Samples（接続手順を流用） | Apache-2.0 · Copyright 2026 株式会社jig.jp | ソースに流用・改変 | `LICENSE`, `.../sabera-sdk-samples-NOTICE.txt` |
| SABERA App SDK 1.1.5 | SABERA App SDK 利用規約（Apache-2.0 の対象外） | Maven 依存 | <https://github.com/jig-SABERA/sabera-sdk-packages/blob/main/TERMS.md> |
| Opus (libopus) 1.4 | BSD 3-Clause | SDK の aar に同梱（`libopus.so`） | `.../opus-LICENSE.txt` |
| SLF4J API 2.0.19 | MIT · Copyright (c) 2004-2023 QOS.ch | SDK → ktor 経由の推移的依存 | `.../slf4j-mit.txt` |
| Kotlin, kotlinx.*, AndroidX, Jetpack Compose, Compose Multiplatform, Ktor, com.ditchoom:buffer, JSpecify, Guava listenablefuture, JetBrains annotations | Apache-2.0 | Maven 依存 | `.../dependencies.txt`, `.../apache-2.0.txt` |

## 注意

- Opus は aar 同梱のネイティブライブラリで、Gradle の依存から一覧を作るツールには出てこない。
  SDK ドキュメントは aar 内の `META-INF/third-party-notices/opus-LICENSE.txt` に全文があるとしているが、
  1.1.5 の aar には含まれていなかったため、SDK ドキュメント（third-party-notices.md）掲載の全文を同梱している。
- 依存を追加・更新したら、次で一覧を取り直し、Apache-2.0 以外が増えていないか確認する。

```bash
./gradlew :app:dependencies --configuration releaseRuntimeClasspath
```

## データ

高度化PICSの交差点データ（警察庁オープンデータ）はこのアプリには同梱していない。
受信したBLEアドバタイズの内容だけを表示する。
