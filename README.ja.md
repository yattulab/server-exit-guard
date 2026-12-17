# Server Exit Guard

[English](README.md)

Minecraft 1.21.1 の NeoForge サーバー用の mod です。専用サーバーが止まったのにプロセスだけ残っているとき、JVM を終了させます。

クラッシュによっては、サーバーが止まりきらないまま残ります。終了時の保存で例外が出てサーバーのスレッドが終わっても、RCON などほかのスレッドが JVM を生かし続けます。するとコンテナは動いているように見えるので、Docker の再起動ポリシーが働きません。この mod はサーバーのスレッドを見張り、その状態になったら JVM を終了させます。これで `restart: unless-stopped`（または `always`）がサーバーを立ち上げ直せます。

## 動作

サーバーが起動したあと、バックグラウンドのスレッドが 5 秒ごとに確かめます。

| 状態 | 動作 |
|---|---|
| サーバーのスレッドが終わったのに、60 秒たっても JVM が動いている | `System.exit(1)` |
| サーバーのスレッドが生きたまま、停止処理が 300 秒続いている（停止中に固まった） | `System.exit(1)` |

`System.exit` そのものがシャットダウンフックで止まった場合は、30 秒後に JVM を強制終了します。通常の停止はどちらの制限よりずっと早く終わるので、影響はありません。停止の制限はコンテナの停止待ち時間（`stop_grace_period`）より長くしておいてください。そうすれば `docker stop` を途中で打ち切ることはありません。

サーバーが起動する前の失敗（たとえば mod の読み込みに失敗したとき）は対象外です。見張りを始めるのはサーバーが起動してからです。

### 停止が止まった場所を調べる

停止処理が 30 秒続くと、サーバーのスレッドのスタックをログに出します。そのスレッドがロックを待っていれば、ロックを持っているスレッドのスタックも続けて出します。停止が続くあいだは 30 秒ごとに繰り返し、1 回目にはすべてのスレッドのスタックを `logs/serverexitguard-threads-<日時>.txt` にも書き出します。JVM の中で取るので、`jstack` もシグナルも要りません。サーバーのスレッドが終わったのに JVM が動き続けるときは、終了する前に、JVM を動かし続けているデーモンでないスレッドの名前をログに出します。

## 導入

[Releases](https://github.com/yattulab/server-exit-guard/releases) の `serverexitguard-neoforge-1.21.1-<version>.jar` をサーバーの `mods/` フォルダに入れます。専用サーバーでだけ動くので、クライアントには要りません。コンテナが終了したら再起動するようにしておいてください。Docker Compose なら次のとおりです。

```yaml
services:
  minecraft:
    image: itzg/minecraft-server
    restart: unless-stopped
```

JVM を終了させるとき、この mod は理由をログと標準エラー出力に書いてから、終了コード 1 で終わります。

## 設定

JVM のシステムプロパティで設定します（itzg/minecraft-server のイメージなら `JVM_DD_OPTS` に書きます）。

| プロパティ | 既定値 | 意味 |
|---|---|---|
| `serverexitguard.deadGraceSeconds` | 60 | サーバーのスレッドが終わったあと、JVM が動いたままでいてよい秒数 |
| `serverexitguard.stopGraceSeconds` | 300 | サーバーのスレッドが生きたまま、停止処理にかかってよい秒数 |
| `serverexitguard.dumpAfterSeconds` | 30 | 停止処理が何秒続いたらスレッドの状態を記録するか（0 で無効） |
| `serverexitguard.dumpEverySeconds` | 30 | 停止処理が続くあいだ、サーバーのスレッドを何秒ごとに記録し直すか |
| `serverexitguard.selfTest` | false | テスト用：起動 30 秒後にサーバーをクラッシュさせ、JVM を生かしたままにする |
| `serverexitguard.selfTestMode` | `throw` | テスト用：`throw` は終了時の保存で例外を出し、`hang` は保存中にサーバーのスレッドを止める |

本番のサーバーでセルフテストを有効にしないでください。

## ビルド

JDK 21 を用意して `./gradlew build` を実行すると、`build/libs/` に jar ができます。GitHub Actions は push のたびにビルドし、jar をアップロードします。

## ライセンス

[Apache License 2.0](LICENSE) です。Gradle のビルドファイルは NeoForge の mod のテンプレートを元にしていて、そのテンプレートは MIT ライセンスです（[TEMPLATE_LICENSE.txt](TEMPLATE_LICENSE.txt)）。
