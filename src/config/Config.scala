package config

// アプリ全体で参照する環境変数を1箇所に集約する。
// 各所に散在していた sys.env(...) の文字列キー直書きを排除し、
// 型付きのフィールドアクセスに統一する。
case class Config(
    githubToken: String,
    githubUsername: String,
    webhookUrl: String,
    // エラー通知用の webhook。未設定または空なら None で、エラー通知を行わない。
    alertWebhookUrl: Option[String],
    // 通知先モード("slack" / "discord")。未設定時は後方互換で "slack"。
    notifyMode: String,
    // 通知対象から外す PR のラベル名(小文字に正規化済み)。未設定時は空で、何も除外しない。
    excludeLabels: Set[String],
    // 通知対象のリポジトリを owner で絞り込む条件(INCLUDE_OWNERS / EXCLUDE_OWNERS)。
    // どちらも未設定なら、すべての owner を対象にする。
    ownerFilter: OwnerFilter,
    env: String
)

object Config {
  // サポートする通知モード。
  // instance の初期化(load -> loadNotifyMode)から参照するため、必ず instance より
  // 前に宣言する。object のフィールドは宣言順に初期化されるため、後ろに置くと
  // instance 初期化時に validModes が null となり NPE になる。
  private val validModes = Set("slack", "discord")

  // 起動時に1度だけ読み込む。必須環境変数が欠落していれば例外で即座に失敗する。
  // lazy val ではなく val とし、コールドスタートの初期化フェーズで欠落を早期検知する。
  val instance: Config = load()

  private def load(): Config =
    Config(
      githubToken = require("GITHUB_TOKEN"),
      githubUsername = require("GITHUB_USERNAME"),
      webhookUrl = require("WEBHOOK_URL"),
      alertWebhookUrl =
        sys.env.get("ALERT_WEBHOOK_URL").map(_.trim).filter(_.nonEmpty),
      notifyMode = loadNotifyMode(),
      excludeLabels = parseLabels(sys.env.getOrElse("EXCLUDE_LABELS", "")),
      ownerFilter = OwnerFilter.parse(
        sys.env.getOrElse("INCLUDE_OWNERS", ""),
        sys.env.getOrElse("EXCLUDE_OWNERS", "")
      ),
      env = require("ENV")
    )

  // NOTIFY_MODE は未設定時 "slack"(後方互換)。不正値は起動時に即エラーとする。
  // 前後の空白や大文字小文字の揺れ(例: "Slack ")は正規化して設定ミスを吸収する。
  private def loadNotifyMode(): String = {
    val mode =
      sys.env.get("NOTIFY_MODE").map(s => asciiLower(s.trim)).getOrElse("slack")
    if (!validModes.contains(mode)) {
      throw new RuntimeException(
        s"invalid NOTIFY_MODE: ${mode} (must be one of ${validModes.mkString(", ")})"
      )
    }
    mode
  }

  // カンマ区切りのラベル名を集合にする。
  // GitHub のラベル名は大文字小文字を区別しないため、比較用に小文字へ揃える。
  // Pull 側の判定と同じ正規化(Normalize)を共有する。
  def parseLabels(raw: String): Set[String] = Normalize.parseList(raw)

  // Locale 非依存の小文字化。実装と理由は Normalize.asciiLower を参照。
  def asciiLower(s: String): String = Normalize.asciiLower(s)

  private def require(key: String): String =
    sys.env.getOrElse(
      key,
      throw new RuntimeException(
        s"required environment variable not set: ${key}"
      )
    )
}
