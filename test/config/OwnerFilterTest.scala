package config

class OwnerFilterTest extends munit.FunSuite {
  test("どちらも未設定ならすべての owner を対象にする") {
    val filter = OwnerFilter.parse("", "")
    assert(filter.allows("acme"))
    assert(filter.allows("limit7412"))
  }

  test("INCLUDE_OWNERS を指定すると列挙した owner だけを対象にする") {
    val filter = OwnerFilter.parse("acme,example", "")
    assert(filter.allows("acme"))
    assert(filter.allows("example"))
    assert(!filter.allows("limit7412"))
  }

  test("EXCLUDE_OWNERS を指定すると列挙した owner だけを外す") {
    val filter = OwnerFilter.parse("", "acme")
    assert(!filter.allows("acme"))
    assert(filter.allows("limit7412"))
  }

  test("両方に含まれる owner は除外を優先する") {
    val filter = OwnerFilter.parse("acme,example", "acme")
    assert(!filter.allows("acme"))
    assert(filter.allows("example"))
  }

  test("大文字小文字と前後の空白、空要素を無視する") {
    val filter = OwnerFilter.parse(" Acme , ,Example,", " EXAMPLE ")
    assertEquals(filter.include, Set("acme", "example"))
    assertEquals(filter.exclude, Set("example"))
    assert(filter.allows("ACME"))
    assert(!filter.allows("example"))
  }

  test("空白だけの指定は未設定として扱う") {
    val filter = OwnerFilter.parse(" , ", "  ")
    assert(filter.allows("acme"))
  }
}
