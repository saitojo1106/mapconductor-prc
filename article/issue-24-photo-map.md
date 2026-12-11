<!--
タイトル: 【Android】写真の Exif GPS を読み込んでフォトマップを作る ― DMS（度・分・秒）を十進経緯度へ変換し、撮影タイムライン順に並べる
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor, Exif, 写真
-->

# はじめに

スマホで撮った写真には、撮影した場所と時刻が Exif の GPS タグに残っています（位置情報をオンにして撮影した場合）。これを地図に載せると「いつ・どこで撮った写真か」が一目で分かるフォトマップになりますが、実装ではいくつかつまずきます。

- 座標が `35°40′52.32″N` のような DMS（度・分・秒）形式で、地図ライブラリが欲しい十進度（緯度 35.6812）ではない
- Exif の中では有理数（分数）の並び `35/1,40/1,5232/100` として格納されている
- GPS の無い写真（位置情報オフ、スクリーンショット等）は静かに除外したい
- 写真選びを許可なしに始めるには、ファイル権限ではなくシステムの写真ピッカーを使うほうが安全
- 位置情報は個人情報そのものなので、端末の外へ出さない設計が必要

この記事では、純粋関数に切り出した DMS パーサーとタイムライン並び替え（ユニットテスト付き）に、端末写真の Exif 読み込み、カラーサムネイル風マーカー、写真詳細カード、撮影順の移動線を載せたフォトマップ画面 `PhotoMapScreen.kt` を作ります。

