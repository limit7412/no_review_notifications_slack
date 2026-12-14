package holiday

// 日本時間(JST)での1日。date は祝日データのキーと同じ "YYYY-MM-DD" 形式。
case class JstDate(date: String, isWeekend: Boolean)

object JstDate {
  private val MillisPerDay = 86400000L
  // JST は UTC+9 固定で、夏時間が無い。
  private val JstOffsetMillis = 9L * 60 * 60 * 1000

  def now(): JstDate = fromEpochMillis(System.currentTimeMillis())

  // UNIX 時刻(ミリ秒)から JST の日付と土日の別を求める。
  // java.time を使わず整数演算で求めるのは、Scala Native の標準ライブラリに
  // java.time.LocalDate や ZoneId の実装が無く(使うとリンクに失敗する)、使うには
  // 日付ライブラリとタイムゾーンデータを依存に追加する必要があるためである。
  // JST の日付だけなら固定オフセットの加算で足りる。
  def fromEpochMillis(epochMillis: Long): JstDate = {
    val days = Math.floorDiv(epochMillis + JstOffsetMillis, MillisPerDay)
    // 1970-01-01 は木曜日。日曜を 0 とする曜日番号に直す。
    val dayOfWeek = Math.floorMod(days + 4, 7L)
    val (year, month, day) = civilFromDays(days)
    JstDate(
      date = s"${pad(year, 4)}-${pad(month, 2)}-${pad(day, 2)}",
      isWeekend = dayOfWeek == 0 || dayOfWeek == 6
    )
  }

  // 1970-01-01 からの通算日数をグレゴリオ暦の (年, 月, 日) に変換する。
  // 3月を年の起点にして閏日を年末に寄せる、Howard Hinnant の civil_from_days による。
  // https://howardhinnant.github.io/date_algorithms.html#civil_from_days
  private def civilFromDays(days: Long): (Long, Long, Long) = {
    val z = days + 719468
    val era = Math.floorDiv(z, 146097L)
    val dayOfEra = z - era * 146097
    val yearOfEra =
      (dayOfEra - dayOfEra / 1460 + dayOfEra / 36524 - dayOfEra / 146096) / 365
    val dayOfYear =
      dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
    val monthIndex = (5 * dayOfYear + 2) / 153
    val day = dayOfYear - (153 * monthIndex + 2) / 5 + 1
    val month = if (monthIndex < 10) monthIndex + 3 else monthIndex - 9
    val year = yearOfEra + era * 400 + (if (month <= 2) 1 else 0)
    (year, month, day)
  }

  // String.format は Locale.getDefault() に依存し、Lambda + Scala Native では
  // null になって NPE を起こす(config.Config.asciiLower と同じ事情)ため、自前で桁を埋める。
  private def pad(value: Long, width: Int): String = {
    val s = value.toString
    "0" * (width - s.length) + s
  }
}
