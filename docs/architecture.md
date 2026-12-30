# 設計

PeriScan のコードを変更する人向けに、どのクラスが何に責任を持つかをまとめたものです。使い方は[使い方ガイド](usage.ja.md)を見てください。

図は Mermaid で書いた UML で、GitHub ではそのまま表示されます。説明に必要なクラスとメンバーだけを載せています。

## 全体の決まり

- **どちらで動くか**: `src/main` はサーバーとクライアントの両方、`src/client` はクライアントだけで動きます。
- **誰がスキャンするか**: サーバーに PeriScan があればサーバーが、なければクライアントが、読み込んだチャンクをスキャンします。ブロックの判定は、どちらも同じ `scan.ZoneScanner` を使います。
- **依存の向き**: パッケージは、自分より下の層だけを使います。上の層の出来事を知る必要があるときは、下の層にリスナーのインターフェースを置き、上の層が登録します。

## パッケージの層

矢印は「使う」です。間の層を飛ばす依存は省いています。

```mermaid
flowchart TB
    subgraph L8["8 組み立て・割り込み"]
        direction TB
        entrypoint
        smixin["server.mixin"]
    end
    subgraph L7["7 入口"]
        direction TB
        command["command ◇"]
        modmenu["integration.modmenu ◇"]
        server
        api
    end
    subgraph L6["6 表示・保存と同期"]
        direction TB
        render["render ◇"]
        screen["screen ◇"]
        mixin["mixin ◇"]
        sprofile["server.profile"]
    end
    subgraph L5["5 スキャン・設計図・サーバー設定"]
        direction TB
        scan["scan（共通 + ◇）"]
        schematic["schematic ◇"]
        sconfig["server.config"]
    end
    subgraph L4["4 通信・設定・外部 Mod"]
        direction TB
        network["network（共通 + ◇）"]
        config["config ◇"]
        iris["integration.iris ◇"]
        litematica["integration.litematica ◇"]
    end
    subgraph L3["3 範囲と条件"]
        direction TB
        zone
    end
    subgraph L2["2 計算・保存形式"]
        direction TB
        obsidian
        persist["persist（共通 + ◇）"]
    end
    subgraph L1["1 土台"]
        direction TB
        root["（ルート）"]
        compat["compat（共通 + ◇）"]
    end
    L8 --> L7 --> L6 --> L5 --> L4 --> L3 --> L2 --> L1
```

◇ はクライアントだけのパッケージです。同じ層のパッケージどうしも依存しません。この決まりは `PackageLayersTest` が確かめるので、パッケージを増やすときは、この図とテストの両方に加えてください。

| パッケージ | 責任 |
|---|---|
| ルート | Mod の ID、ロガー、対応するディメンション |
| `compat` | Minecraft のバージョン差の吸収 |
| `obsidian` | 黒曜石化予測の計算 |
| `persist` | プロファイルと保存形式、安全なファイル書き込み。クライアント側はワールドごとのプロファイルの保存 |
| `zone` | 範囲の形（`ZoneLayout`）、ブロックの条件（`ZoneMatcher`）、スキャンの設定（`ScanSettings`） |
| `network` | ペイロードの形式。クライアント側は、サーバーの対応状況とサーバープロファイルの取得 |
| `config` | クライアントの設定の値と保存 |
| `scan` | チャンクのブロックからハイライトを求める処理。クライアント側はスキャンの進行も持つ |
| `schematic` | 設計図プロファイルと配置の計画 |
| `server.config` | サーバー設定の読み込みと検証 |
| `server.profile` | サーバープロファイルの保存とクライアントへの同期 |
| `server` | サーバーでのスキャンの進行 |
| `api` | アドオンに公開する入口。ここと `persist.PeriProfile` の公開メンバーは互換性を保つ |
| `render` / `screen` / `command` | 描画／設定画面／コマンドとキー |
| `mixin` / `server.mixin` | Minecraft の処理への割り込み。中身は持たず、`scan` や `server` へ渡すだけ |
| `entrypoint` | 初期化の順番を決めて、部品をつなぐ |

## クライアントのスキャン