<!-- スクリーンショット: 代表カットは screenshots/demo-photo-map.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![フォトマップ初期表示（東京駅・浅草・お台場・渋谷のサムネイルと移動線・エミュレータ撮影）](screenshots/demo-photo-map.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

> 📷 未撮影（実機撮影待ち）: 写真カード吹き出し（サムネイル・撮影日時・十進座標とDMS併記） （予定ファイル: `screenshots/issue-24-photo-map-card.png`）

> 📷 未撮影（実機撮影待ち）: 端末の写真を選んで読み込んだ状態 （予定ファイル: `screenshots/issue-24-photo-map-device-photos.png`）

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/PhotoMapScreen.kt`
純粋ロジック: `app/src/main/java/com/example/mapconductorprc/demos/PhotoMapLogic.kt`
ユニットテスト: `app/src/test/java/com/example/mapconductorprc/demos/PhotoMapLogicTest.kt`

:::note info
このドラフトの時点で、`:app:testDebugUnitTest`（新規ロジックのテストを含む全テスト）と `:app:assembleDebug` は成功しています。ただし実機・エミュレータでの写真ピッカー操作やスクリーンショットは未取得です。本文中の「コードから確認できたこと」と「実機で確かめること」は分けて書いています。
:::

# できあがったもの

| 機能 | 実装 |
|---|---|
| サンプル写真の初期表示 | 東京駅・浅草・お台場・渋谷の4枚を Exif 形式の DMS 文字列から復元して表示（エミュレータでも即確認できる） |
| サムネイル風マーカー | 160px の `Bitmap` を生成し `ImageIcon` で表示。実写真は中央切り取り、サンプルは色＋太陽＋丘＋番号の疑似サムネイル |
| 写真詳細カード | マーカータップで `InfoBubble` カード表示。サムネイル、撮影日時、十進座標＋元の DMS、メモ、前／次ボタン |
| タイムライン移動線 | 撮影日時順に並べた `Polyline` を ON/OFF 切替。総移動距離も表示（サンプル約21.7km） |
| 端末写真の読み込み | `ActivityResultContracts.GetMultipleContents` の写真ピッカーで選択した写真から Exif GPS を読み、GPS 無しは除外して件数を通知 |
| プロバイダ切替 | MapLibre ↔ Open Mobile Maps。切替時にカメラ位置を引き継ぎ |

この画面は `CatalogScreen` に登録済みです（デモ ID: `photo-map`）。カタログ一覧から開けます。

## サンプル写真

定義順はあえてタイムライン順にしていません。画面では撮影日時で並べ替えるため、東京駅（09:12）→ 浅草（11:05）→ お台場（14:30）→ 渋谷（18:20）の順になります。

| 写真 | 緯度の Exif 文字列 | 経度の Exif 文字列 | 十進座標 |
|---|---|---|---|
| 東京駅 | `35/1,40/1,5232/100` N | `139/1,46/1,156/100` E | 35.68120, 139.76710 |
| 浅草 | `35/1,42/1,5328/100` N | `139/1,47/1,4812/100` E | 35.71480, 139.79670 |
| お台場 | `35/1,37/1,4692/100` N | `139/1,46/1,2892/100` E | 35.62970, 139.77470 |
| 渋谷 | `35/1,39/1,342/10` N | `139/1,42/1,18/10` E | 35.65950, 139.70050 |

# Exif GPS の中身

Exif の GPS 関連タグは次の4つが中心です。

| タグ | 意味 | 例（東京駅） |
|---|---|---|
| `TAG_GPS_LATITUDE` | 緯度（DMS の有理数3つの並び） | `35/1,40/1,5232/100` |
| `TAG_GPS_LATITUDE_REF` | 緯度の hemisphere | `N`（南緯は `S`） |
| `TAG_GPS_LONGITUDE` | 経度（DMS の有理数3つの並び） | `139/1,46/1,156/100` |
| `TAG_GPS_LONGITUDE_REF` | 経度の hemisphere | `E`（西経は `W`） |

撮影日時は `TAG_DATETIME_ORIGINAL`（なければ `TAG_DATETIME`）の `yyyy:MM:dd HH:mm:ss` 形式、カメラ名は `TAG_MODEL` に入っています。

# DMS → 十進度の変換

変換式は単純です。

```text
十進度 = 度 + 分/60 + 秒/3600   （S / W の場合は負の値にする）
東京駅の緯度 = 35 + 40/60 + 52.32/3600 = 35.6812
```

ただし「式」より「入力の揺れと検証」が難所です。`PhotoMapLogic.kt` では次の形を受け付けます。

- `35/1,40/1,5232/100`（カンマ区切りの有理数。`ExifInterface` の典型形）
- `35/1 42/1 5328/100`（空白区切り）
- `35,40,52.32`（小数3要素）
- `35°40′52.32″N`（記号付き。表示用の `formatDms` が出す形）
- `35.6812`（1要素だけなら十進度として扱う）

有理数は要素ごとに `numerator/denominator` を割ります（分母0は不正）。そのうえで検証します。

- 分・秒は 0 以上 60 未満
- 度は緯度なら 0〜90、経度なら 0〜180（端点ちょうどで分・秒が付く場合も上限超過として弾く）
- 参照文字は緯度が `N/S`、経度が `E/W` のみ（取り違えを弾く）
- NaN・空文字・要素数不正は `null`

```kotlin:PhotoMapLogic.kt
internal fun dmsToDecimalDegrees(
    degrees: Double,
    minutes: Double,
    seconds: Double,
    reference: String,
): Double? {
    val ref = reference.trim().uppercase(Locale.US)
    if (ref.length != 1 || ref[0] !in "NSEW") return null
    if (!degrees.isFinite() || !minutes.isFinite() || !seconds.isFinite()) return null
    if (degrees < 0.0 || minutes < 0.0 || seconds < 0.0) return null
    if (minutes >= 60.0 || seconds >= 60.0) return null
    val maxDegrees = if (ref == "N" || ref == "S") 90.0 else 180.0
    if (degrees > maxDegrees) return null
    if (degrees == maxDegrees && (minutes > 0.0 || seconds > 0.0)) return null
    val decimal = degrees + minutes / 60.0 + seconds / 3600.0
    if (decimal > maxDegrees) return null
    return if (ref == "S" || ref == "W") -decimal else decimal
}
```

文字列側は正規化してから要素に分解し、同じ検証を通します。失敗したら黙って 0 になるのではなく `null` を返し、呼び出し側が「GPS無し写真」として除外できるようにしています。

## 逆変換（十進 → DMS 表示）と繰り上がり

写真カードには元の Exif 文字列に加えて、読みやすい DMS 表示も併記します。秒を小数2桁に丸める際に `59.999…` が `60` になりうるため、分→度の繰り上がりを伝播させます（`formatDms(35.9999999)` は `36°0′0″N` になります）。この丸めと繰り上がりもテストに入れています。

# 端末写真の読み込み（ExifInterface）

写真の選択には権限不要のシステムピッカー `GetMultipleContents` を使います。ユーザーが選んだ写真だけについて一時的な読み取り権限が得られる形です。

```kotlin:PhotoMapScreen.kt
val photoPickerLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.GetMultipleContents(),
) { uris: List<Uri> ->
    // Uri ごとに Exif を開き、GPS が取れたものだけを PhotoSpot 化する
    val exif = context.contentResolver.openInputStream(uri)?.use { ExifInterface(it) }
    val spot = if (exif != null) readPhotoSpotFromExif(exif, id) else null
}
```

`readPhotoSpotFromExif` は GPS 4タグを読み、純粋ロジックの `geoPointFromExifGps` に渡します。あわせて撮影日時（`TAG_DATETIME_ORIGINAL` 優先）、画像説明、カメラモデルも取り、写真カードに表示します。

サムネイル用に実画像も読みますが、原寸のままデコードするとメモリを圧迫するため、`BitmapFactory` の bounds 取得でサンプルサイズを決めてから約320px以上を目安に縮小してデコードします。

## この画面での扱い

- GPS が取れない写真は表示せず、「GPSなし N件を除外」と件数を通知します
- 撮影日時が無い写真は epoch 0 として保持し、カードでは「撮影日時不明」と表示します（並び替えでは先頭に来ます）
- 読み込んだ端末写真はサンプルを置き換えて表示し、「サンプルに戻す」で初期状態へ戻せます

座標文字列は保持しますが、アップロード等は行いません。読み込みも表示も端末内だけで完結します。

# サムネイル風マーカー

マーカーは各写真の疑似サムネイル（または実写真の切り取り）を `Bitmap` 化し、`BitmapDrawable` 経由で `ImageIcon` に渡します。

```kotlin:PhotoMapScreen.kt
val thumbnail = createPhotoThumbnailBitmap(
    photo = photo,
    timelineNumber = index + 1,
    sourceBitmap = deviceThumbnails[photo.id],
)
val drawable = BitmapDrawable(context.resources, thumbnail)
icon = ImageIcon(
    drawable,
    iconSize = 54.dp,
    anchor = Offset(0.5f, 1.0f),      // 写真の下端中央が座標に一致する
    infoAnchor = Offset(0.5f, 0f),
)
```

サンプル写真の疑似サムネイルは「写真ごとの色で塗り、太陽と丘のシルエットを描き、タイムライン番号を左下に入れる」素朴な生成です。色は写真ごとに違うため、地図上でも判別できます。

実写真がある場合は中央を正方形に切り取って敷きます。引き伸ばさずに切り取ることで、元の比率を崩さずにサムネイルとして使えます。

# タイムライン並び替えと移動線

写真の並びは定義順や選択順ではなく、撮影日時で決まります。

```kotlin:PhotoMapLogic.kt
internal fun sortPhotosByCapturedAt(photos: List<PhotoSpot>): List<PhotoSpot> =
    photos.sortedWith(compareBy<PhotoSpot>({ it.capturedAtEpochMillis }, { it.id }))

