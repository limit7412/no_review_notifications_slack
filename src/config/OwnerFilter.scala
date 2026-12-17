package config

// 通知対象のリポジトリを owner (Organization またはユーザー) の login で絞り込む条件。
// include / exclude はどちらも小文字に正規化済みの集合で持つ。
// 環境変数を読まない純粋な型とし、Config の初期化なしでテストできるようにする。
case class OwnerFilter(
    // 対象にする owner。空なら「すべての owner が対象」を意味する。
    include: Set[String],
    // 対象から外す owner。include にも含まれる owner は外す(除外を優先する)。
    exclude: Set[String]
) {
  // 指定した owner のリポジトリを通知対象にするか。
  // GitHub の login は大文字小文字を区別しないため、小文字に揃えて比較する。
  def allows(owner: String): Boolean = {
    val login = Normalize.asciiLower(owner.trim)
    (include.isEmpty || include.contains(login)) && !exclude.contains(login)
  }
}

object OwnerFilter {
  // INCLUDE_OWNERS / EXCLUDE_OWNERS の値(カンマ区切り)から条件を作る。
  // 正規化は EXCLUDE_LABELS と同じ規則(Normalize.parseList)を使う。
  def parse(includeRaw: String, excludeRaw: String): OwnerFilter =
    OwnerFilter(
      include = Normalize.parseList(includeRaw),
      exclude = Normalize.parseList(excludeRaw)
    )
}

// 環境変数の値を比較用に正規化する純粋関数。
// object Config は初期化時に必須環境変数を読むため、テストから参照すると
// 環境変数の欠落で失敗する。正規化だけを使う箇所が Config を初期化せずに
// 済むよう、別の object に置く。
object Normalize {
  // カンマ区切りの値を集合にする。比較用に小文字へ揃え、
  // 前後の空白と空要素(末尾のカンマなど)は設定の揺れとして読み捨てる。
  def parseList(raw: String): Set[String] =
    raw.split(',').map(s => asciiLower(s.trim)).filter(_.nonEmpty).toSet

  // ASCII 範囲のみ小文字化する。引数なしの String.toLowerCase() は
  // Locale.getDefault() に依存し、LANG/LC_* が無い Lambda + Scala Native では
  // getDefault() が null を返して NPE になるため、Locale 非依存で実装する。
  def asciiLower(s: String): String =
    s.map(c => if (c >= 'A' && c <= 'Z') (c + 32).toChar else c)
}
