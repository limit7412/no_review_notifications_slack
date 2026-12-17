package alert

class NotifierTest extends munit.FunSuite {
  test("slack モードでは attachment にエラーメッセージを載せる") {
    val json =
      ujson.read(Notifier.payload("slack", new RuntimeException("boom")))
    val attachment = json("attachments")(0)
    assertEquals(attachment("text").str, "boom")
    assertEquals(attachment("color").str, "#dc143c")
    assert(attachment("title").str.nonEmpty)
  }

  test("discord モードでは embed にエラーメッセージを載せる") {
    val json =
      ujson.read(Notifier.payload("discord", new RuntimeException("boom")))
    val embed = json("embeds")(0)
    assertEquals(embed("description").str, "boom")
    assertEquals(embed("color").num.toInt, 0xdc143c)
  }

  test("長いメッセージは上限で切り詰める") {
    val text = Notifier.describe(new RuntimeException("a" * 5000))
    assert(text.startsWith("a" * Notifier.MaxMessageLength))
    assert(text.endsWith("...(省略)"))
    assert(text.length < 5000)
  }

  test("メッセージが無い例外はクラス名で代用する") {
    assertEquals(
      Notifier.describe(new RuntimeException()),
      "java.lang.RuntimeException"
    )
  }

  test("原因(cause)のメッセージを本文につなげる") {
    val e = errors
      .AppError("failed to parse pulls", Some(new RuntimeException("boom")))
      .toException
    assertEquals(Notifier.describe(e), "failed to parse pulls: boom")
  }

  test("デコード失敗では JSON パスに続けて失敗の理由を載せる") {
    val e = intercept[Exception] {
      upickle.default.read[serverless.Lambda.CloudWatchScheduledEventRequest](
        "{}"
      )
    }
    assertEquals(
      Notifier.describe(e),
      "$: missing keys in dictionary: time at index 1"
    )
  }
}
