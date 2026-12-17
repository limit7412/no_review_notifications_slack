# no-review-notifications-slack

  - GitHub の未レビュー PR を集計し、Slack または Discord へ通知する
  - scala3
    - Scala Native
    - scala-cli
  - aws lambda
    - provided.al2023 カスタムランタイム (zip アップロード形式)
  - serverless framework

## デプロイ

`bootstrap` (Scala Native バイナリ) をビルドして zip でアップロードする。
ビルドは scala-cli 公式イメージ (`virtuslab/scala-cli`, Debian/glibc) 内で行い、完全静的リンクする ([Dockerfile](Dockerfile))。
完全静的リンクにより、Lambda 実行環境 (provided.al2023) の glibc や libcurl のバージョンに依存しない自己完結のバイナリになるため、ビルド環境と実行環境でライブラリのバージョンを揃える必要がなくなる (#14)。
(以前は glibc/libcurl を一致させるため Amazon Linux 2023 上でビルドしていた)

libcurl は HTTPS 通信のため OpenSSL 込みで静的ビルドし、名前解決は c-ares に任せる (完全静的リンクでは glibc の getaddrinfo が使う NSS モジュールを読み込めないため)。
TLS 検証に使う CA バンドルは、実行環境である AL2023 のパス (`/etc/pki/tls/certs/ca-bundle.crt`) を参照する。

公式イメージが amd64 単一アーキテクチャのため、Lambda のアーキテクチャは x86_64 とする。
Apple Silicon などでローカルビルドする場合は QEMU エミュレーションになる。

`serverless-plugin-scripts` により、`sls deploy` / `sls package` のパッケージング直前 (`before:package:createDeploymentArtifacts`) に `bootstrap` のビルドと取り出しが自動で行われる (Docker が必要)。

```shell
# プラグインをインストール
npm install

# デプロイ (bootstrap の生成 → zip化 → アップロードまで自動)
sls deploy --stage <stage_name>
```

## 環境変数 (env.yml)

```yaml
WEBHOOK_URL: <通知用 webhook (NOTIFY_MODE に対応した Slack/Discord の webhook URL)>
ALERT_WEBHOOK_URL: <エラー通知用 webhook (NOTIFY_MODE と同じ媒体の webhook URL。未設定時はエラー通知しない)>
GITHUB_TOKEN: <github token(classic)。private リポジトリの PR も通知するには repo スコープが必要>
GITHUB_USERNAME: <github ユーザー ID>
NOTIFY_MODE: <slack | discord (未設定時は slack)>
EXCLUDE_LABELS: <通知対象から外す PR のラベル名 (カンマ区切り。未設定時は除外しない)>
INCLUDE_OWNERS: <通知対象にするリポジトリの owner (カンマ区切り。未設定時はすべての owner が対象)>
EXCLUDE_OWNERS: <通知対象から外すリポジトリの owner (カンマ区切り。未設定時は除外しない)>
ENV: <環境名>
```

レビュー依頼がある場合の通知はチャンネル全体メンション (Slack: `<!channel>` / Discord: `@everyone`) で行うため、メンション先を指定する環境変数は必要ない。

## 通知対象のリポジトリ

次の2種類のリポジトリにある open な PR を集計する。

- `GITHUB_USERNAME` 本人が所有するリポジトリ (private を含む)
- 本人が所属するチーム (親チームを含む) がアクセスできるリポジトリ

本人所有のリポジトリは `GET /user/repos?affiliation=owner` で取得する。
`GITHUB_TOKEN` に `repo` スコープが無い場合、private リポジトリは一覧に含まれず、その PR は通知されない (エラーにはならない)。

## メンションの抑制

通知は対象の PR の件数にかかわらず毎回投稿する。
チャンネル全体メンションを付けるのは、reviewer / reviewer(team) に自分 (`GITHUB_USERNAME`) 以外が作成した PR がある場合に限る (#45)。
チーム宛のレビュー依頼には自分の PR も入りうるため、作成者で判定する。

もとは対象の PR がすべて自分の作成した PR である場合に通知そのものを送らない仕様だった (#36)。
レビュー依頼が無い日は assign が自分の PR だけになり、日次の通知が届かなくなっていたため、抑制の対象をメンションだけに狭めた (#45)。

draft の PR は、まだレビューを依頼する段階にないため通知の集計から除外する (#43)。
除外は assign / reviewer / reviewer(team) のすべてに適用され、上記のメンション判定も除外後の PR で行う。

## 休日の判定

土日と国民の祝日 (振替休日、国民の休日を含む) には、レビュー依頼があってもチャンネル全体メンションを付けない。
通知そのものは休日も投稿する。

曜日と日付は日本時間で判定する。
祝日は [Holidays JP API](https://holidays-jp.github.io/) (内閣府の公開データをもとにした JSON) から取得し、今日の日付が含まれるかを調べる。
土日は曜日だけで休日と確定するため、祝日データを取得しない。

祝日データを取得できなかった日は、平日として扱って通知を続ける。
このとき祝日であってもメンションが付きうる。
失敗の内容は標準エラー出力 (CloudWatch Logs) に `[warn] holiday check failed` として残る。

## テスト

```shell
scala-cli test .
```

## ラベルによる除外

`EXCLUDE_LABELS` に指定したラベルが1つでも付いている PR は、通知の集計から除外する。
自動マージされる PR のように、人のレビューを待っていない PR を通知に載せないための設定である。

```yaml
EXCLUDE_LABELS: automerge,dependencies
```

ラベル名はカンマ区切りで複数指定でき、大文字小文字は区別しない (GitHub のラベル名と同じ扱い)。
前後の空白は無視する。
未設定または空の場合は、ラベルによる除外を行わない。

除外の適用範囲は draft と同じで、assign / reviewer / reviewer(team) のすべてに適用され、メンション判定も除外後の PR で行う。

## owner による絞り込み

`INCLUDE_OWNERS` と `EXCLUDE_OWNERS` で、通知の集計に含めるリポジトリを owner 単位で絞り込む。
owner はリポジトリを所有する Organization またはユーザーの login (`owner/repo` の `owner` の部分) である。
業務用の Organization だけを通知する関数と、それ以外を通知する関数とに分けて運用するための設定である。

```yaml
# 業務用: acme の PR だけを通知する
INCLUDE_OWNERS: acme
```

```yaml
# 個人用: acme 以外の PR を通知する
EXCLUDE_OWNERS: acme
```

- `INCLUDE_OWNERS` を指定すると、列挙した owner のリポジトリだけを対象にする。未設定または空の場合は、すべての owner が対象になる。
- `EXCLUDE_OWNERS` を指定すると、列挙した owner のリポジトリを対象から外す。
- 両方に同じ owner を書いた場合は、除外を優先する。

owner はカンマ区切りで複数指定でき、大文字小文字は区別しない (GitHub の login と同じ扱い)。
前後の空白は無視する。
個人のリポジトリも Organization と同じく、所有するユーザーの login で判定する。

絞り込みはリポジトリの段階で適用するため、対象外の owner には PR 一覧を取得する API を呼ばない。
対象外の Organization に属するチームも、リポジトリ一覧を取得する前に外す。
適用範囲は draft やラベルによる除外と同じで、assign / reviewer / reviewer(team) のすべてに適用され、メンション判定も絞り込み後の PR で行う。

## 通知対象が無い日の投稿

通知対象の PR が1件も無い日も投稿は行うが、内容を変える。
本文を「現在アサインされているレビューはありません！」にし、PR 一覧のセクション (reviewer / reviewer(team) / assign) は付けない。
空のセクションを3つ並べても読み手に伝わる情報は増えず、無いことは本文の一文で足りるためである。
1件以上ある日は、PR が無いセクションもタイトルだけを灰色で表示し、どの区分に PR が無いかを示す。

## 通知モード

`NOTIFY_MODE` で通知先を切り替える。

- `slack` (デフォルト): Slack の legacy attachment 形式で通知する
- `discord`: Discord の webhook (`content` + `embeds`) 形式で通知する

Discord モードに切り替える場合の設定:

1. `NOTIFY_MODE: discord` を設定する
2. `WEBHOOK_URL` を Discord チャンネルの webhook URL に変更する

不正な `NOTIFY_MODE` を指定した場合は、起動時にエラーで即座に失敗する。