```mermaid
classDiagram
    direction LR
    class ScanManager {
        <<Facade>>
        +activate(dimension, a, b) List~Component~
        +rescan() List~Component~
        +deactivate()
        +results() ScanResults
    }
    class ClientScan {
        <<abstract>>
        ~start()
        ~canChangeTo(settings) boolean
        ~change(scanner)
        ~tick(level)
        ~stop()
    }
    class LocalScan {
        -changedBlocks
    }
    class RemoteScan {
        -scanId
        -resultZones
        ~takes(scanId) boolean
        ~onChunkResults(payload)
        ~onScanChanged(payload)
    }
    class ScanResults {
        +zone(zone) ChunkIndexedPositions
        +fallingAlongX() ChunkIndexedPositions
        +obsidianRisk() ChunkIndexedPositions
        +pendingChunks() LongOpenHashSet
    }
    class ScanRegion {
        <<Value Object>>
    }
    class ZoneScanner
    class ScanNotices
    class ScanControl
    class PeriCommand
    class PeriKeybinds
    class PeriScanConfigScreen
    class HighlightRenderer

    PeriCommand ..> ScanControl
    PeriKeybinds ..> ScanControl
    ScanControl ..> ScanManager
    PeriScanConfigScreen ..> ScanManager : rescan
    HighlightRenderer ..> ScanManager
    HighlightRenderer ..> ScanResults : 読む
    ScanManager *-- ScanResults
    ScanManager o-- "0..1" ClientScan
    ScanManager ..> ScanNotices
    ClientScan <|-- LocalScan
    ClientScan <|-- RemoteScan
    ClientScan --> ScanResults : 書く
    ClientScan --> ZoneScanner
    ClientScan --> ScanRegion
    RemoteScan ..> ScanNotices
```

- `ScanManager` は、スキャンの開始と終了、方式の選択、ゲームのイベントとペイロードの受け渡しだけをします。
- `LocalScan` と `RemoteScan` は、結果を集める方式の違いです。方式を増やすときは `ClientScan` を継承し、`ScanManager.start` で選びます。
- `ScanResults` は、誰がスキャンしたかを知りません。描画はこれだけを見ます。

### 状態

```mermaid
stateDiagram-v2
    [*] --> 停止中
    停止中 --> 手元でスキャン : activate（サーバーに PeriScan なし）
    停止中 --> サーバーでスキャン : activate（あり）
    手元でスキャン --> 手元でスキャン : rescan（最初から）
    state サーバーでスキャン {
        [*] --> 受信中
        受信中 --> 変更の返事待ち : rescan（イーター範囲と予測だけの変更）
        変更の返事待ち --> 受信中 : ScanChanged（kept ならトレンチの結果を残す）
    }
    サーバーでスキャン --> サーバーでスキャン : rescan（それ以外の変更は最初から）
    手元でスキャン --> 停止中 : deactivate・切断
    サーバーでスキャン --> 停止中 : deactivate・切断・ScanRefused
```

返事を待つ間は、変更前のスキャンの結果を受け取り続けます。どの結果を受け取るかは `RemoteScan` が番号（`scanId`）で判断します。

### 描画

| クラス | 責任 |
|---|---|
| `HighlightRenderer` | 何をどの色で描くか（視界の外は省く）、メッシュをいつ、1フレームにどれだけ更新するか |
| `HighlightMeshes` / `HighlightGeometry` | チャンクごとのメッシュの保持／形の計算 |
| `HighlightShapes` | 頂点の出力 |
| `HighlightRenderTypes` | 描画パイプライン（バージョン差が大きい部分） |

### コマンド

`PeriCommand` はコマンドの形だけを持ちます。処理は `ProfileCommands`、`SchematicCommands`、`ScanControl` に、共通の事前確認は `CommandChecks` に、入力補完は `Suggestions` にあります。`ScanControl` はコマンドとキーの両方から使います。

## サーバーのスキャン

```mermaid
classDiagram
    direction LR
    class ServerScanManager {
        <<Mediator>>
        +init()
        +onBlockChanged(level, pos)$
        +keepsServerAwake()$ boolean
    }
    class ScanScheduler {
        ~run(server, first, background)
    }
    class ScanWork {
        <<interface>>
        done() boolean
        scanSome(server, deadline) int
    }
    class SharedScanListener {
        <<interface Observer>>
        sharedChunkDone(chunkKey)
        sharedRiskChanged(chunkKey)
        sharedScanRetired(server, profile)
    }
    class SharedScans {
        ~reconcile(server)
        ~find(area) SharedScan
    }
    class SharedScan {
        ~attach(listener)
        ~detach(listener)
        ~state(chunkKey) ChunkState
    }
    class ServerScanSession {
        ~canChangeTo(request, shared) boolean
        ~change(request)
    }
    class ScanResultSender {
        ~addChunk(...)
        ~flushChunks(player)
        ~tickFull() boolean
    }
    class ScanArea {
        <<Value Object>>
    }
    class ChunkQueue
    class ChunkReader
    class ObsidianRiskWork
    class FallingRunWork

    ServerScanManager o-- "*" ServerScanSession : プレイヤーごとに1つ
    ServerScanManager ..> SharedScans
    ServerScanManager *-- ScanScheduler
    ScanScheduler ..> ScanWork
    ScanWork <|.. ServerScanSession
    ScanWork <|.. SharedScan
    SharedScanListener <|.. ServerScanSession
    SharedScan o-- "*" SharedScanListener : 知らせる
    SharedScans o-- "*" SharedScan
    SharedScan --> ScanArea
    ServerScanSession --> "0..1" SharedScan : 結果を読む
    ServerScanSession *-- ScanResultSender
    ServerScanSession *-- FallingRunWork
    ServerScanSession *-- ChunkQueue
    ServerScanSession *-- ChunkReader
    ServerScanSession *-- "0..1" ObsidianRiskWork
    SharedScan *-- ChunkQueue
    SharedScan *-- ChunkReader
    SharedScan *-- ObsidianRiskWork
```

