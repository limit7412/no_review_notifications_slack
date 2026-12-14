package holiday

import errors.AppError

object Usecase {
  // 今日(JST)が休日(土日または国民の祝日)かを判定する。
  def isHoliday(): Boolean =
    isHoliday(JstDate.now(), HolidaysJpRepository.getDates, warn)

  // 休日判定の純粋ロジック。取得処理と警告の出力先を引数で受け、通信なしでテストできるようにする。
  //
  // 祝日データを取得できなかった場合は、エラーにせず平日として扱う。
  // 休日判定はメンションの有無を決めるだけであり、その失敗で通知そのものを
  // 止めるわけにはいかないためである(以前の取得先が 403 を返すようになったとき、
  // 通知が毎日届かなくなった)。平日側に倒すのは、祝日にメンションが付く害よりも、
  // 平日のレビュー依頼にメンションが付かない害のほうが大きいためである。
  //
  // 土日は曜日だけで確定するので、祝日データを取得しない(dates は名前渡しで、評価されない)。
  private[holiday] def isHoliday(
      today: JstDate,
      dates: => Either[AppError, Set[String]],
      onError: AppError => Unit
  ): Boolean =
    today.isWeekend || (dates.flatMap(requireYear(today, _)) match {
      case Right(ds) => ds.contains(today.date)
      case Left(e)   =>
        onError(e)
        false
    })

  // 取得したデータが今日の年を含むことを確かめる。
  // データの更新が止まって今日の年が範囲から外れると、どの日も「祝日ではない」と
  // 判定され、取得の失敗と区別できなくなる。年の欠落を失敗として扱い、警告に残す。
  private def requireYear(
      today: JstDate,
      dates: Set[String]
  ): Either[AppError, Set[String]] = {
    val year = today.date.take(4)
    if (dates.exists(_.startsWith(s"${year}-"))) Right(dates)
    else Left(AppError(s"holidays-jp api has no data for ${year}"))
  }

  // 標準エラー出力は Lambda では CloudWatch Logs に記録される。
  private def warn(e: AppError): Unit =
    System.err.println(
      s"[warn] holiday check failed, treating today as a weekday: ${e.message}"
    )
}
