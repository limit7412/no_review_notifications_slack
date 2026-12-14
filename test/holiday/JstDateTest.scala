package holiday

class JstDateTest extends munit.FunSuite {
  test("UNIX 時刻 0 は JST の 1970-01-01 (木)") {
    assertEquals(JstDate.fromEpochMillis(0L), JstDate("1970-01-01", false))
  }

  test("UTC 15:00 で JST の日付が変わる") {
    // 2026-12-13T14:59:59Z = JST 12/13(日) 23:59:59
    assertEquals(
      JstDate.fromEpochMillis(1797173999000L),
      JstDate("2026-12-13", true)
    )
    // 2026-12-13T15:00:00Z = JST 12/14(月) 00:00:00
    assertEquals(
      JstDate.fromEpochMillis(1797174000000L),
      JstDate("2026-12-14", false)
    )
  }

  test("土曜と日曜を週末と判定する") {
    // 2026-12-12T08:00:00Z = JST 12/12(土) 17:00
    assertEquals(
      JstDate.fromEpochMillis(1797062400000L),
      JstDate("2026-12-12", true)
    )
    // 2026-12-11T08:00:00Z = JST 12/11(金) 17:00
    assertEquals(
      JstDate.fromEpochMillis(1796976000000L),
      JstDate("2026-12-11", false)
    )
  }

  test("閏日と年またぎを正しく変換する") {
    // 2028-02-29T08:00:00Z (火)
    assertEquals(
      JstDate.fromEpochMillis(1835424000000L),
      JstDate("2028-02-29", false)
    )
    // 2026-12-31T15:00:00Z = JST 2027-01-01(金) 00:00
    assertEquals(
      JstDate.fromEpochMillis(1798729200000L),
      JstDate("2027-01-01", false)
    )
  }
}
