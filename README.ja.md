# PeriScan

[English](README.md)

PeriScanは、World Eaterやtrencherを動かす前に取り除くべきブロックをハイライトするFabric modです。露天掘りの範囲を指定すると、邪魔になるブロックが壁越しに見えるようになります。

## できること

- trencherやWorld Eaterの動作を妨げるブロックをハイライトします。
- トレンチ、その周り、露天掘りの内側のそれぞれで、ハイライトするブロックと色を設定できます。
- 範囲に名前を付けて、プロファイルとしてワールドごとに保存できます。
- Litematicaを使って、よく使う設計図をまとめて配置できます。
- サーバーにも入れると、ワールドイーターの水で黒曜石になる溶岩をハイライトできます。
- サーバー用の別のmod、PeriWatchを入れると、誰もいなくても範囲を監視し、TNTが止まったときや黒曜石ができたときに知らせられます。
- サーバーに入れると、`/peri add`したプロファイルをサーバーにも保存し、ほかのプレイヤーが`/peri download`で取り込めます。
- サーバーで、選んだプロファイルの範囲を全員のためにスキャンし続けることもできます。起動時から誰も見ていなくても続け、黒曜石予測も求めます。

使い方の詳細は[使い方ガイド](docs/usage.ja.md)にあります。

## 導入

### 必要なもの

- Minecraft 1.21.9〜26.3（詳しくは下の対応表。それより古いバージョンにはPeriScan 2.2.0があります）
- [Fabric Loader](https://fabricmc.net/use/) 0.19.3以降
- [Fabric API](https://modrinth.com/mod/fabric-api)
- [YetAnotherConfigLib (YACL)](https://modrinth.com/mod/yacl)（Minecraftのバージョンに合うもの）
- 任意: [Litematica](https://modrinth.com/mod/litematica)（設計図をまとめて配置するときに必要）
- 任意: [Mod Menu](https://modrinth.com/mod/modmenu)

YACLが必要なのは、設定画面を開くときだけです。入っていなければ、PeriScanは初期設定のまま動きます。

### クライアントへの導入

PeriScanは、クライアントに入れるだけで使えます。Minecraftのバージョンに合うPeriScanのjarを、Fabric APIとYACLと一緒に`mods`フォルダへ入れてください。jarの選び方は下の対応表にあります。

### サーバーにも導入する

PeriScanはサーバーにも入れられます。サーバーに入っている場合、範囲をスキャンするのはサーバーです。

サーバーは、プレイヤーがどこにいても範囲全体をスキャンします。どのプレイヤーも読み込んでいないチャンクも対象です。範囲内のブロックの変化も、遠く離れた場所のものまでハイライトに反映されます。まだ生成されていないチャンクはスキャンせず、その数をチャットで知らせます。

サーバーに入れるのはPeriScanとFabric APIの2つです。サーバーにYACLは要りません。シングルプレイでは、ゲーム内部のサーバーにもPeriScanが入ります。そのため、何もしなくてもこの動き方になります。

### 対応表

Minecraftのバージョンごとに使うjarは次のとおりです。

| Minecraft | jar |
|---|---|
| 26.3 | `periscan-<version>+26.3.jar` |
| 26.2 | `periscan-<version>+26.2.jar` |
| 26.1 – 26.1.2 | `periscan-<version>+26.1.2.jar` |
| 1.21.11 | `periscan-<version>+1.21.11.jar` |
| 1.21.9 – 1.21.10 | `periscan-<version>+1.21.10.jar` |

### 古いMinecraftのバージョン

Minecraft 1.20〜1.21.8（1.20.2を除く）向けの更新は終わりました。これらのバージョン向けの最後のPeriScanは2.2.0で、今も[Modrinth](https://modrinth.com/mod/periscan)と[2.2.0のリリース](https://github.com/panyaaa256/periscan/releases/tag/v2.2.0)から入手できます。2.2.0はサーバーでスキャンできないので、上の機能のうちサーバーにPeriScanが必要なものはありません。ソースは次のブランチにあります。

| Minecraft | ブランチ |
|---|---|
| 1.21.5 – 1.21.8 | [`mc/1.21.5-1.21.8`](https://github.com/panyaaa256/periscan/tree/mc/1.21.5-1.21.8) |
| 1.20.5 – 1.21.4 | [`mc/1.20.5-1.21.4`](https://github.com/panyaaa256/periscan/tree/mc/1.20.5-1.21.4) |
| 1.20 – 1.20.4 | [`mc/1.20-1.20.4`](https://github.com/panyaaa256/periscan/tree/mc/1.20-1.20.4) |

## ソースからビルドする

ビルドにはJDK 25が必要です。

```sh
git clone https://github.com/panyaaa256/periscan.git
cd periscan
./gradlew buildAndCollect
```

Windowsでは、最後のコマンドの代わりに`gradlew.bat buildAndCollect`を実行してください。

対応表にあるすべてのMinecraftのバージョン向けのjarができ、`build/libs/<バージョン>/`に入ります。

コードの構成と設計の決まりは[設計](docs/architecture.md)にあります。

## ライセンス

[MIT](LICENSE)
