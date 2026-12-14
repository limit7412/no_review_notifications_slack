package holiday

import sttp.client4.quick._
import sttp.model.Method
import upickle.default._
import scala.util.{Try, Success, Failure}
import errors.AppError

// Holidays JP API から国民の祝日の一覧を取得する。
// https://holidays-jp.github.io/
// 内閣府が公開する祝日データをもとにした静的な JSON で、キーが "YYYY-MM-DD" の日付、
// 値が祝日名である。date.json には前年から翌年までの3年分が入っている。
object HolidaysJpRepository {
  // 祝日の日付("YYYY-MM-DD")の集合を返す。振替休日と国民の休日も含まれる。
  //
  // send() は接続の失敗やタイムアウトを例外で送出する。呼び出し側が取得の失敗を
  // 一律に Left として扱えるよう、ここで捕捉する。
  def getDates: Either[AppError, Set[String]] =
    Try(
      basicRequest
        .method(Method.GET, uri"https://holidays-jp.github.io/api/v1/date.json")
        .send()
        .body
    ) match {
      case Success(Right(res)) => parse(res)
      case Success(Left(e))    =>
        Left(AppError(s"failed to get holidays-jp api: ${e}"))
      case Failure(e) =>
        Left(AppError("failed to request holidays-jp api", Some(e)))
    }

  private[holiday] def parse(body: String): Either[AppError, Set[String]] =
    Try(read[Map[String, String]](body)) match {
      case Success(holidays) => Right(holidays.keySet)
      case Failure(e)        =>
        Left(AppError("failed to parse holidays-jp api response", Some(e)))
    }
}