internal fun timelinePoints(photos: List<PhotoSpot>): List<GeoPoint> =
    sortPhotosByCapturedAt(photos).map { it.position }
```

- 同刻の場合は `id` 順で安定化します
- 移動線は `timelinePoints` をそのまま `PolylineState` の `points` に渡します（測地線 ON）
- 総移動距離は、既存の距離計測ロジック（ハバーサイン）の再利用です。サンプルでは東京駅→浅草→お台場→渋谷で約21.7kmになります
- 線の ON/OFF は状態で切り替え、OFF のときは `Polyline` を合成しません

写真カードの「前へ」「次へ」は、タイムライン順の隣接写真へ循環移動します（端から先頭へ戻る）。

# 写真カード（InfoBubble）

マーカータップで写真カード風の `InfoBubble` を表示します。

- 上部にサムネイル画像（番号バッジ＋出典「サンプル／端末の写真」付き）
- タイトル、地名、撮影日時、メモ
- 十進座標と、元の Exif DMS 文字列の併記
- カメラモデル（端末写真のみ）
- 「前へ／次へ／ここへ移動／閉じる」ボタン

同じマーカーの再タップでは閉じ、別のマーカーでは切り替わります。地図タップでも閉じます。下部の番号チップをタップすると選択と同時にカメラも移動します。

# プライバシー注意点（重要）

位置情報入りの写真は、そのまま共有すると「どこにいついたか」が丸ごと伝わります。フォトマップを自作・公開する場合は次を守ってください。

- **共有前に Exif の位置情報を落とす。** 写真ファイルをそのまま投稿・送信すると、GPS 座標がそのまま残ります。SNS の多くは表示前に除去しますが、素のファイル共有では残る前提で扱ってください
- **スクリーンショットにも注意。** 本記事のサンプル座標は公共の場所ですが、実写真の座標や自宅・職場が写るカードはモザイク等で伏せてください
- **権限は最小に。** 本画面はファイル権限ではなく写真ピッカーで「選んだ写真だけ」を読む形にしています。全写真への常時アクセスを前提にしない設計が安全です
- **送信しない。** 読み込んだ座標は端末内の表示にだけ使い、外部APIや自前サーバーへ送らない前提で作っています。解析用途で送る場合は、同意と目的を明示してください
- **撮影日時にも注意。** Exif の日時はタイムゾーンを持たない壁時計情報です。時差をまたぐ旅行写真を「厳密な時刻順」に並べる用途には向きません（時系列の目安として扱ってください）

# プロバイダ切替とカメラ引き継ぎ

MapLibre ↔ Open Mobile Maps の切替は既存デモと同じパターンです。切り替え先へ現在のカメラ位置を引き継ぎ、マーカー・移動線・選択中のカードはそのまま再描画されます。

# ユニットテスト

Compose / Android API に依存しない部分を `PhotoMapLogic.kt` に寄せ、JVM テストで検証しています。

- DMS → 十進変換（N/E 正、S/W 負、0）
- 不正値の拒否（分・秒 60 以上、負値、NaN、度数超過、参照不正）
- Exif 文字列のパース（有理数カンマ区切り、空白区切り、小数、記号付き、1要素の十進度）
- 緯度に `E`、経度に `N` を渡す取り違えの拒否、分母0・要素数不足・空文字の拒否
- 十進 → DMS の整形と往復、秒の繰り上がり（`59.999…` → 次の分・度）
- `geoPointFromExifGps` の結合
- タイムライン並び替え（撮影日時順、同刻は id 順、入力順に依存しない）
- サンプル4枚の座標・DMS 往復・撮影時刻の存在
- タイムライン総距離（サンプルで 15km〜40km の範囲、空・1枚は 0）
- 写真のバウンディングボックス
- 選択トグルと前／次（循環、対象なし）
- Exif 日時のパースと整形（不正値・空は null）

ピッカー経由の `ExifInterface` 読み取り自体は Android API 依存のため単体テストの対象外です。パースの核（文字列→座標、検証、並び替え）は純粋関数側で担保しています。

# 実機で確かめること

| 項目 | 端末 / OS | 結果 | メモ |
|---|---|---|---|
| サンプル4枚の初期表示と移動線 |  |  |  |
| カード表示・前／次・ここへ移動 |  |  |  |
| 移動線 ON/OFF |  |  |  |
| 写真ピッカーで GPS 付き写真を選ぶ |  |  |  |
| GPS 無し写真を選んだときの除外通知 |  |  |  |
| 撮影日時なし写真の「不明」表示と並び |  |  |  |
| MapLibre ↔ Open Mobile Maps 切替 |  |  | Open Mobile Maps は OpenGL ES 3.2 対応実機が必要 |
| 南半球・西経の写真（旅行写真） |  |  | S/W が負になること |

# まとめ

- Exif GPS は「有理数3要素（度・分・秒）＋ hemisphere 参照」が基本形。十進度への変換式は単純でも、文字列の揺れ（区切り・有理数・記号）と検証で `null` を返す設計が肝
- 写真ピッカー（`GetMultipleContents`）で選んだ写真だけを読むと、権限なしに端末写真を取り込める
- サムネイルは 160px の `Bitmap` を生成して `ImageIcon` に渡す形が扱いやすい。実写真は中央切り取り、サンプルは色＋番号の疑似サムネイルで代用できる
- タイムラインは「撮影日時でソートした座標列」を `Polyline` に流すだけ。ON/OFF と総距離表示を付けると移動の流れが掴める
- 位置情報は個人情報。表示は端末内に閉じ、共有前に Exif を落とす前提を明示する

# 参考

- MapConductor: https://github.com/mapconductor
- Android `ExifInterface`: https://developer.android.com/reference/android/media/ExifInterface
- Exif GPS タグ（TAG_GPS_LATITUDE 等）: https://developer.android.com/reference/android/media/ExifInterface#TAG_GPS_LATITUDE
- 写真ピッカー `ActivityResultContracts.GetMultipleContents`: https://developer.android.com/training/permissions/requesting#all-files