| クラス | 責任 |
|---|---|
| `ServerScanManager` | サーバーのイベントとペイロードを、プレイヤーのスキャンと共有スキャンへ渡す。1 tick の中の順番を決める |
| `ScanScheduler` | 1 tick に使える時間を決めて、`ScanWork` に分ける |
| `ServerScanSession` | 1人のプレイヤーのスキャン。どのチャンクを、いつ、どの結果で送るか |
| `ScanResultSender` | 送る量の制限と、ペイロードへの分割 |
| `SharedScans` | サーバー設定とプロファイルに合わせて共有スキャンを作り、終わらせる |
| `SharedScan` | サーバープロファイル1つ分のイーター範囲と予測の結果 |
| `ChunkQueue` / `ChunkReader` | 次にスキャンするチャンクの順番／チャンクの読み込み |
| `ObsidianRiskWork` / `FallingRunWork` | 黒曜石化予測／落下ブロックの列の計算の進行 |
| `ScanMessages` | プレイヤーに送る文章 |

共有スキャンは、結果を使うプレイヤーのスキャンを `SharedScanListener` としてしか知りません。

### スキャンの流れ

サーバーに PeriScan があり、範囲が共有スキャンと一致するときの流れです。一致しないときは、`SharedScan` の部分がなくなり、イーター範囲もセッションが自分でスキャンします。

```mermaid
sequenceDiagram
    actor P as プレイヤー
    participant C as ScanManager
    participant R as RemoteScan
    participant M as ServerScanManager
    participant S as ServerScanSession
    participant H as SharedScan
    P->>C: /peri scan start
    C->>R: start()
    R->>M: ScanStartPayload
    M->>S: 作成
    M->>H: attach(session)
    loop 毎 tick（ScanScheduler が時間を分ける）
        M->>H: scanSome(deadline)
        H-->>S: sharedChunkDone(chunk)
        M->>S: scanSome(deadline)
        S->>H: found(chunk)
        S->>R: ChunkResultsPayload（ScanResultSender がまとめる）
        R->>R: ScanResults に書く
    end
    S->>R: ScanFinishedPayload
    R->>P: かかった時間を表示
    P->>C: /peri scan clear
    C->>R: stop()
    R->>M: ScanStopPayload
    M->>S: close()
    S->>H: detach(session)
```

## 使っているデザインパターン

| パターン | 場所 | 理由 |
|---|---|---|
| Facade | `ScanManager`、`api.PeriScanServer` | 使う側に、中の分担を見せない |
| Strategy | `ClientScan` と `LocalScan`／`RemoteScan` | 「サーバーがスキャンするか」の分岐を、選ぶ1か所にまとめる |
| Strategy | `ScanWork` | 時間の配分を、スキャンの種類と切り離す |
| Observer | `SharedScanListener`、`ServerProfileStore.Listener` | 下の側が、知らせる相手を知らずに済む |
| Mediator | `ServerScanManager` | セッションと共有スキャンの順番を1か所で決める |
| Adapter | `PeriScanServer.addProfileListener`、`compat`、`integration` | 公開 API、Minecraft のバージョン、外部 Mod の違いを境界で止める |
| Value Object | `ScanArea`、`ScanRegion`、`ScanSettings`、`PeriProfile` | 範囲や設定を値として比べる |
| Composition Root | `entrypoint` | 初期化の順番を1か所で決める |

## 変更するときの置き場所

- **コマンドを増やす**: 形は `PeriCommand`、処理は対象ごとの `…Commands` に置きます。
- **ペイロードを増やす**: 形式は `network` に置き、`PeriPayloads` に登録します。スキャンのものを受け取る処理は、クライアントなら `RemoteScan`（登録は `ScanManager.init`）、サーバーなら `ServerScanManager` に置きます。
- **チャットや画面上の文章を増やす**: スキャンの進行に関するものは、`ScanNotices`（クライアント）か `ScanMessages`（サーバー）に置きます。
- **Minecraft のバージョン差が出た**: 複数の場所で使うものは `compat` に、1か所だけのものはその場の `//? if` に書きます。
