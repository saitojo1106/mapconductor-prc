<!--
タイトル: 【Android】MapConductor × LoRa / Meshtastic で作る「圏外グループマップ」― 位置パケット解析・信号品質色分け・メッシュリンク描画
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor, LoRa, Meshtastic
-->

# はじめに

登山や災害の現場では、携帯キャリアの電波が届かないことが普通にあります。そこで注目されるのが LoRa（Long Range）を使ったメッシュ通信で、Meshtastic はその代表的なオープンソース実装です。各ノードが GPS 位置・バッテリー残量・電波状態をブロードキャストし、ノード同士が中継して数十 km 単位で位置を共有できます。

本記事では、Meshtastic 風の位置パケットを解析して、圏外でも「仲間がどこにいて、電波がどれくらい届いているか」を地図上に出す `LoraMeshMapScreen.kt` を作った記録をまとめます。

- ノード ID・座標・RSSI/SNR・バッテリー・最終受信時刻を JSON からパース
- RSSI と SNR の **悪い方** を採用して信号品質を 4 段階に色分け
- 最終受信からの経過時間で「オンライン / 遅延 / ロスト」を判定
- 自分 → 各ノードは実測 RSSI のリンク、仲間同士は距離推定のリンクを `Polyline` で描画
- 擬似パケット受信シミュレーションで、通信が途絶えたノードが遅延 → ロストへ変わる様子を再現
- MapLibre ↔ Open Mobile Maps を切り替えてもカメラ位置を引き継ぐ
- Android API に依存しない純粋ロジックへ切り出し、JVM ユニットテスト 26 ケースで固定

