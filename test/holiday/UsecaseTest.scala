package holiday

import errors.AppError

class UsecaseTest extends munit.FunSuite {
  private val dates = Set("2026-11-03", "2026-11-23")
  private val weekday = JstDate("2026-11-04", false)

  // 警告が出たら失敗させる。警告が出ないことを確かめるテストで使う。
  private val noWarn: AppError => Unit = e => fail(s"unexpected warning: ${e}")

  test("祝日データに含まれる平日は休日") {
    assert(
      Usecase.isHoliday(JstDate("2026-11-03", false), Right(dates), noWarn)
    )
  }

  test("祝日データに含まれない平日は休日ではない") {
    assert(!Usecase.isHoliday(weekday, Right(dates), noWarn))
  }

  test("土日は祝日データを取得せずに休日と判定する") {
    assert(
      Usecase.isHoliday(
        JstDate("2026-11-07", true),
        fail("holidays must not be fetched on weekends"),
        noWarn
      )
    )
  }

  test("取得に失敗したら警告を出して平日として扱う") {
    var warned = List.empty[AppError]
    val result = Usecase.isHoliday(
      weekday,
      Left(AppError("boom")),
      e => warned = e :: warned
    )
    assert(!result)
    assertEquals(warned.map(_.message), List("boom"))
  }

  test("今日の年がデータに無ければ警告を出して平日として扱う") {
    var warned = List.empty[AppError]
    val result = Usecase.isHoliday(
      JstDate("2028-01-01", false),
      Right(dates),
      e => warned = e :: warned
    )
    assert(!result)
    assertEquals(warned.length, 1)
  }

  test("API のレスポンスから日付の集合を取り出す") {
    val body = """{"2026-01-01":"元日","2026-01-12":"成人の日"}"""
    assertEquals(
      HolidaysJpRepository.parse(body),
      Right(Set("2026-01-01", "2026-01-12"))
    )
  }

  test("JSON として読めないレスポンスは Left") {
    assert(HolidaysJpRepository.parse("<html>403</html>").isLeft)
  }
}
