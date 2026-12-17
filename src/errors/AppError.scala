package errors

// アプリ内で発生したエラーを表す共通型。
// Repository 層で握りつぶさず Either の Left として Usecase 層まで伝播させ、
// 境界(main / Lambda ランタイム)でまとめて処理する。
case class AppError(message: String, cause: Option[Throwable] = None) {
  def toException: RuntimeException =
    cause.fold(new RuntimeException(message))(c =>
      new RuntimeException(message, c)
    )
}

// 例外を、原因(cause)を辿って「メッセージ: 原因のメッセージ」の形の1行にする。
// upickle のデコード失敗のように、外側の例外のメッセージが失敗位置の JSON パス("$" など)
// だけで、実際の理由は cause 側にある例外がある (#71)。getMessage だけでは理由が読み取れない。
// - メッセージが無い例外はクラス名で代用する。
// - 直前に採用したメッセージに含まれているメッセージは省く。upickle の AbortException や
//   new RuntimeException(cause) のように、外側が cause の文言を取り込んでいる例外で
//   同じ文言が繰り返されるのを防ぐ。
// - cause が循環していても止まるよう、辿る深さに上限を設ける。
def describe(e: Throwable): String = {
  val maxDepth = 10
  Iterator
    .iterate(e)(_.getCause)
    .takeWhile(_ != null)
    .take(maxDepth)
    .map(t => Option(t.getMessage).getOrElse(t.getClass.getName))
    .foldLeft(List.empty[String]) { (acc, message) =>
      if (acc.headOption.exists(_.contains(message))) acc else message :: acc
    }
    .reverse
    .mkString(": ")
}

// List[A] の各要素に Either を返す f を順に適用し、Either[E, List[B]] にまとめる。
// - foldLeft で実装しており、大きなリストでもスタックオーバーフローしない。
// - acc が Left になると flatMap が f を評価しなくなるため、最初のエラー以降は
//   f(API 呼び出しなど)が実行されず短絡する(無駄なリクエストを発生させない)。
def traverse[E, A, B](xs: List[A])(f: A => Either[E, B]): Either[E, List[B]] =
  xs
    .foldLeft[Either[E, List[B]]](Right(Nil)) { (acc, x) =>
      acc.flatMap(bs => f(x).map(_ :: bs))
    }
    .map(_.reverse)
