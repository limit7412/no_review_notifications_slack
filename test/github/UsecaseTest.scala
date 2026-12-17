package github

import config.OwnerFilter

class UsecaseTest extends munit.FunSuite {
  private def repo(owner: String, name: String): Models.Repo =
    Models.Repo(
      name = name,
      full_name = s"${owner}/${name}",
      owner = Some(Models.User(login = owner))
    )

  private val repos = List(
    repo("Acme", "api"),
    repo("limit7412", "dotfiles"),
    repo("example", "web")
  )

  test("条件が空ならリポジトリをそのまま返す") {
    assertEquals(Usecase.filterByOwner(repos, OwnerFilter.parse("", "")), repos)
  }

  test("INCLUDE_OWNERS の owner が持つリポジトリだけを残す") {
    val result = Usecase.filterByOwner(repos, OwnerFilter.parse("acme", ""))
    assertEquals(result.map(_.full_name), List("Acme/api"))
  }

  test("EXCLUDE_OWNERS の owner が持つリポジトリを外す") {
    val result = Usecase.filterByOwner(repos, OwnerFilter.parse("", "acme"))
    assertEquals(
      result.map(_.full_name),
      List("limit7412/dotfiles", "example/web")
    )
  }

  test("個人のリポジトリもユーザーの login で判定する") {
    val result =
      Usecase.filterByOwner(repos, OwnerFilter.parse("", "limit7412"))
    assertEquals(result.map(_.full_name), List("Acme/api", "example/web"))
  }

  test("owner が不明なリポジトリは落とす") {
    val unknown = Models.Repo(name = "orphan", full_name = "orphan")
    assertEquals(
      Usecase.filterByOwner(List(unknown), OwnerFilter.parse("", "")),
      Nil
    )
  }
}