<!-- スクリーンショット: 代表カットは screenshots/demo-lora-mesh-map.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![圏外グループマップ全景（信号品質色分けマーカーとメッシュリンク・エミュレータ撮影）](screenshots/demo-lora-mesh-map.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

> 📷 未撮影（実機撮影待ち）: ノード詳細（InfoBubble に RSSI/SNR・電池・最終受信・ホップ数） （予定ファイル: `screenshots/issue-45-lora-mesh-node-detail.png`）

> 📷 未撮影（実機撮影待ち）: シミュレーションで遅延・ロストに変わった状態 （予定ファイル: `screenshots/issue-45-lora-mesh-timeout.png`）

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/LoraMeshMapScreen.kt`
純粋ロジック: `app/src/main/java/com/example/mapconductorprc/demos/LoraMeshMapLogic.kt`
テスト: `app/src/test/java/com/example/mapconductorprc/demos/LoraMeshMapLogicTest.kt`

:::note info
代表スクリーンショットはヘッドレスエミュレータで撮影済みです（実機の LoRa 受信カットは未撮影）。`:app:testDebugUnitTest`（LoRa ロジックの 26 ケースを含む）と `:app:assembleDebug` の成功は確認していますが、実機での描画・タップ操作・BLE/シリアル経由の実パケット受信は未確認です。本画面は `CatalogScreen` に登録済みです（デモ ID: `lora-mesh-map`）。
:::

:::warning
同梱している座標・RSSI・SNR・バッテリーは **北アルプス・涸沢カール周辺を模したデモデータ** です。実際の遭難救助や通信品質の判断には使えません。LoRa の利用には電波法上の制限（周波数・送信出力・技適）が適用されます。実運用では Meshtastic 公式ドキュメントと地域のルールを確認してください。
:::

# できあがったもの

| 項目 | 実装 |
|---|---|
| パケット形式 | Meshtastic の「from radio」形式（`from` / `rxRssi` / `rxSnr` / `decoded.position.latitudeI` / `deviceMetrics.batteryLevel`）と、フラットな簡易 JSON の両対応 |
| パケット入力 | 単一 JSON・JSON 配列・NDJSON（1 行 1 パケット）。壊れた要素は捨てて残りを描画 |
| 信号品質 | RSSI と SNR を各 4 段階に変換し、悪い方を総合ランクに採用。良好（緑）/ 安定（黄緑）/ 弱め（黄）/ 微弱（赤）/ 不明（灰） |
| 生存判定 | 最終受信から 120 秒以内 = オンライン、600 秒以内 = 遅延、それ超 = ロスト |
| メッシュリンク | 自分 ↔ 各ノードは受信 RSSI/SNR による実測線（太線）。仲間同士は 1.5 km 以内を距離推定線（細い半透明）で結ぶ |
| ロスト時 | マーカーを灰化し、そのノードへのリンクは描かない（切断として表現） |
| 疑似受信 | 2 秒ごとにシミュレーション時刻を 60 秒進め、送信周期が来たノードだけ `lastSeen` を更新。電池は 5 tick ごとに 1% 減 |
| 詳細表示 | マーカータップで `InfoBubble`。ノード ID・状態・信号・電池・ホップ数・自分からの距離を表示 |
| プロバイダ切替 | MapLibre ↔ Open Mobile Maps。切替時にカメラ位置を引き継ぎ、ノード・リンクは共通データから再描画 |
| テスト | パース・マージ・信号品質境界・タイムアウト境界・ホップ数・メッシュリンク・シミュレーション・整形・バウンドの 26 ケース |

# Meshtastic の位置パケットを読む

Meshtastic のノードは、位置情報を次のような protobuf 由来の JSON として扱えます（実際の受信経路は BLE・USB シリアル・MQTT など）。緯度経度は `latitudeI` / `longitudeI` という **1e-7 度単位の整数** で入るのがポイントです。

```json:meshtastic_packet.json
{
  "id": 112233,
  "from": 2712847316,
  "to": 4294967295,
  "rxTime": 1765000123,
  "rxRssi": -92,
  "rxSnr": 7.25,
  "hopStart": 3,
  "hopLimit": 1,
  "decoded": {
    "portnum": "POSITION_APP",
    "position": {
      "latitudeI": 362899000,
      "longitudeI": 1376479000,
      "time": 1765000120
    },
    "user": { "shortName": "TARO" },
    "deviceMetrics": { "batteryLevel": 82 }
  }
}
```

`latitudeI = 362899000` は `36.2899` 度です。`from` は 32bit のノード番号なので、慣例に合わせて `!a1b2c3d4` 形式へ変換します。

```kotlin:LoraMeshMapLogic.kt
internal const val LORA_POSITION_SCALE = 10_000_000.0

internal fun loraNodeIdFromNumber(nodeNumber: Long): String =
    "!" + (nodeNumber and 0xFFFF_FFFFL).toString(16).padStart(8, '0')
```

パーサは Android の `org.json` を使わず、標準ライブラリだけで読む小さな JSON リーダーを同梱しました。`org.json` は JVM ユニットテストではスタブになり、パース処理をそのままテストできないためです。

```kotlin:LoraMeshMapLogic.kt
val latitude = (loraNumber(position ?: emptyMap<String, Any?>(), "latitudeI")
    ?.div(LORA_POSITION_SCALE))
    ?: loraNumber(position ?: emptyMap<String, Any?>(), "latitude", "lat")
    ?: loraNumber(raw, "latitude", "lat")
    ?: return null
```

あわせて次のような異常系を捨てています。

- 緯度経度が欠けている
- 範囲外（緯度 ±90 度、経度 ±180 度を超える）
- `(0, 0)`（Meshtastic は未測位時にこの値を送ることがある）
- ノード ID が無い

単一 JSON だけでなく、配列や NDJSON も受け付けます。壊れた行は全体の失敗にせず、その行だけ捨てます。

```kotlin:LoraMeshMapLogic.kt
internal fun parseLoraPackets(
    text: String,
    fallbackTimestampSeconds: Long = 0L,
): List<LoraPositionPacket> = loraJsonDocuments(text).mapNotNull { document ->
    (document as? Map<*, *>)?.let { parseLoraPacket(it, fallbackTimestampSeconds) }
}
```

同じノードから複数パケットが届いた場合は、`lastSeen` が最も新しいものを採用します。ただし最新パケットで `shortName` や `batteryLevel` が欠けることがあるため、古いパケットの値で補完します。

# 信号品質：RSSI と SNR の「悪い方」を採る

LoRa は受信強度（RSSI）が大きくても、雑音に対する信号の比（SNR）が崩れると復調できません。そこで両方を 4 段階にスコア化し、**min（悪い方）** を総合ランクにしました。

| スコア | RSSI | SNR |
|---|---|---|
| 3（良好） | -85 dBm 以上 | +5 dB 以上 |
| 2（安定） | -100 dBm 以上 | 0 dB 以上 |
| 1（弱め） | -115 dBm 以上 | -7 dB 以上 |
| 0（微弱） | -115 dBm 未満 | -7 dB 未満 |

```kotlin:LoraMeshMapLogic.kt
internal fun loraSignalRank(rssiDbm: Int?, snrDb: Double?): LoraSignalRank {
    val rssi = loraRssiScore(rssiDbm)
    val snr = loraSnrScore(snrDb)
    val score = when {
        rssi != null && snr != null -> minOf(rssi, snr)
        rssi != null -> rssi
        snr != null -> snr
        else -> return LoraSignalRank.UNKNOWN
    }
    return when (score) {
        3 -> LoraSignalRank.EXCELLENT
        2 -> LoraSignalRank.GOOD
        1 -> LoraSignalRank.FAIR
        else -> LoraSignalRank.POOR
    }
}
```

片方しか受信できていない場合（たとえば SNR だけ欠けている）は、取れている方のスコアで判定します。両方欠けていれば「不明」として灰色にします。境界値はテストで固定しているので、閾値を変えたときに意図しないランク移動があれば検出できます。

# 生存タイムアウト：オンライン / 遅延 / ロスト

オフラインメッシュでは「最後にいつ届いたか」が重要です。最終受信からの経過秒数だけで 3 状態に分けます。

```kotlin:LoraMeshMapLogic.kt
internal const val LORA_ONLINE_WINDOW_SECONDS = 120L
internal const val LORA_DELAYED_WINDOW_SECONDS = 600L

internal fun loraNodeStatus(elapsedSeconds: Long): LoraNodeStatus = when {
    elapsedSeconds <= LORA_ONLINE_WINDOW_SECONDS -> LoraNodeStatus.ONLINE
    elapsedSeconds <= LORA_DELAYED_WINDOW_SECONDS -> LoraNodeStatus.DELAYED
    else -> LoraNodeStatus.LOST
}
```

- **オンライン**（0〜120 秒）: 直近のパケットが届いている
- **遅延**（121〜600 秒）: 山陰・中継切れなどで届いていないが、まだ復帰しそう
- **ロスト**（601 秒〜）: 一定時間音沙汰なし。マーカーを灰化してリンクを切る

端末の時計がずれて未来のタイムスタンプが来ても、経過秒数は `0` に丸めています。負の経過時間で「オンライン」に化けるのを防ぐためです。

最終受信時刻そのものは `lastSeenEpochSeconds` に保持し、表示では「18秒前」「2分前」のような相対表記にします。生の UNIX 時刻をそのまま出すより、現場では直感的です。

# メッシュリンクを Polyline で描く

地図上にリンクを描くとき、**すべての線を同じ意味にしない** ことが大事です。受信側の RSSI は「自分がそのノードから受けた電波」であり、仲間同士のリンク品質ではありません。そこで 2 種類に分けました。

1. **自分 ↔ 各ノード（実測）**: そのノードの RSSI/SNR から信号品質を決め、太い線で描く
2. **仲間同士（推定）**: 直接の RSSI が無いので、距離 1.5 km 以内なら距離比で品質を推定し、細い半透明線で描く

```kotlin:LoraMeshMapLogic.kt
internal fun buildLoraMeshLinks(
    nodes: List<LoraNode>,
    nowEpochSeconds: Long,
    selfNodeId: String? = LORA_SELF_NODE_ID,
    peerRangeMeters: Double = LORA_PEER_LINK_RANGE_METERS,
): List<LoraMeshLink> {
    // ロストしたノードはリンクを張らない
    val alive = nodes.filter {
        it.nodeId != selfNodeId && it.status(nowEpochSeconds) != LoraNodeStatus.LOST
    }
    // 自分 → 各ノードは measured
    // 仲間同士は距離推定（estimated）
}
```

画面側はリンク 1 本につき 1 つの `PolylineState` を作り、品質に応じて色と太さを変えます。`Polyline` は線ごとに色を持てるので、リンクの本数ぶん状態を作るのが素直です。

```kotlin:LoraMeshMapScreen.kt
PolylineState(
    points = listOf(from.position, to.position),
    id = link.id,
    strokeColor = loraSignalColor(link.rank).copy(
        alpha = if (link.estimated) 0.45f else 0.8f,
    ),
    strokeWidth = if (link.estimated) 2.dp else 4.dp,
    geodesic = true,
    clickable = false,
    zIndex = if (link.estimated) 2 else 3,
)
```

`geodesic = true` にしておくと、広い範囲で線が地球の曲率に沿って見えます。山岳地図では数 km 単位になるため、直線補間より自然です。推定リンクは半透明にして「実測ではない」ことを視覚的にも分けています。

# 擬似パケット受信シミュレーション

実機なしでもタイムアウトの挙動を確認できるよう、受信シミュレーションを入れました。2 秒ごとにシミュレーション時刻を 60 秒進め、各ノードの送信周期が来たときだけ `lastSeen` を更新します。

```kotlin:LoraMeshMapLogic.kt
internal fun simulateLoraTick(
    profiles: List<LoraNodeProfile>,
    previousNodes: List<LoraNode>,
    tick: Int,
    nowEpochSeconds: Long,
    selfNodeId: String? = LORA_SELF_NODE_ID,
): List<LoraNode> {
    profiles.forEach { profile ->
        if (tick >= profile.silentAfterTick) return@forEach
        if (tick % profile.transmitEveryTicks != 0) return@forEach
        // lastSeen と電池、座標の揺らぎを更新
    }
    // 自分（受信側）は常に生存扱い
}
```

デモには 6 人の仲間を用意し、初期状態で 3 つの状態が同時に見えるようにしています。

| ノード | 送信周期 | 初期の最終受信 | 初期状態 |
|---|---|---|---|
| TARO（横尾方面） | 毎 tick | 18 秒前 | オンライン |
| HANA（涸沢小屋） | 2 tick | 45 秒前 | オンライン |
| MIKI（カール上部） | 2 tick | 95 秒前 | オンライン |
| KENTA（穂高岳山荘方面） | 3 tick | 170 秒前 | 遅延 |
| SORA（奥穂高方面） | 送信停止 | 900 秒前 | ロスト |
| YUI（前穂高方面） | 3 tick（途中で停止） | 40 秒前 | オンライン → 遅延 → ロスト |

YUI は tick 6 以降に送信を止めるので、しばらく見ていると「オンライン → 遅延 → ロスト」と変化します。電池は 5 tick ごとに 1% 減り、座標は ±10〜25 m の範囲で揺らぎます。乱数は使わず、tick とノード ID から決まる決定的な値なので、ユニットテストでも同じ結果になります。

シミュレーションを一時停止すると `lastSeen` も時刻も止まり、リセットで初期状態へ戻ります。

# 画面の構成

画面は大きく 3 つです。

1. **地図**: `MapLibreMapView` または `OpenMobileMapsMapView`。`Polyline` → `Marker` → `InfoBubble` の順に描画
2. **上部パネル**: シミュレーション時刻、tick、オンライン / 遅延 / ロストの件数、プロバイダ名
3. **下部パネル**: 一時停止・リンク表示・リセット・全体表示・プロバイダ切替、ノードチップ一覧、選択ノードの詳細

マーカーの塗り色は信号品質、ロスト時は灰色です。ラベルは `shortName` の先頭 4 文字にしました。Meshtastic の `shortName` は 4 文字程度が慣例なので、そのまま収まります。自分だけは黒で「自分」と表示し、地図上で見失わないようにしています。

```kotlin:LoraMeshMapScreen.kt
val fill = when {
    isSelf -> LORA_SELF_COLOR
    status == LoraNodeStatus.LOST -> LORA_LOST_COLOR
    else -> loraSignalColor(node.signalRank())
}
```

`InfoBubble` ではノード ID だけでなく、最終受信の相対時刻・信号品質・RSSI/SNR・電池・ホップ数・自分からの距離を出します。ホップ数は `hopStart - hopLimit` で推定し、値が欠けていれば「不明」にします。

```kotlin:LoraMeshMapLogic.kt
internal fun loraHopsAway(hopStart: Int?, hopLimit: Int?): Int? {
    if (hopStart == null || hopLimit == null) return null
    if (hopStart < 0 || hopLimit < 0) return null
    return (hopStart - hopLimit).coerceAtLeast(0)
}
```

プロバイダを切り替えるときは、切替先へ現在のカメラ位置を `moveCameraTo` で渡します。ノードとリンクは同じ Compose 状態から再構築されるため、データの持ち替えは不要です。

# テストで固定したこと

`LoraMeshMapLogicTest.kt` には 26 ケースを入れました。主な観点は次のとおりです。

- Meshtastic 形式の `latitudeI` / `longitudeI` / `rxRssi` / `rxSnr` / `batteryLevel` / `hopStart` / `hopLimit` を正しく読む
- フラット形式、文字列の数値、タイムスタンプ欠落時のフォールバック
- 配列・NDJSON のパースと、壊れた行のスキップ
- `(0, 0)`・範囲外・ID なしパケットの拒否
- 最新パケットの採用と、名前・電池の補完
- RSSI/SNR の各境界値と「悪い方を採る」ルール
- 経過 120 / 121 / 600 / 601 秒のちょうどでの状態遷移
- 未来時刻・負の経過時間のクランプ
- ホップ数の推定と不正値
- 自分リンクは実測、仲間リンクは距離推定、ロストは除外
- 送信周期・送信停止・電池減少・座標揺らぎ・自分がロストしないこと
- 相対時刻・電池・信号・JST 時計の整形
- 全ノードを含むバウンド

ビルドとテストは次のコマンドで確認しました。

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk \
  ./gradlew :app:testDebugUnitTest :app:assembleDebug
```

# 実機でつなぐなら

この画面はデモデータの受信シミュレーションですが、実運用では次のどこかで実パケットへ差し替えることになります。

- Android アプリから BLE で Meshtastic ノードへ接続する
- USB シリアル（CDC-ACM）で受信する
- MQTT ブリッジやゲートウェイ経由で JSON を受ける

いずれの場合も、受信した JSON を `parseLoraPackets()` に渡し、`mergeLoraNodes()` でノード一覧を更新する形にすれば、描画側はそのまま使えます。BLE 接続やシリアル通信は Android API に依存するため、この記事では純粋ロジックの外側に置いています。

注意点として、LoRa の RSSI/SNR はアンテナ・地形・天候・送信出力で大きく変わります。本記事の閾値はデモ用の目安であり、実際の機材でキャリブレーションする必要があります。また、日本国内で LoRa を使う場合は技適のある機器と適切な周波数・出力の設定が必須です。

# まとめ

- Meshtastic の位置パケットは `latitudeI` / `longitudeI` の 1e-7 度整数と、`rxRssi` / `rxSnr` を読むだけで地図に出せる
- 信号品質は RSSI と SNR の悪い方を採用すると、見た目と実際の通信可否が乖離しにくい
- 最終受信からの経過時間でオンライン / 遅延 / ロストを分けると、圏外メッシュの「生きている感」が伝わる
- 実測リンクと距離推定リンクを線の太さ・透明度で区別すると、地図の意味が曖昧にならない
- 乱数を使わない疑似受信にすると、タイムアウトの挙動をテストとデモの両方で再現できる

圏外環境の地図は「今どこにいるか」だけでなく「誰の電波がまだ届いているか」が意思決定に効きます。MapConductor の `Marker` / `Polyline` / `InfoBubble` は、その情報を少ないコードで地図へ載せるのに向いていると感じました。

# 参考

- Meshtastic 公式ドキュメント: https://meshtastic.org/docs/
- Meshtastic Protobuf / Position: https://meshtastic.org/docs/development/protobufs/
- MapConductor: https://github.com/mapconductor
