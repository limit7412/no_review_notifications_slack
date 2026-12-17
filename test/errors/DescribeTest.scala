package errors

class DescribeTest extends munit.FunSuite {
  test("cause が無い例外はメッセージだけを返す") {
    assertEquals(describe(new RuntimeException("boom")), "boom")
  }

  test("cause を辿ってメッセージをつなげる") {
    val e = new RuntimeException(
      "outer",
      new RuntimeException("middle", new IllegalStateException("inner"))
    )
    assertEquals(describe(e), "outer: middle: inner")
  }

  test("メッセージが無い例外はクラス名で代用する") {
    val e = new RuntimeException("outer", new IllegalStateException())
    assertEquals(describe(e), "outer: java.lang.IllegalStateException")
  }

  test("外側のメッセージに含まれている cause のメッセージは繰り返さない") {
    val e = new RuntimeException(new IllegalStateException("inner"))
    assertEquals(describe(e), "java.lang.IllegalStateException: inner")
  }

  test("cause が循環していても止まる") {
    val a = new RuntimeException("a")
    val b = new RuntimeException("b", a)
    a.initCause(b)
    assert(describe(a).startsWith("a: b: a"))
  }
}
